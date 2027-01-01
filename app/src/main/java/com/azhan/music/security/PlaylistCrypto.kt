package com.azhan.music.security

import com.azhan.music.data.Song
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 播放列表加密用到的密码学原语。
 *
 * 设计：
 * - 每个加密列表生成一把随机 256-bit 文件密钥 fileKey（AES-CTR 加密文件，AES-GCM 加密歌曲清单）；
 * - 用户密码通过 PBKDF2-HMAC-SHA256 派生 KEK，只用来包裹 fileKey；
 *   这样以后改密码只需重新包裹，不用重写已加密的大文件；
 * - 音频文件格式：magic(8 字节 "LQMENC01") + 随机 IV(16 字节) + AES-256-CTR 密文。
 * - 歌词文件、歌曲清单用 AES-256-GCM 认证加密（12 字节随机 IV + 密文+tag）。
 */
object PlaylistCrypto {

    private val MAGIC = "LQMENC01".toByteArray(Charsets.US_ASCII)
    private const val FILE_IV_SIZE = 16
    private const val GCM_IV_SIZE = 12
    private const val GCM_TAG_BITS = 128
    private const val KEY_BITS = 256

    private val random = SecureRandom()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val songsSerializer = ListSerializer(Song.serializer())

    fun newSalt(): ByteArray = ByteArray(16).also { random.nextBytes(it) }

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

    /** 用密码派生的 KEK 包裹 fileKey，返回 Base64(IV + 密文)。 */
    fun wrapKey(fileKey: SecretKeySpec, password: CharArray, salt: ByteArray, iterations: Int): String {
        val kek = deriveKek(password, salt, iterations)
        val payload = gcmEncrypt(fileKey.encoded, kek)
        return Base64.getEncoder().encodeToString(payload)
    }

    /** 解开被密码包裹的 fileKey；密码不对 / 数据被篡改时返回 null。 */
    fun unwrapKey(wrapped: String, password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec? =
        runCatching {
            val kek = deriveKek(password, salt, iterations)
            val raw = gcmDecrypt(Base64.getDecoder().decode(wrapped), kek)
            SecretKeySpec(raw, "AES")
        }.getOrNull()

    fun encryptBytes(plain: ByteArray, key: SecretKeySpec): ByteArray = gcmEncrypt(plain, key)

    fun decryptBytes(cipherText: ByteArray, key: SecretKeySpec): ByteArray? =
        runCatching { gcmDecrypt(cipherText, key) }.getOrNull()

    /** 加密音频文件：写出 magic + IV + AES-CTR 密文。不关闭调用方传入的流。 */
    fun encryptStream(input: InputStream, output: OutputStream, key: SecretKeySpec) {
        val iv = ByteArray(FILE_IV_SIZE).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key, IvParameterSpec(iv))
        }
        output.write(MAGIC)
        output.write(iv)
        output.flush()
        val buf = ByteArray(BUFFER_SIZE)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            val encrypted = cipher.update(buf, 0, n)
            if (encrypted != null && encrypted.isNotEmpty()) output.write(encrypted)
        }
        val tail = cipher.doFinal()
        if (tail.isNotEmpty()) output.write(tail)
        output.flush()
    }

    /** 解密音频文件：校验 magic 后按 AES-CTR 解密。不关闭调用方传入的流。 */
    fun decryptStream(input: InputStream, output: OutputStream, key: SecretKeySpec) {
        val header = ByteArray(MAGIC.size + FILE_IV_SIZE)
        if (!readFully(input, header)) error("加密文件头不完整")
        if (!header.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) error("不是轻响加密文件")
        val iv = header.copyOfRange(MAGIC.size, header.size)
        val cipher = Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, IvParameterSpec(iv))
        }
        CipherInputStream(input, cipher).use { cis ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                val n = cis.read(buf)
                if (n < 0) break
                if (n > 0) output.write(buf, 0, n)
            }
        }
    }

    fun sealSongs(songs: List<Song>, key: SecretKeySpec): String {
        val plain = json.encodeToString(songsSerializer, songs).toByteArray(Charsets.UTF_8)
        return Base64.getEncoder().encodeToString(gcmEncrypt(plain, key))
    }

    fun openSongs(payload: String, key: SecretKeySpec): List<Song>? = runCatching {
        val plain = gcmDecrypt(Base64.getDecoder().decode(payload), key)
        json.decodeFromString(songsSerializer, String(plain, Charsets.UTF_8))
    }.getOrNull()

    private fun gcmEncrypt(plain: ByteArray, key: SecretKeySpec): ByteArray {
        val iv = ByteArray(GCM_IV_SIZE).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        val body = cipher.doFinal(plain)
        return iv + body
    }

    private fun gcmDecrypt(data: ByteArray, key: SecretKeySpec): ByteArray {
        if (data.size < GCM_IV_SIZE + 16) error("密文不完整")
        val iv = data.copyOfRange(0, GCM_IV_SIZE)
        val body = data.copyOfRange(GCM_IV_SIZE, data.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        }
        return cipher.doFinal(body)
    }

    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) return false
            off += n
        }
        return true
    }

    private const val BUFFER_SIZE = 64 * 1024
}
