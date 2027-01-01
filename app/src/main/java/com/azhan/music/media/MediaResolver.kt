package com.azhan.music.media

import android.content.Context
import android.net.Uri
import com.azhan.music.data.Song
import com.azhan.music.security.EncryptionSession
import com.azhan.music.security.PlaylistCrypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * 把「曲库里的 Song」解析成 ExoPlayer 可以直接播放的 URI，并负责某些格式的兜底转码。
 *
 * 三种需要额外处理的情况：
 * 1. 已加密歌曲：先用当前会话里的文件密钥解密到应用私有缓存，再播放；
 * 2. 已知 ExoPlayer 解不了的格式（APE / WMA / DSD 等）：用内置 FFmpeg 转成 FLAC 缓存后播放；
 * 3. 播放时仍然报错的未知格式：由 [transcode] 强制再尝试一次 FFmpeg 转码。
 *
 * 所有缓存都放在 `cacheDir/media_cache`，以 `sec_` 开头的文件为加密曲目派生，
 * 锁定列表或应用启动时会清空，避免明文长期留在缓存里。
 */
class MediaResolver(private val context: Context) {

    private val cacheDir: File = File(context.cacheDir, "media_cache").apply { mkdirs() }

    /**
     * 返回真正用于播放的 URI；返回 null 表示原 URI 可以直接播。
     */
    suspend fun resolve(song: Song): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val ext = songExtension(song)
            val needsTranscode = ext in NativelyUnsupported.EXTENSIONS
            val decrypted: File? = if (song.encrypted) decryptToCache(song) else null
            val playableFile: File? = when {
                decrypted != null && needsTranscode -> transcodeFile(
                    input = decrypted,
                    baseHash = cacheHash(song),
                    secure = true,
                )

                decrypted != null -> decrypted
                needsTranscode -> {
                    val raw = copyToRawCache(song, ext)
                    try {
                        transcodeFile(input = raw, baseHash = cacheHash(song), secure = false)
                    } finally {
                        raw.delete()
                    }
                }

                else -> null
            }
            playableFile?.let { Uri.fromFile(it) }
        }.getOrNull()
    }

    /**
     * 播放报错后的兜底：不管扩展名是否在白名单里，都尝试让 FFmpeg 解一次并转成 FLAC。
     * 成功返回本地缓存文件的 URI；失败返回 null。
     */
    suspend fun transcode(song: Song): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val input: File = if (song.encrypted) {
                decryptToCache(song)
            } else {
                copyToRawCache(song, songExtension(song))
            }
            try {
                val out = transcodeFile(
                    input = input,
                    baseHash = cacheHash(song),
                    secure = song.encrypted,
                )
                out?.let { Uri.fromFile(it) }
            } finally {
                if (!song.encrypted) input.delete()
            }
        }.getOrNull()
    }

    fun clearSecureCache() {
        runCatching {
            cacheDir.listFiles()?.forEach { file ->
                if (file.name.startsWith("sec_") || file.name.startsWith("raw_")) {
                    file.delete()
                }
            }
        }
    }

    fun clearAllCache() {
        runCatching { cacheDir.listFiles()?.forEach { it.delete() } }
    }

    private fun decryptToCache(song: Song): File {
        val key = EncryptionSession.key(song.treeUri)
            ?: error("播放列表已锁定，无法解密播放")
        val out = File(cacheDir, "sec_dec_${cacheHash(song)}.${safeExt(songExtension(song))}")
        if (out.isFile && out.length() > 0L) return out
        val tmp = File(cacheDir, out.name + ".tmp")
        try {
            context.contentResolver.openInputStream(Uri.parse(song.uri))?.use { input ->
                tmp.outputStream().use { output ->
                    PlaylistCrypto.decryptStream(input, output, key)
                }
            } ?: error("无法打开加密文件")
            if (tmp.length() <= 0L) error("解密结果为空")
            if (out.exists()) out.delete()
            if (!tmp.renameTo(out)) {
                tmp.copyTo(out, overwrite = true)
                tmp.delete()
            }
            return out
        } catch (t: Throwable) {
            tmp.delete()
            out.delete()
            throw t
        }
    }

    private fun copyToRawCache(song: Song, ext: String): File {
        val out = File(cacheDir, "raw_${cacheHash(song)}.${safeExt(ext)}")
        if (out.isFile && out.length() > 0L) return out
        val tmp = File(cacheDir, out.name + ".tmp")
        try {
            context.contentResolver.openInputStream(Uri.parse(song.uri))?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            } ?: error("无法读取源文件")
            if (tmp.length() <= 0L) error("源文件为空")
            if (out.exists()) out.delete()
            if (!tmp.renameTo(out)) {
                tmp.copyTo(out, overwrite = true)
                tmp.delete()
            }
            return out
        } catch (t: Throwable) {
            tmp.delete()
            out.delete()
            throw t
        }
    }

    /** 转成 FLAC（失败退回 WAV）缓存；已存在时直接复用。 */
    private suspend fun transcodeFile(input: File, baseHash: String, secure: Boolean): File? {
        val prefix = if (secure) "sec_tr_" else "tr_"
        val flac = File(cacheDir, "$prefix$baseHash.flac")
        val wav = File(cacheDir, "$prefix$baseHash.wav")
        if (flac.isFile && flac.length() > 0L) return flac
        if (wav.isFile && wav.length() > 0L) return wav

        AudioTranscoder.toFlac(input, flac)?.let { return it }
        AudioTranscoder.toWav(input, wav)?.let { return it }
        return null
    }

    private fun cacheHash(song: Song): String {
        val raw = "${song.id}|${song.uri}|${song.modified}|${song.size}|${song.fileName}"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun songExtension(song: Song): String =
        song.fileName.substringAfterLast('.', "").lowercase()

    private fun safeExt(ext: String): String =
        ext.filter { it.isLetterOrDigit() }.take(8).ifEmpty { "bin" }
}

/** 目前 ExoPlayer 默认提取器/解码器覆盖不了、需要走 FFmpeg 转码的扩展名。 */
object NativelyUnsupported {
    val EXTENSIONS = setOf(
        "ape", "wma", "wv", "dsf", "dff", "dts", "ac3", "eac3",
        "mpc", "mpp", "mp+", "tak", "ofr", "shn", "tta", "caf", "au", "snd",
        "ra", "rm", "w64", "mp2", "mpa", "aifc",
    )
}
