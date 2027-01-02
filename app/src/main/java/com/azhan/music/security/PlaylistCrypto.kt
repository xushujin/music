package com.azhan.music.security

import com.azhan.music.data.EncryptedFileMeta
import com.azhan.music.data.Song
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 新版自描述密文格式 QYENC002。
 *
 * 设计：
 * - 密钥：每个目录一把随机 256-bit fileKey，由用户密码经 PBKDF2-HMAC-SHA256 派生的 KEK 包裹；
 *   同一目录下所有密文的头部都携带同一组公开参数（salt / iterations / wrappedKey），
 *   没有密码解不开 fileKey。每个文件还带随机 fileId，由 HKDF（HMAC-SHA256）从 fileKey 派生出
 *   独立的元数据密钥与音频密钥。
 * - 文件结构（大端）：
 *   magic "QYENC002"(8)
 *   salt(16) | iterations(int) | wrappedKeyLen(int) + wrappedKey
 *   fileId(16) | metaNonce(12) | audioNoncePrefix(8)
 *   metaLen(int) + metaCipher（AES-256-GCM 加密的 JSON 元数据：原相对路径、文件名、标题、大小、类型）
 *   chunks...（每块：cipherLen(int) + AES-256-GCM 密文，64KB 明文一块，
 *              nonce = audioNoncePrefix + 块序号，AAD 绑定 fileId 与块序号）
 * - 这样每个密文文件都能凭密码独立恢复原文件名与内容，不依赖数据库或额外标记文件。
 */
object PlaylistCrypto {

    const val MAGIC_TEXT = "QYENC002"
    private val MAGIC = MAGIC_TEXT.toByteArray(Charsets.US_ASCII)
    private const val SALT_SIZE = 16
    private const val FILE_ID_SIZE = 16
    private const val META_NONCE_SIZE = 12
    private const val AUDIO_NONCE_PREFIX_SIZE = 8
    private const val GCM_IV_SIZE = 12
    private const val GCM_TAG_SIZE = 16
    private const val GCM_TAG_BITS = 128
    private const val KEY_BITS = 256
    private const val CHUNK_SIZE = 64 * 1024
    private const val MAX_WRAPPED_KEY_LEN = 4096
    private const val MAX_META_LEN = 64 * 1024
    private const val MIN_ITERATIONS = 1_000
    private const val MAX_ITERATIONS = 5_000_000

    private val random = SecureRandom()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val songsSerializer = ListSerializer(Song.serializer())

    /** 密文文件头部的公开信息（不包含明文内容）。 */
    class FileHeader(
        val salt: ByteArray,
        val iterations: Int,
        val wrappedKey: ByteArray,
        val fileId: ByteArray,
        val metaNonce: ByteArray,
        val audioNoncePrefix: ByteArray,
        val metaCipher: ByteArray,
    )

    fun newSalt(): ByteArray = ByteArray(SALT_SIZE).also { random.nextBytes(it) }

    fun newFileKey(): SecretKeySpec =
        SecretKeySpec(ByteArray(KEY_BITS / 8).also { random.nextBytes(it) }, "AES")

