package com.azhan.music.player

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.azhan.music.data.SleepAction
import com.azhan.music.data.Song
import com.azhan.music.media.MediaResolver
import com.azhan.music.media.NativelyUnsupported
import com.azhan.music.security.EncryptionSession
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 播放控制器：连到 PlaybackService 的 MediaController，把播放状态镜像成 Compose state，
 * UI 直接读字段即可，不需要额外的 ViewModel / Flow 中转。
 *
 * 同时负责三件播放前后的事：
 * - 加密歌曲先解密到应用私有缓存；
 * - APE / WMA / DSD 等原生不支持的格式先转成 FLAC 缓存；
 * - 播放出错时按设置自动跳过当前文件。
 */
@SuppressLint("UnsafeOptInUsageError", "UnstableApiUsage")
class PlaybackController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val resolver = MediaResolver(context)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var ticker: Job? = null
    private var pendingAction: (() -> Unit)? = null

    /** 当前播放队列（用于把 mediaId 反查到 Song，做格式解析与错误跳过）。 */
    private var currentQueue: List<Song> = emptyList()

    /** 每次用户发起新播放都会 +1，用来丢弃过期的异步解析结果。 */
    private var playGeneration = 0

    /** 本队列里已经尝试过 FFmpeg 兜底转码的歌曲，避免同一首无限重试。 */
    private val attemptedTranscode = mutableSetOf<String>()

    /** 连续失败计数：连续多首都播不了时及时停下，不会无限循环跳过。 */
    private var consecutiveFailures = 0

    var controller: MediaController? = null
        private set

    var connected by mutableStateOf(false)
        private set

    var currentSongId by mutableStateOf<String?>(null)
        private set

    var isPlaying by mutableStateOf(false)
        private set

    var positionMs by mutableLongStateOf(0L)
        private set

    var durationMs by mutableLongStateOf(0L)
        private set

    var repeatMode by mutableStateOf(Player.REPEAT_MODE_OFF)
        private set

    var shuffleEnabled by mutableStateOf(false)
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    /** 正在准备加密/转码时给界面的提示；null 表示没有在准备。 */
    var preparingMessage by mutableStateOf<String?>(null)
        private set

    /** 设置页开关：播放出错时是否自动跳过当前文件继续下一首。 */
    var skipOnError: Boolean = true

    /**
     * 播放队列里含「单曲加密但未解锁」的歌曲时回调：
     * 参数是所属目录 id，UI 弹出目录密码框，解锁成功后调用 retry 重新发起播放。
     * 由 AppRoot 统一注册，保证从任意页面（首页/目录/收藏/搜索/播放器）发起播放都能触发。
     */
    var onNeedUnlock: ((String, () -> Unit) -> Unit)? = null

    /** 定时退出：剩余毫秒，0 表示未启用。 */
    var sleepRemainingMs by mutableLongStateOf(0L)
        private set

    /** 定时退出：本次设定的总分钟数（用于在预设里高亮当前选项），0 表示未启用。 */
    var sleepTotalMinutes by mutableIntStateOf(0)
        private set

    /**
     * 定时器到点后的回调，在主线程调用。MainActivity 用它来关掉界面。
     * 放在这里而不是 UI 层，是因为定时器必须在界面不可见时也能可靠触发。
     */
    var onSleepTimerEnd: (() -> Unit)? = null

    /** 倒计时到点后的动作，由设置页决定（默认退出应用）。 */
    var sleepAction: SleepAction = SleepAction.EXIT

    private var sleepJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            this@PlaybackController.isPlaying = isPlaying
            if (isPlaying) {
                consecutiveFailures = 0
                startTicker()
            } else {
                stopTicker()
            }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            currentSongId = mediaItem?.mediaId
            positionMs = 0L
            durationMs = controller?.duration?.takeIf { it > 0 } ?: 0L
            preResolveNext()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val duration = controller?.duration ?: 0L
            if (duration > 0) durationMs = duration
            if (playbackState == Player.STATE_READY) {
                consecutiveFailures = 0
                preResolveNext()
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            this@PlaybackController.repeatMode = repeatMode
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            this@PlaybackController.shuffleEnabled = shuffleModeEnabled
        }

        override fun onPlayerError(error: PlaybackException) {
            handlePlaybackError(error)
        }
    }

    fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                try {
                    val mediaController = future.get()
                    mediaController.addListener(listener)
                    controller = mediaController
                    connected = true
                    syncFrom(mediaController)
                    val action = pendingAction
                    pendingAction = null
                    action?.invoke()
                } catch (t: Throwable) {
                    errorMessage = t.message ?: "播放服务连接失败"
                    controllerFuture = null
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    fun release() {
        cancelSleepTimer()
        stopTicker()
        controller?.removeListener(listener)
        controller = null
        connected = false
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
    }

    fun clearError() {
        errorMessage = null
    }

    fun play(songs: List<Song>, startIndex: Int) {
        if (songs.isEmpty()) return
        val mediaController = controller
        if (mediaController == null) {
            connect()
            pendingAction = { play(songs, startIndex) }
            return
        }
        startQueue(songs, startIndex, autoPlay = true)
    }

    /**
     * 只装载队列、不开始播放（供「启动时恢复上次播放」用）。
     * 与 [play] 的唯一区别是最后不调 play()，所以不会一启动就出声。
     */
    fun prepare(songs: List<Song>, startIndex: Int) {
        if (songs.isEmpty()) return
        val mediaController = controller
        if (mediaController == null) {
            connect()
            pendingAction = { prepare(songs, startIndex) }
            return
        }
        startQueue(songs, startIndex, autoPlay = false)
    }

    private fun startQueue(songs: List<Song>, startIndex: Int, autoPlay: Boolean) {
        val mediaController = controller ?: return
        // 队列里若有「单曲加密但目录尚未解锁」的歌，先请用户输入目录密码，解锁成功后重放
        val lockedSong = songs.firstOrNull { it.encrypted && EncryptionSession.key(it.treeUri) == null }
        if (lockedSong != null && onNeedUnlock != null) {
            errorMessage = null
            preparingMessage = null
            onNeedUnlock?.invoke(lockedSong.treeUri) { startQueue(songs, startIndex, autoPlay) }
            return
        }
        val generation = ++playGeneration
        val index = startIndex.coerceIn(0, songs.lastIndex)
        val startSong = songs[index]
        currentQueue = songs
        attemptedTranscode.clear()
        consecutiveFailures = 0
        errorMessage = null
        positionMs = 0L
        durationMs = 0L

        val needsResolve = needsResolve(startSong)
        scope.launch {
            var resolved: Uri? = null
            if (needsResolve) {
                preparingMessage = prepareLabel(startSong)
                resolved = runCatching {
                    withContext(Dispatchers.IO) { resolver.resolve(startSong) }
                }.getOrNull()
            }
            if (generation != playGeneration) return@launch
            preparingMessage = null

            val items = songs.mapIndexed { i, song ->
                val uri = if (i == index) resolved ?: Uri.parse(song.uri) else Uri.parse(song.uri)
                song.toMediaItem(uri)
            }
            if (controller !== mediaController) return@launch
            mediaController.setMediaItems(items, index, 0L)
            mediaController.prepare()
            if (autoPlay) mediaController.play()
        }
    }

    /** 当前歌是否需要先解密或转码。 */
    private fun needsResolve(song: Song): Boolean =
        song.encrypted || isUnsupportedExt(song)

    private fun isUnsupportedExt(song: Song): Boolean {
        val ext = song.fileName.substringAfterLast('.', "").lowercase()
        return ext in NativelyUnsupported.EXTENSIONS
    }

    private fun prepareLabel(song: Song): String =
        if (song.encrypted) "正在解密「${song.title}」…" else "正在转换音频格式「${song.title}」…"

    /** 空闲时预先解析下一首（加密/转码），切歌更顺滑。 */
    private fun preResolveNext() {
        val mediaController = controller ?: return
        val nextIndex = mediaController.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET || nextIndex == mediaController.currentMediaItemIndex) return
        val song = currentQueue.getOrNull(nextIndex) ?: return
        if (!needsResolve(song)) return
        if (mediaController.getMediaItemAt(nextIndex).mediaId != song.id) return
        val generation = playGeneration
        scope.launch {
            val resolved = runCatching {
                withContext(Dispatchers.IO) { resolver.resolve(song) }
            }.getOrNull() ?: return@launch
            if (generation != playGeneration) return@launch
            val mc = controller ?: return@launch
            if (nextIndex >= mc.mediaItemCount) return@launch
            if (mc.getMediaItemAt(nextIndex).mediaId != song.id) return@launch
            val currentUri = mc.getMediaItemAt(nextIndex).localConfiguration?.uri
            if (currentUri != resolved) {
                runCatching { mc.replaceMediaItem(nextIndex, song.toMediaItem(resolved)) }
            }
        }
    }

    /**
     * 播放出错时的处理顺序：
     * 1) 本曲还没试过 FFmpeg 兜底 → 尝试转码后原位重播；
     * 2) 转码失败或已经试过 → 显示错误；若开了「出错自动跳过」就切到下一首。
     */
    private fun handlePlaybackError(error: PlaybackException) {
        val mc = controller
        val index = mc?.currentMediaItemIndex ?: C.INDEX_UNSET
        val song = currentQueue.getOrNull(index)
        if (mc == null || song == null) {
            errorMessage = "播放出错：${error.message ?: "未知错误"}"
            preparingMessage = null
            return
        }
        if (attemptedTranscode.add(song.id)) {
            val generation = playGeneration
            val startPosition = mc.currentPosition.coerceAtLeast(0L)
            preparingMessage = "正在尝试兼容播放「${song.title}」…"
            scope.launch {
                val resolved = runCatching {
                    withContext(Dispatchers.IO) { resolver.transcode(song) }
                }.getOrNull()
                if (generation != playGeneration) return@launch
                preparingMessage = null
                val mc2 = controller
                if (resolved != null && mc2 != null &&
                    index in 0 until mc2.mediaItemCount &&
                    mc2.getMediaItemAt(index).mediaId == song.id
                ) {
                    errorMessage = null
                    runCatching {
                        mc2.replaceMediaItem(index, song.toMediaItem(resolved))
                        mc2.seekTo(index, startPosition)
                        mc2.prepare()
                        mc2.play()
                    }
                } else {
                    handleTerminalError(error, song)
                }
            }
        } else {
            handleTerminalError(error, song)
        }
    }

    private fun handleTerminalError(error: PlaybackException?, song: Song?) {
        val mc = controller
        val title = song?.title ?: "当前曲目"
        val reason = when (error?.errorCode) {
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "文件不存在"
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "没有读取权限"
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "格式不支持"
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> "超出解码能力"
            else -> "无法播放"
        }
        preparingMessage = null
        errorMessage = "「$title」无法播放（$reason）"

        if (!skipOnError || mc == null || mc.mediaItemCount == 0) return

        consecutiveFailures += 1
        if (consecutiveFailures >= mc.mediaItemCount) {
            runCatching { mc.pause() }
            errorMessage = "已尝试全部 ${mc.mediaItemCount} 首，均无法播放"
            return
        }

        val current = mc.currentMediaItemIndex
        val next = mc.nextMediaItemIndex
        if (next == C.INDEX_UNSET || next == current) {
            runCatching { mc.pause() }
            errorMessage = "「$title」无法播放，没有可跳过的下一首"
            return
        }
        runCatching {
            mc.seekTo(next, 0L)
            mc.prepare()
            mc.play()
        }
        errorMessage = "「$title」无法播放，已自动跳过"
    }

    fun toggle() {
        val mediaController = controller ?: return
        if (mediaController.isPlaying) {
            mediaController.pause()
        } else {
            if (mediaController.playbackState == Player.STATE_IDLE) mediaController.prepare()
            mediaController.play()
        }
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    fun previous() {
        val mediaController = controller ?: return
        // 播了 3 秒以上，先回到本曲开头，符合主流播放器习惯
        if (mediaController.currentPosition > 3_000) mediaController.seekTo(0)
        else mediaController.seekToPreviousMediaItem()
    }

    /** 列表被锁定 / 加密后，把属于该列表的歌曲从当前队列摘掉，正在播的话先暂停。 */
    fun removeSongsFromQueue(
        songIds: Set<String>,
        notice: String = "加密列表已锁定，播放已停止",
    ) {
        if (songIds.isEmpty()) return
        val mediaController = controller
        val wasCurrent = currentSongId != null && currentSongId in songIds
        if (wasCurrent) runCatching { mediaController?.pause() }
        if (mediaController != null) {
            for (i in mediaController.mediaItemCount - 1 downTo 0) {
                if (mediaController.getMediaItemAt(i).mediaId in songIds) {
                    runCatching { mediaController.removeMediaItem(i) }
                }
            }
        }
        currentQueue = currentQueue.filterNot { it.id in songIds }
        if (wasCurrent) {
            currentSongId = mediaController?.currentMediaItem?.mediaId
            positionMs = 0L
            durationMs = 0L
            errorMessage = notice
        }
    }

    /**
     * 文件被删掉后把这首歌从当前队列里摘掉。
     * 如果删的正好是正在播的那首，先暂停再摘 —— 否则 Media3 会自动接着播下一首。
     */
    fun forgetSong(songId: String) {
        val mediaController = controller ?: run {
            currentQueue = currentQueue.filterNot { it.id == songId }
            return
        }
        val wasCurrent = currentSongId == songId
        if (wasCurrent) runCatching { mediaController.pause() }
        for (i in 0 until mediaController.mediaItemCount) {
            if (mediaController.getMediaItemAt(i).mediaId == songId) {
                runCatching { mediaController.removeMediaItem(i) }
                break
            }
        }
        currentQueue = currentQueue.filterNot { it.id == songId }
        if (wasCurrent) {
            // 摘掉当前项后 Media3 会切到下一首，重新同步一次，别把新曲目的时长留成 0
            positionMs = mediaController.currentPosition.coerceAtLeast(0L)
            durationMs = mediaController.duration.takeIf { it > 0 } ?: 0L
        }
    }

    fun seekTo(ms: Long) {
        val target = ms.coerceAtLeast(0L)
        controller?.seekTo(target)
        positionMs = target
    }

    fun seekToFraction(fraction: Float) {
        if (durationMs <= 0) return
        seekTo((durationMs * fraction.coerceIn(0f, 1f)).toLong())
    }

    fun cycleRepeatMode() {
        val mediaController = controller ?: return
        mediaController.repeatMode = when (mediaController.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun toggleShuffle() {
        val mediaController = controller ?: return
        mediaController.shuffleModeEnabled = !mediaController.shuffleModeEnabled
    }

    // ---- 定时退出 ----

    /**
     * 启动倒计时，到点后暂停播放并触发 [onSleepTimerEnd]。
     * 用「绝对结束时间」算剩余，而不是累加 delay，避免长时间运行后的漂移。
     */
    fun startSleepTimer(minutes: Int) {
        if (minutes <= 0) return
        sleepJob?.cancel()
        sleepTotalMinutes = minutes
        sleepRemainingMs = minutes * 60_000L
        sleepJob = scope.launch {
            val endAt = System.currentTimeMillis() + minutes * 60_000L
            while (isActive) {
                val left = endAt - System.currentTimeMillis()
                sleepRemainingMs = left.coerceAtLeast(0L)
                if (left <= 0L) break
                delay(500)
            }
            sleepJob = null
            sleepTotalMinutes = 0
            runCatching { controller?.pause() } // 到点先停止播放
            // 再按设置决定：退出应用，还是只停在这里
            if (sleepAction == SleepAction.EXIT) onSleepTimerEnd?.invoke()
        }
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        sleepRemainingMs = 0L
        sleepTotalMinutes = 0
    }

    private fun syncFrom(mediaController: MediaController) {
        currentSongId = mediaController.currentMediaItem?.mediaId
        isPlaying = mediaController.isPlaying
        repeatMode = mediaController.repeatMode
        shuffleEnabled = mediaController.shuffleModeEnabled
        positionMs = mediaController.currentPosition.coerceAtLeast(0L)
        durationMs = mediaController.duration.takeIf { it > 0 } ?: 0L
        if (mediaController.isPlaying) startTicker()
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                val mediaController = controller ?: break
                positionMs = mediaController.currentPosition.coerceAtLeast(0L)
                val duration = mediaController.duration
                if (duration > 0 && duration != durationMs) durationMs = duration
                delay(80)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    private fun Song.toMediaItem(uriOverride: Uri? = null): MediaItem = MediaItem.Builder()
        .setUri(uriOverride ?: Uri.parse(uri))
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(displayArtist)
                .setAlbumTitle(album)
                .build()
        )
        .build()
}
