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
import com.azhan.music.ui.theme.Neu
import com.azhan.music.ui.theme.NeuShapes
import kotlinx.coroutines.launch

/** 加密相关弹窗请求。 */
sealed interface CryptoRequest {
    data class Encrypt(val playlist: Playlist) : CryptoRequest
    data class Unlock(val playlist: Playlist, val openAfter: Boolean = false) : CryptoRequest
    data class Decrypt(val playlist: Playlist) : CryptoRequest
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
 * 渲染加密相关的两个弹窗（密码输入 + 加解密进度），并负责调用仓库执行操作。
 * 放在首页 / 播放列表页的 Scaffold 外层即可。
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

    ui.request?.let { request ->
        PasswordDialog(
            request = request,
            busy = ui.busy,
            error = ui.error,
            onDismiss = ui::close,
            onSubmit = { password ->
                val current = ui.request ?: return@PasswordDialog
                ui.busy = true
                ui.error = null
                scope.launch {
                    val message = when (current) {
                        is CryptoRequest.Encrypt -> when (val result = app.library.encryptPlaylist(current.playlist.id, password)) {
                            is CryptoResult.Encrypted -> {
                                ui.request = null
                                app.player.removeSongsFromQueue(
                                    current.playlist.songs.map { it.id }.toSet(),
                                    notice = "列表已加密，播放已停止",
                                )
                                if (result.failed.isEmpty()) {
                                    "已加密「${current.playlist.name}」，共 ${result.count} 首（原文件已替换为密文）"
                                } else {
                                    "已加密 ${result.count} 首，${result.failed.size} 首失败：${result.failed.first()}"
                                }
                            }
                            is CryptoResult.Failed -> {
                                ui.error = result.message
                                null
                            }
                            else -> null
                        }

                        is CryptoRequest.Unlock -> when (val result = app.library.unlockPlaylist(current.playlist.id, password)) {
                            is CryptoResult.Unlocked -> {
                                ui.request = null
                                if (current.openAfter) onOpenPlaylist(current.playlist.id)
                                "已解锁「${current.playlist.name}」，共 ${result.count} 首"
                            }
                            is CryptoResult.Failed -> {
                                ui.error = result.message
                                null
                            }
                            else -> null
                        }

                        is CryptoRequest.Decrypt -> when (val result = app.library.decryptPlaylist(current.playlist.id, password)) {
                            is CryptoResult.Decrypted -> {
                                ui.request = null
                                if (result.failed.isEmpty()) {
                                    "已解除加密「${current.playlist.name}」，还原 ${result.count} 首"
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

    val isEncrypt = request is CryptoRequest.Encrypt
    val title = when (request) {
        is CryptoRequest.Encrypt -> "加密「${request.playlist.name}」"
        is CryptoRequest.Unlock -> "解锁「${request.playlist.name}」"
        is CryptoRequest.Decrypt -> "解除加密「${request.playlist.name}」"
    }
    val desc = when (request) {
        is CryptoRequest.Encrypt ->
            "将用 AES-256 加密目录里的音频与歌词文件，并把它们改成隐藏的密文文件；" +
                "原文件名会被隐藏。\n\n密码不会保存、也无法找回，忘记密码将无法恢复这些文件。"
        is CryptoRequest.Unlock ->
            "输入密码后才会在应用内显示并播放这个加密列表的歌曲。"
        is CryptoRequest.Decrypt ->
            "解除加密会把音频和歌词还原成原来的明文文件并删除密文文件。\n\n" +
                "需要输入当前密码确认。"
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
                    label = { Text(if (isEncrypt) "设置密码（至少 4 位）" else "密码") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                if (isEncrypt) {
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
                    if (isEncrypt) {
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
                        isEncrypt -> "开始加密"
                        request is CryptoRequest.Unlock -> "解锁"
                        else -> "解除加密"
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
