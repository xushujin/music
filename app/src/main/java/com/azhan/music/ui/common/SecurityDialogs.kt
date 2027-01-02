package com.azhan.music.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.azhan.music.MusicApp
import com.azhan.music.data.CryptoProgress
import com.azhan.music.data.CryptoResult
import com.azhan.music.data.Playlist
import com.azhan.music.data.Song
import com.azhan.music.ui.theme.Neu
import com.azhan.music.ui.theme.NeuShapes
import kotlinx.coroutines.launch

/** 加密相关弹窗请求。 */
sealed interface CryptoRequest {
    /** 为列表设置锁定密码（前置步骤，之后列表加密与单曲加密都复用它）。 */
    data class SetLock(val playlist: Playlist) : CryptoRequest
    /** 清除列表锁定密码（须无密文）。 */
    data class ClearLock(val playlist: Playlist) : CryptoRequest
    /** 用已设的列表锁定密码加密所有未加密文件并锁定清单。 */
    data class Encrypt(val playlist: Playlist) : CryptoRequest
    data class Unlock(val playlist: Playlist, val openAfter: Boolean = false) : CryptoRequest
    data class Decrypt(val playlist: Playlist) : CryptoRequest
    /** 用列表锁定密码单独加密一首歌。 */
    data class EncryptSong(val song: Song, val playlist: Playlist) : CryptoRequest
    /** 单曲解密：还原这一首的明文文件。 */
    data class DecryptSong(val song: Song, val playlist: Playlist) : CryptoRequest
    /** 播放加密单曲前按需解锁目录密钥；onUnlocked 在解锁成功后回调（用于重试播放）。 */
    data class UnlockSongs(val playlist: Playlist, val onUnlocked: () -> Unit = {}) : CryptoRequest
    /** 卸载重装后添加到一个加密目录：凭原列表锁定密码恢复清单与密文。 */
    data class Restore(val treeUri: String, val name: String, val openAfter: Boolean = false) : CryptoRequest
}

/** 首页 / 播放列表页共用的加密弹窗状态。 */
class CryptoUiState {
    var request by mutableStateOf<CryptoRequest?>(null)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    fun open(req: CryptoRequest) {
        error = null
        request = req
    }

    fun close() {
        if (busy) return
        request = null
        error = null
    }
}

@Composable
fun rememberCryptoUiState(): CryptoUiState = androidx.compose.runtime.remember { CryptoUiState() }

/**
 * 渲染加密相关的弹窗（密码输入 + 加解密进度），并负责调用仓库执行操作。
 * 放在首页 / 播放列表页的 Scaffold 外层即可。
 *
 * 加密（列表 / 单曲）本身不弹密码框，直接用会话里的列表密钥；
 * 只有解密、解锁、设置/清除密码才需要输入密码。
 */