    fun deriveKek(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    /** 用密码派生的 KEK 包裹 fileKey，返回原始 GCM 密文（IV + 密文 + tag）。 */
    fun wrapKeyRaw(fileKey: SecretKeySpec, password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val kek = deriveKek(password, salt, iterations)
        return gcmEncrypt(fileKey.encoded, kek)
    }

    /** 用密码派生的 KEK 包裹 fileKey，返回 Base64 字符串（供列表锁信息落盘）。 */
    fun wrapKey(fileKey: SecretKeySpec, password: CharArray, salt: ByteArray, iterations: Int): String =
        Base64.getEncoder().encodeToString(wrapKeyRaw(fileKey, password, salt, iterations))

    /** 解开被密码包裹的原始 fileKey；密码不对 / 数据被篡改时返回 null。 */
    fun unwrapKeyRaw(wrapped: ByteArray, password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec? =
        runCatching {
            val kek = deriveKek(password, salt, iterations)
            SecretKeySpec(gcmDecrypt(wrapped, kek), "AES")
        }.getOrNull()

    /** 解开 Base64 形式的 wrappedKey；密码不对 / 数据被篡改时返回 null。 */
    fun unwrapKey(wrapped: String, password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec? =
        runCatching {
            unwrapKeyRaw(Base64.getDecoder().decode(wrapped), password, salt, iterations)
        }.getOrNull()

    /** 凭密码解开文件头里的 wrappedKey。 */
    fun unwrapHeaderKey(header: FileHeader, password: CharArray): SecretKeySpec? =
        unwrapKeyRaw(header.wrappedKey, password, header.salt, header.iterations)

    /** 快速判断流开头是否是 QYENC002 密文（只读 8 字节 magic）。 */
    fun isEncryptedFile(input: InputStream): Boolean {
        return try {
            val head = ByteArray(MAGIC.size)
            var off = 0
            while (off < head.size) {
                val n = input.read(head, off, head.size - off)
                if (n < 0) return false
                off += n
            }
            head.contentEquals(MAGIC)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * 把明文流加密成自描述密文。meta.size 必须等于输入流实际字节数，否则抛异常（调用方负责丢弃半成品）。
     */
    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        fileKey: SecretKeySpec,
        salt: ByteArray,
        iterations: Int,
        wrappedKey: ByteArray,
        meta: EncryptedFileMeta,
    ) {
        require(salt.size == SALT_SIZE) { "salt 长度错误" }
        require(wrappedKey.isNotEmpty() && wrappedKey.size <= MAX_WRAPPED_KEY_LEN) { "wrappedKey 长度错误" }
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "迭代次数超出范围" }

        val fileId = randomBytes(FILE_ID_SIZE)
        val metaKey = deriveSubkey(fileKey, fileId, "meta")
        val audioKey = deriveSubkey(fileKey, fileId, "audio")
        val metaNonce = randomBytes(META_NONCE_SIZE)
        val audioNoncePrefix = randomBytes(AUDIO_NONCE_PREFIX_SIZE)

        val metaPlain = json.encodeToString(EncryptedFileMeta.serializer(), meta).toByteArray(Charsets.UTF_8)
        require(metaPlain.size <= MAX_META_LEN) { "元数据过大" }
        val headerAad = buildHeaderAad(salt, iterations, wrappedKey, fileId, metaNonce, audioNoncePrefix)
        val metaCipher = gcmEncryptWithNonce(metaPlain, metaKey, metaNonce, headerAad)

        val out = BufferedOutputStream(output)
        val dos = DataOutputStream(out)
        dos.write(MAGIC)
        dos.write(salt)
        dos.writeInt(iterations)
        dos.writeInt(wrappedKey.size)
        dos.write(wrappedKey)
        dos.write(fileId)
        dos.write(metaNonce)
        dos.write(audioNoncePrefix)
        dos.writeInt(metaCipher.size)
        dos.write(metaCipher)

        val buf = ByteArray(CHUNK_SIZE)
        var index = 0
        var total = 0L
        while (true) {
            val n = readChunk(input, buf)
            if (n <= 0) break
            total += n
            val nonce = chunkNonce(audioNoncePrefix, index)
            val cipher = gcmEncryptWithNonce(buf.copyOf(n), audioKey, nonce, chunkAad(fileId, index))
            dos.writeInt(cipher.size)
            dos.write(cipher)
            index++
        }
        dos.flush()
        out.flush()
        require(total == meta.size) { "文件大小与元数据不一致" }
    }

    /** 读取密文文件头部（不读取音频块）。输入流不会被关闭，读完停在第一块密文处。 */
    fun readHeader(input: InputStream): FileHeader {
        val din = DataInputStream(input)
        val magic = ByteArray(MAGIC.size)
        din.readFully(magic)
        if (!magic.contentEquals(MAGIC)) error("不是轻响加密文件")
        val salt = readBytes(din, SALT_SIZE)
        val iterations = din.readInt()
        require(iterations in MIN_ITERATIONS..MAX_ITERATIONS) { "迭代次数异常" }
        val wrappedLen = din.readInt()
        require(wrappedLen in GCM_TAG_SIZE..MAX_WRAPPED_KEY_LEN) { "密钥信息长度异常" }
        val wrappedKey = readBytes(din, wrappedLen)
        val fileId = readBytes(din, FILE_ID_SIZE)
        val metaNonce = readBytes(din, META_NONCE_SIZE)
        val audioNoncePrefix = readBytes(din, AUDIO_NONCE_PREFIX_SIZE)
        val metaLen = din.readInt()
        require(metaLen in GCM_TAG_SIZE..MAX_META_LEN) { "元数据长度异常" }
        val metaCipher = readBytes(din, metaLen)
        return FileHeader(
            salt = salt,
            iterations = iterations,
            wrappedKey = wrappedKey,
            fileId = fileId,
            metaNonce = metaNonce,
            audioNoncePrefix = audioNoncePrefix,
            metaCipher = metaCipher,
        )
    }

    /** 用 fileKey 解开文件头里的加密元数据；密钥不对或损坏返回 null。 */
    fun decryptMeta(header: FileHeader, fileKey: SecretKeySpec): EncryptedFileMeta? = runCatching {
        val metaKey = deriveSubkey(fileKey, header.fileId, "meta")
        val aad = buildHeaderAad(
            header.salt, header.iterations, header.wrappedKey,
            header.fileId, header.metaNonce, header.audioNoncePrefix,
        )
        val plain = gcmDecryptWithNonce(header.metaCipher, metaKey, header.metaNonce, aad)
            ?: error("元数据校验失败")
        json.decodeFromString(EncryptedFileMeta.serializer(), String(plain, Charsets.UTF_8))
    }.getOrNull()

    /**
     * 解密整个 QYENC002 文件到输出流，并返回其中的元数据。
     * 校验长度与块完整性，任何不一致（截断、篡改）都会抛异常。
     */
    fun decryptStream(input: InputStream, output: OutputStream, fileKey: SecretKeySpec): EncryptedFileMeta {
        val bin = BufferedInputStream(input)
        val header = readHeader(bin)
        val meta = decryptMeta(header, fileKey)
            ?: error("无法解析加密文件信息（密钥不匹配或文件损坏）")
        decryptPayload(bin, output, fileKey, header, meta)
        return meta
    }

    private fun decryptPayload(
        input: InputStream,
        output: OutputStream,
        fileKey: SecretKeySpec,
        header: FileHeader,
        meta: EncryptedFileMeta,
    ) {
        val audioKey = deriveSubkey(fileKey, header.fileId, "audio")
        val din = DataInputStream(input)
        val total = meta.size
        require(total >= 0) { "元数据大小异常" }
        val expectedChunks = if (total == 0L) 0 else ((total + CHUNK_SIZE - 1) / CHUNK_SIZE).toInt()
        var remaining = total
        for (index in 0 until expectedChunks) {
            val len = din.readInt()
            require(len in GCM_TAG_SIZE..(CHUNK_SIZE + GCM_TAG_SIZE)) { "加密块长度异常" }
            val cipher = readBytes(din, len)
            val nonce = chunkNonce(header.audioNoncePrefix, index)
            val plain = gcmDecryptWithNonce(cipher, audioKey, nonce, chunkAad(header.fileId, index))
                ?: error("加密文件校验失败")
            val expectedLen = minOf(CHUNK_SIZE.toLong(), remaining).toInt()
            require(plain.size == expectedLen) { "加密文件内容长度不匹配" }
            output.write(plain)
            remaining -= plain.size
        }
        require(remaining == 0L) { "加密文件不完整" }
        require(din.read() == -1) { "加密文件末尾有多余数据" }
        output.flush()
    }

    /** 解密自描述密文字节并返回明文字节（用于歌词读取）。 */
    fun decryptBytes(cipherText: ByteArray, key: SecretKeySpec): ByteArray? = runCatching {
        val out = ByteArrayOutputStream()
        decryptStream(ByteArrayInputStream(cipherText), out, key)
        out.toByteArray()
    }.getOrNull()

    // ---- 歌曲清单（列表级密封） ---- //

    fun sealSongs(songs: List<Song>, key: SecretKeySpec): String {
        val plain = json.encodeToString(songsSerializer, songs).toByteArray(Charsets.UTF_8)
        return Base64.getEncoder().encodeToString(gcmEncrypt(plain, key))
    }

    fun openSongs(payload: String, key: SecretKeySpec): List<Song>? = runCatching {
        val plain = gcmDecrypt(Base64.getDecoder().decode(payload), key)
        json.decodeFromString(songsSerializer, String(plain, Charsets.UTF_8))
    }.getOrNull()

    // ---- 内部工具 ---- //

    private fun deriveSubkey(fileKey: SecretKeySpec, fileId: ByteArray, label: String): SecretKeySpec {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(fileKey)
        mac.update(fileId)
        mac.update(label.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(mac.doFinal(), "AES")
    }

    private fun buildHeaderAad(
        salt: ByteArray,
        iterations: Int,
        wrappedKey: ByteArray,
        fileId: ByteArray,
        metaNonce: ByteArray,
        audioNoncePrefix: ByteArray,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val dos = DataOutputStream(out)
        dos.write(MAGIC)
        dos.write(salt)
        dos.writeInt(iterations)
        dos.writeInt(wrappedKey.size)
        dos.write(wrappedKey)
        dos.write(fileId)
        dos.write(metaNonce)
        dos.write(audioNoncePrefix)
        dos.flush()
        return out.toByteArray()
    }

    private fun chunkAad(fileId: ByteArray, index: Int): ByteArray {
        val out = ByteArray(FILE_ID_SIZE + 4)
        System.arraycopy(fileId, 0, out, 0, FILE_ID_SIZE)
        out[FILE_ID_SIZE] = (index ushr 24).toByte()
        out[FILE_ID_SIZE + 1] = (index ushr 16).toByte()
        out[FILE_ID_SIZE + 2] = (index ushr 8).toByte()
        out[FILE_ID_SIZE + 3] = index.toByte()
        return out
    }

    private fun chunkNonce(prefix: ByteArray, index: Int): ByteArray {
        val nonce = ByteArray(GCM_IV_SIZE)
        System.arraycopy(prefix, 0, nonce, 0, AUDIO_NONCE_PREFIX_SIZE)
        nonce[8] = (index ushr 24).toByte()
        nonce[9] = (index ushr 16).toByte()
        nonce[10] = (index ushr 8).toByte()
        nonce[11] = index.toByte()
        return nonce
    }

    private fun randomBytes(size: Int): ByteArray = ByteArray(size).also { random.nextBytes(it) }

    private fun readBytes(input: DataInputStream, size: Int): ByteArray {
        val buf = ByteArray(size)
        input.readFully(buf)
        return buf
    }

    private fun readChunk(input: InputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) break
            off += n
        }
        return off
    }

    private fun gcmEncrypt(plain: ByteArray, key: SecretKeySpec): ByteArray {
        val iv = randomBytes(GCM_IV_SIZE)
        val cipherText = gcmEncryptWithNonce(plain, key, iv, null)
        return iv + cipherText
    }

    private fun gcmDecrypt(data: ByteArray, key: SecretKeySpec): ByteArray {
        if (data.size < GCM_IV_SIZE + GCM_TAG_SIZE) error("密文不完整")
        val iv = data.copyOfRange(0, GCM_IV_SIZE)
        val body = data.copyOfRange(GCM_IV_SIZE, data.size)
        return gcmDecryptWithNonce(body, key, iv, null) ?: error("密文校验失败")
    }

    private fun gcmEncryptWithNonce(
        plain: ByteArray,
        key: SecretKeySpec,
        nonce: ByteArray,
        aad: ByteArray?,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
            if (aad != null) updateAAD(aad)
        }
        return cipher.doFinal(plain)
    }

    private fun gcmDecryptWithNonce(
        data: ByteArray,
        key: SecretKeySpec,
        nonce: ByteArray,
        aad: ByteArray?,
    ): ByteArray? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
            if (aad != null) updateAAD(aad)
        }
        cipher.doFinal(data)
    }.getOrNull()
}
