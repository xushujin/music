package com.azhan.music.media

import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume

/**
 * 基于 FFmpegKit（LGPL）的音频转码兜底。
 * FFmpeg 能解的格式（APE / WMA / WavPack / DSD / DTS / AC-3 等）都能先转成 FLAC / WAV，
 * 再交给 ExoPlayer 播放，从而覆盖市面上常见的音频格式。
 */
object AudioTranscoder {

    private const val TIMEOUT_MS = 10 * 60_000L

    suspend fun toFlac(input: File, output: File): File? = withContext(Dispatchers.IO) {
        if (output.isFile && output.length() > 0L) return@withContext output
        val part = File(output.parentFile, output.nameWithoutExtension + ".part.flac")
        val cmd = "-y -hide_banner -loglevel error -nostdin -i \"${input.absolutePath}\" " +
            "-vn -map 0:a:0 -c:a flac -compression_level 0 \"${part.absolutePath}\""
        if (runCommand(cmd) && part.isFile && part.length() > 0L && part.renameTo(output)) {
            output
        } else {
            part.delete()
            null
        }
    }

    suspend fun toWav(input: File, output: File): File? = withContext(Dispatchers.IO) {
        if (output.isFile && output.length() > 0L) return@withContext output
        val part = File(output.parentFile, output.nameWithoutExtension + ".part.wav")
        val cmd = "-y -hide_banner -loglevel error -nostdin -i \"${input.absolutePath}\" " +
            "-vn -map 0:a:0 -c:a pcm_s16le -f wav \"${part.absolutePath}\""
        if (runCommand(cmd) && part.isFile && part.length() > 0L && part.renameTo(output)) {
            output
        } else {
            part.delete()
            null
        }
    }

    private suspend fun runCommand(command: String): Boolean = withTimeoutOrNull(TIMEOUT_MS) {
        suspendCancellableCoroutine { cont ->
            runCatching {
                val session = FFmpegKit.executeAsync(command) { finished ->
                    val ok = runCatching { ReturnCode.isSuccess(finished.returnCode) }.getOrDefault(false)
                    if (cont.isActive) cont.resume(ok)
                }
                cont.invokeOnCancellation {
                    runCatching { FFmpegKit.cancel(session.sessionId) }
                }
            }.onFailure {
                if (cont.isActive) cont.resume(false)
            }
        }
    } ?: run {
        runCatching { FFmpegKit.cancel() }
        false
    }
}