@Composable
fun CryptoCoordinator(
    app: MusicApp,
    ui: CryptoUiState,
    snackbarHostState: SnackbarHostState,
    onOpenPlaylist: (String) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val progress by app.library.cryptoProgress.collectAsStateWithLifecycle()
    val current = ui.request

    // 加密动作直接执行（不用密码框）；会话无密钥时转为输一次密码解锁，再自动继续加密
    LaunchedEffect(current) {
        when (val request = current) {
            is CryptoRequest.Encrypt -> performEncrypt(
                app, ui, snackbarHostState, request.playlist, song = null,
                retry = { ui.open(CryptoRequest.Encrypt(request.playlist)) },
            )
            is CryptoRequest.EncryptSong -> performEncrypt(
                app, ui, snackbarHostState, request.playlist, song = request.song,
                retry = { ui.open(CryptoRequest.EncryptSong(request.song, request.playlist)) },
            )
            else -> Unit
        }
    }

    when (current) {
        null, is CryptoRequest.Encrypt, is CryptoRequest.EncryptSong -> Unit
        else -> PasswordDialog(
            request = current,
            busy = ui.busy,
            error = ui.error,
            onDismiss = ui::close,
            onSubmit = { password ->
                val request = ui.request ?: return@PasswordDialog
                ui.busy = true
                ui.error = null
                scope.launch {
                    val message = when (request) {
                        is CryptoRequest.SetLock -> when (val result = app.library.setPlaylistLock(request.playlist.id, password)) {
                            is CryptoResult.LockSet -> {
                                ui.request = null
                                "已为「${result.name}」设置密码并锁定列表"
                            }
                            is CryptoResult.Failed -> {
                                ui.error = result.message
                                null
                            }
                            else -> null
                        }

                        is CryptoRequest.ClearLock -> when (val result = app.library.clearPlaylistLock(request.playlist.id, password)) {
                            is CryptoResult.LockSet -> {
                                ui.request = null
                                "已清除「${result.name}」的锁定密码"
                            }
                            is CryptoResult.Failed -> {
                                ui.error = result.message
                                null
                            }
                            else -> null
                        }

                        is CryptoRequest.Unlock -> when (val result = app.library.unlockPlaylist(request.playlist.id, password)) {
                            is CryptoResult.Unlocked -> {
                                ui.request = null
                                if (request.openAfter) onOpenPlaylist(request.playlist.id)
                                "已解锁「${request.playlist.name}」，共 ${result.count} 首"
                            }
                            is CryptoResult.Failed -> {
                                ui.error = result.message
                                null
                            }
                            else -> null
                        }

                        is CryptoRequest.Decrypt -> when (val result = app.library.decryptPlaylist(request.playlist.id, password)) {
                            is CryptoResult.Decrypted -> {
                                ui.request = null
                                if (result.failed.isEmpty()) {
                                    "已解除加密「${request.playlist.name}」，还原 ${result.count} 首，列表保持锁定"
                                } else {
                                    "已还原 ${result.count} 首，仍有 ${result.failed.size} 首未还原（列表保持加密）：${result.failed.first()}"
                                }
                            }
                            is CryptoResult.Failed -> {
                                ui.error = result.message
                                null
                            }
                            else -> null
                        }

                        is CryptoRequest.DecryptSong -> when (val result = app.library.decryptSong(request.song.id, password)) {
                            is CryptoResult.Decrypted -> {
                                ui.request = null
                                app.player.removeSongsFromQueue(setOf(request.song.id))
                                "已解密「${request.song.title}」，还原为原文件"
                            }
                            is CryptoResult.Failed -> {
                                ui.error = result.message
                                null
                            }
                            else -> null
                        }

                        is CryptoRequest.UnlockSongs -> when (val result = app.library.unlockDirectoryKey(request.playlist.id, password)) {
                            is CryptoResult.Unlocked -> {
                                ui.request = null
                                request.onUnlocked()
                                null
                            }
                            is CryptoResult.Failed -> {
                                ui.error = result.message
                                null
                            }
                            else -> null
                        }

                        is CryptoRequest.Restore -> when (val result = app.library.restoreEncryptedDirectory(request.treeUri, password)) {
                            is CryptoResult.Restored -> {
                                ui.request = null
                                if (request.openAfter) onOpenPlaylist(request.treeUri)
                                when {
                                    result.missing > 0 ->
                                        "已恢复「${result.name}」，共 ${result.count} 首（${result.missing} 首密文缺失）"
                                    result.encryptedCount > 0 ->
                                        "已恢复「${result.name}」，共 ${result.count} 首（其中 ${result.encryptedCount} 首已加密）"
                                    else ->
                                        "已恢复「${result.name}」，共 ${result.count} 首"
                                }
                            }
                            is CryptoResult.Failed -> {
                                ui.error = result.message
                                null
                            }
                            else -> null
                        }

                        is CryptoRequest.Encrypt, is CryptoRequest.EncryptSong -> null
                    }
                    ui.busy = false
                    if (message != null) {
                        snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Long)
                    }
                }
            },
        )
    }

    progress?.let { CryptoProgressDialog(it) }
}

/** 执行一次加密；若会话无密钥则先弹一次密码解锁，解锁成功后自动重试。 */
private suspend fun performEncrypt(
    app: MusicApp,
    ui: CryptoUiState,
    snackbarHostState: SnackbarHostState,
    playlist: Playlist,
    song: Song?,
    retry: () -> Unit,
) {
    ui.busy = true
    when (val result = if (song == null) app.library.encryptPlaylist(playlist.id) else app.library.encryptSong(song.id)) {
        is CryptoResult.NeedUnlock -> {
            ui.busy = false
            ui.open(CryptoRequest.UnlockSongs(playlist, onUnlocked = retry))
        }
        is CryptoResult.Encrypted -> {
            ui.request = null
            ui.busy = false
            app.player.removeSongsFromQueue(
                if (song == null) playlist.songs.map { it.id }.toSet() else setOf(song.id),
                notice = if (song == null) "列表已加密，播放已停止" else "歌曲已加密，请重新播放并输入密码",
            )
            val message = if (song == null) {
                if (result.failed.isEmpty()) {
                    "已加密「${playlist.name}」，共 ${result.count} 首（原文件已替换为密文）"
                } else {
                    "已加密 ${result.count} 首，${result.failed.size} 首失败：${result.failed.first()}"
                }
            } else {
                "已加密「${song.title}」（原文件已替换为隐藏密文）"
            }
            snackbarHostState.showSnackbar(message, duration = SnackbarDuration.Long)
        }
        is CryptoResult.Failed -> {
            ui.busy = false
            ui.request = null
            snackbarHostState.showSnackbar(result.message, duration = SnackbarDuration.Long)
        }
        else -> ui.busy = false
    }
}

/**
 * 播放加密单曲时的按需解锁弹窗，挂在 AppRoot 上全局生效。
 * 不渲染进度弹窗，避免与页面级 CryptoCoordinator 重复。
 */
@Composable
fun UnlockSongsCoordinator(app: MusicApp, ui: CryptoUiState) {
    val scope = rememberCoroutineScope()
    val request = ui.request as? CryptoRequest.UnlockSongs ?: return
    PasswordDialog(
        request = request,
        busy = ui.busy,
        error = ui.error,
        onDismiss = ui::close,
        onSubmit = { password ->
            ui.busy = true
            ui.error = null
            scope.launch {
                when (val result = app.library.unlockDirectoryKey(request.playlist.id, password)) {
                    is CryptoResult.Unlocked -> {
                        ui.request = null
                        request.onUnlocked()
                    }
                    is CryptoResult.Failed -> ui.error = result.message
                    else -> Unit
                }
                ui.busy = false
            }
        },
    )
}

/** 锁定列表并停止正在播放的加密歌曲（两个页面共用的动作）。 */
fun lockPlaylistNow(app: MusicApp, playlist: Playlist) {
    val ids = playlist.songs.map { it.id }.toSet()
    app.player.removeSongsFromQueue(ids)
    // 调用方负责在协程里调用 app.library.lockPlaylist(playlist.id)
}

@Composable
private fun PasswordDialog(
    request: CryptoRequest,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var password by androidx.compose.runtime.remember(request) { mutableStateOf("") }
    var confirm by androidx.compose.runtime.remember(request) { mutableStateOf("") }
    var localError by androidx.compose.runtime.remember(request) { mutableStateOf<String?>(null) }

    val isDecryptAction = request is CryptoRequest.Decrypt || request is CryptoRequest.DecryptSong ||
        request is CryptoRequest.ClearLock
    // 只有「设置列表锁定密码」才是设新密码；其余操作都是输入已设的列表锁定密码
    val needsNewPassword = request is CryptoRequest.SetLock
    val title = when (request) {
        is CryptoRequest.SetLock -> "设置「${request.playlist.name}」的锁定密码"
        is CryptoRequest.ClearLock -> "清除「${request.playlist.name}」的锁定密码"
        is CryptoRequest.Encrypt -> "加密「${request.playlist.name}」"
        is CryptoRequest.Unlock -> "解锁「${request.playlist.name}」"
        is CryptoRequest.Decrypt -> "解除加密「${request.playlist.name}」"
        is CryptoRequest.EncryptSong -> "加密「${request.song.title}」"
        is CryptoRequest.DecryptSong -> "解密「${request.song.title}」"
        is CryptoRequest.UnlockSongs -> "输入列表锁定密码"
        is CryptoRequest.Restore -> "恢复加密目录「${request.name}」"
    }
    val desc = when (request) {
        is CryptoRequest.SetLock ->
            "为这个列表设置锁定密码，设置后列表会立即锁定：歌名与歌曲列表在应用内隐藏，需要输入密码才能查看。\n\n" +
                "这一步不会改动任何文件，音频文件是否加密由「加密列表」或单曲加密单独决定。\n\n" +
                "密码不会保存、也无法找回，请务必牢记。"
        is CryptoRequest.ClearLock ->
            "清除后这个列表不再有锁定密码，已锁定的列表会恢复为直接可见。\n\n" +
                "需要输入当前密码确认（仅在没有密文时可清除）。"
        is CryptoRequest.Encrypt ->
            "将用列表锁定密码把目录里所有尚未加密的音频与歌词改成隐藏的密文文件；" +
                "已经单独加密的歌会直接跳过。\n\n请输入列表锁定密码确认。"
        is CryptoRequest.Unlock ->
            "输入密码后才会在应用内显示并播放这个锁定列表的歌曲。"
        is CryptoRequest.Decrypt ->
            "解除加密会把音频和歌词还原成原来的明文文件并删除密文文件。\n\n" +
                "需要输入当前密码确认。"
        is CryptoRequest.EncryptSong ->
            "仅把这首歌（及同名歌词）改成隐藏的密文文件，目录里其他歌曲不受影响，歌名仍然可见。\n\n" +
                "请输入列表锁定密码确认。"
        is CryptoRequest.DecryptSong ->
            "将把这首歌（及同名歌词）还原成原来的明文文件。\n\n请输入列表锁定密码。"
        is CryptoRequest.UnlockSongs ->
            "会话重启后需要重新输入列表锁定密码，才能继续解密播放或加密文件。"
        is CryptoRequest.Restore ->
            "检测到这个目录里有轻响自描述加密文件（QYENC002）。\n\n" +
                "每个密文文件头部都带有密码包裹的密钥与加密的原文件名信息，" +
                "输入当时设置的文件密钥密码即可逐文件找回歌曲清单并继续播放或解密；没有密码无法恢复。"
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = NeuShapes.card,
        containerColor = Neu.SurfaceElevated,
        titleContentColor = Neu.TextPrimary,
        textContentColor = Neu.TextSecondary,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(desc, style = MaterialTheme.typography.bodySmall, color = Neu.TextSecondary)
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; localError = null },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    singleLine = true,
                    label = { Text(if (needsNewPassword) "设置密码（至少 4 位）" else "密码") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                if (needsNewPassword) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { confirm = it; localError = null },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        singleLine = true,
                        label = { Text("再输入一次密码") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    )
                }
                val shownError = localError ?: error
                if (!shownError.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = shownError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    val pwd = password
                    if (needsNewPassword) {
                        when {
                            pwd.length < 4 -> localError = "密码至少需要 4 位"
                            pwd != confirm -> localError = "两次输入的密码不一致"
                            else -> onSubmit(pwd)
                        }
                    } else if (pwd.isEmpty()) {
                        localError = "请输入密码"
                    } else {
                        onSubmit(pwd)
                    }
                },
            ) {
                Text(
                    text = when {
                        busy -> "处理中…"
                        request is CryptoRequest.SetLock -> "设置密码"
                        request is CryptoRequest.ClearLock -> "清除密码"
                        request is CryptoRequest.Restore -> "恢复"
                        isDecryptAction -> "解除加密"
                        else -> "解锁"
                    },
                    color = if (busy) Neu.TextSecondary else Neu.Accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("取消", color = Neu.TextSecondary)
            }
        },
    )
}

@Composable
private fun CryptoProgressDialog(progress: CryptoProgress) {
    val actionText = if (progress.action == com.azhan.music.data.CryptoAction.ENCRYPT) "正在加密" else "正在解除加密"
    AlertDialog(
        onDismissRequest = {},
        shape = NeuShapes.card,
        containerColor = Neu.SurfaceElevated,
        titleContentColor = Neu.TextPrimary,
        textContentColor = Neu.TextSecondary,
        title = { Text(actionText, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = "${progress.completed} / ${progress.total}" +
                        if (progress.currentName.isNotBlank()) " · ${progress.currentName}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = Neu.TextSecondary,
                    maxLines = 2,
                )
                Spacer(Modifier.height(12.dp))
                if (progress.total > 0) {
                    LinearProgressIndicator(
                        progress = { progress.completed.toFloat() / progress.total },
                        modifier = Modifier.fillMaxWidth(),
                        color = Neu.Accent,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = Neu.Accent,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "请保持应用在前台，处理完成前不要退出",
                    style = MaterialTheme.typography.bodySmall,
                    color = Neu.TextSecondary,
                )
            }
        },
        confirmButton = {},
    )
}
