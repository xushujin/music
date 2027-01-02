package com.azhan.music.ui.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.azhan.music.MusicApp
import com.azhan.music.data.AddResult
import com.azhan.music.data.DeleteResult
import com.azhan.music.data.Song
import com.azhan.music.data.isLocked
import com.azhan.music.ui.common.CryptoCoordinator
import com.azhan.music.ui.common.CryptoRequest
import com.azhan.music.ui.common.FavoriteButton
import com.azhan.music.ui.common.MiniPlayerBar
import com.azhan.music.ui.common.SongRow
import com.azhan.music.ui.common.rememberCryptoUiState
import com.azhan.music.ui.theme.Neu
import com.azhan.music.ui.theme.NeuAccentButton
import com.azhan.music.ui.theme.NeuButton
import com.azhan.music.ui.theme.NeuIconButton
import com.azhan.music.ui.theme.NeuShapes
import com.azhan.music.ui.theme.neuInset
import kotlinx.coroutines.launch

@Composable
fun PlaylistScreen(
    app: MusicApp,
    playlistId: String?,
    onBack: () -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val player = app.player
    val playlists by app.library.playlists.collectAsStateWithLifecycle()
    val favorites by app.library.favorites.collectAsStateWithLifecycle()
    val playlist = remember(playlists, playlistId) { playlists.firstOrNull { it.id == playlistId } }
    val snackbarHostState = remember { SnackbarHostState() }
    val cryptoUi = rememberCryptoUiState()
    var confirmRemove by remember { mutableStateOf(false) }
    var lockMenuOpen by remember { mutableStateOf(false) }
    // 删除文件是三步流程：1 = 选方式，2 = 说明后果，3 = 最终确认
    var deleteTarget by remember { mutableStateOf<Song?>(null) }
    var deleteStage by remember { mutableStateOf(0) }

    if (playlist == null) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Neu.Background),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "目录已不存在",
                    style = MaterialTheme.typography.titleMedium,
                    color = Neu.TextPrimary,
                )
                Spacer(Modifier.height(14.dp))
                TextButton(onClick = onBack) { Text("返回", color = Neu.Accent) }
            }
        }
        return
    }

    if (playlist.isLocked) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Neu.Background),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .background(Neu.SurfaceInset, NeuShapes.pill)
                        .neuInset(NeuShapes.pill, stroke = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = Neu.Accent,
                        modifier = Modifier.size(34.dp),
                    )
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    text = if (playlist.encrypted) "「${playlist.name}」已加密" else "「${playlist.name}」已锁定",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Neu.TextPrimary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "输入密码解锁后才会显示歌曲列表并允许播放",
                    style = MaterialTheme.typography.bodySmall,
                    color = Neu.TextSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                NeuAccentButton(onClick = { cryptoUi.open(CryptoRequest.Unlock(playlist)) }) {
                    Text(
                        text = "输入密码解锁",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(14.dp))
                TextButton(onClick = onBack) { Text("返回", color = Neu.Accent) }
            }
        }
        CryptoCoordinator(app = app, ui = cryptoUi, snackbarHostState = snackbarHostState)
        return
    }

    val lyricCount = remember(playlist.songs) { playlist.songs.count { it.lrcUri != null } }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            shape = NeuShapes.card,
            containerColor = Neu.SurfaceElevated,
            titleContentColor = Neu.TextPrimary,
            textContentColor = Neu.TextSecondary,
            title = { Text("移除目录", fontWeight = FontWeight.SemiBold) },
            text = {
                Text("只会从曲库移除「${playlist.name}」，不会删除你手机上的文件。")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    scope.launch {
                        val removed = app.library.remove(playlist.id)
                        if (removed) {
                            snackbarHostState.showSnackbar("已移除「${playlist.name}」")
                            onBack()
                        } else {
                            snackbarHostState.showSnackbar("目录里还有加密歌曲，请先解密再移除")
                        }
                    }
                }) { Text("移除", color = Neu.Accent, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text("取消", color = Neu.TextSecondary) }
            },
        )
    }

    // ---- 第一步：先选「只从列表移除」还是「连文件一起删」 ----
    val target = deleteTarget
    if (target != null && deleteStage == 1) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null; deleteStage = 0 },
            shape = NeuShapes.card,
            containerColor = Neu.SurfaceElevated,
            titleContentColor = Neu.TextPrimary,
            textContentColor = Neu.TextSecondary,
            title = { Text("删除「${target.title}」", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "仅移除：只从播放列表里拿掉，手机里的音频文件不动；" +
                        "重新扫描也不会再出现，误点可以在提示里撤销。\n\n" +
                        "删除文件：把手机里这个音频文件永久删掉，无法恢复。",
                )
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        deleteTarget = null
                        deleteStage = 0
                        scope.launch {
                            val removed = app.library.removeFromPlaylist(target.id)
                            if (removed == null) {
                                snackbarHostState.showSnackbar("这首歌已经不在曲库里了")
                                return@launch
                            }
                            val action = snackbarHostState.showSnackbar(
                                message = "已从列表移除「${removed.title}」，文件还在",
                                actionLabel = "撤销",
                                duration = SnackbarDuration.Long,
                            )
                            if (action == SnackbarResult.ActionPerformed) {
                                app.library.restoreSong(removed)
                                snackbarHostState.showSnackbar("已恢复「${removed.title}」")
                            }
                        }
                    }) {
                        Text("仅移除", color = Neu.Accent, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { deleteStage = 2 }) {
                        Text("删除文件…", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null; deleteStage = 0 }) {
                    Text("取消", color = Neu.TextSecondary)
                }
            },
        )
    }

    // ---- 第二步：选了「删除文件」才到这里，说明后果 ----
    if (target != null && deleteStage == 2) {
        AlertDialog(
            onDismissRequest = { deleteStage = 1 },
            shape = NeuShapes.card,
            containerColor = Neu.SurfaceElevated,
            titleContentColor = Neu.TextPrimary,
            textContentColor = Neu.TextSecondary,
            title = { Text("删除这个文件？", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "「${target.fileName}」将从手机存储中永久删除，" +
                        "同时从「${playlist.name}」里移除。\n\n" +
                        "注意：删的是真实的音频文件，不是只从列表里拿掉；" +
                        "不会进回收站，删了找不回来。",
                )
            },
            confirmButton = {
                TextButton(onClick = { deleteStage = 3 }) {
                    Text("继续", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteStage = 1 }) {
                    Text("返回", color = Neu.TextSecondary)
                }
            },
        )
    }

    // ---- 第三步：真正的最后确认 ----
    if (target != null && deleteStage == 3) {
        AlertDialog(
            onDismissRequest = { deleteStage = 2 },
            shape = NeuShapes.card,
            containerColor = Neu.SurfaceElevated,
            titleContentColor = Neu.TextPrimary,
            textContentColor = Neu.TextSecondary,
            title = { Text("再次确认", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "确定要永久删除「${target.fileName}」吗？\n\n" +
                        "文件会立刻从设备上消失，无法恢复。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val song = target
                    deleteTarget = null
                    deleteStage = 0
                    scope.launch {
                        when (val result = app.library.deleteSong(song.id)) {
                            is DeleteResult.Deleted -> {
                                player.forgetSong(song.id)
                                app.lyricPrefs.removeOffset(song.id)
                                snackbarHostState.showSnackbar(
                                    if (result.fileMissing) {
                                        "「${result.title}」的文件已不存在，已从曲库移除"
                                    } else {
                                        "已删除「${result.title}」"
                                    }
                                )
                            }

                            is DeleteResult.Failed -> snackbarHostState.showSnackbar(result.message)
                        }
                    }
                }) {
                    Text("永久删除", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteStage = 2 }) {
                    Text("取消", color = Neu.TextSecondary)
                }
            },
        )
    }

    Scaffold(
        containerColor = Neu.Background,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    shape = NeuShapes.chip,
                    containerColor = Neu.SnackbarBackground,
                    contentColor = Neu.SnackbarContent,
                    actionContentColor = Neu.AccentSoft,
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Neu.Background)
                .padding(padding),
        ) {
            // 顶部栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NeuIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    onClick = onBack,
                    contentDescription = "返回",
                    size = 44.dp,
                    iconSize = 20.dp,
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = playlist.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Neu.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = (if (playlist.encrypted) "已加密 · " else if (playlist.listLocked) "已锁定 · " else "") +
                            if (lyricCount > 0) {
                                "${playlist.songs.size} 首 · $lyricCount 首配词"
                            } else {
                                "${playlist.songs.size} 首"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = Neu.TextSecondary,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box {
                    NeuIconButton(
                        icon = if (playlist.encrypted || playlist.listLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                        onClick = {
                            when {
                                playlist.lock == null -> cryptoUi.open(CryptoRequest.SetLock(playlist))
                                playlist.encrypted -> scope.launch {
                                    val ids = playlist.songs.map { it.id }.toSet()
                                    player.removeSongsFromQueue(ids)
                                    app.library.lockPlaylist(playlist.id)
                                    snackbarHostState.showSnackbar("已锁定「${playlist.name}」")
                                }
                                else -> lockMenuOpen = true
                            }
                        },
                        contentDescription = when {
                            playlist.lock == null -> "设置锁定密码"
                            playlist.encrypted -> "锁定列表"
                            else -> "锁定或加密列表"
                        },
                        size = 42.dp,
                        iconSize = 19.dp,
                        tint = if (playlist.encrypted || playlist.listLocked) Neu.Accent else Neu.TextSecondary,
                    )
                    if (!playlist.encrypted && playlist.lock != null) {
                        DropdownMenu(
                            expanded = lockMenuOpen,
                            onDismissRequest = { lockMenuOpen = false },
                            containerColor = Neu.SurfaceElevated,
                            shape = NeuShapes.chip,
                        ) {
                            DropdownMenuItem(
                                text = { Text("锁定列表", color = Neu.TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Lock, contentDescription = null, tint = Neu.Accent)
                                },
                                onClick = {
                                    lockMenuOpen = false
                                    scope.launch {
                                        val ids = playlist.songs.map { it.id }.toSet()
                                        player.removeSongsFromQueue(ids)
                                        app.library.lockPlaylist(playlist.id)
                                        snackbarHostState.showSnackbar("已锁定「${playlist.name}」")
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("加密列表…", color = Neu.TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Lock, contentDescription = null, tint = Neu.Accent)
                                },
                                onClick = {
                                    lockMenuOpen = false
                                    cryptoUi.open(CryptoRequest.Encrypt(playlist))
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                NeuIconButton(
                    icon = Icons.Filled.Refresh,
                    onClick = {
                        scope.launch {
                            val result = app.library.rescan(playlist.id)
                            snackbarHostState.showSnackbar(
                                when (result) {
                                    is AddResult.Rescanned -> "已更新，共 ${result.count} 首"
                                    is AddResult.Failed -> "失败：${result.message}"
                                    is AddResult.Added -> "已更新，共 ${result.count} 首"
                                    is AddResult.Encrypted -> "检测到加密目录，请先解除加密再重扫"
                                }
                            )
                        }
                    },
                    contentDescription = "重新扫描",
                    size = 42.dp,
                    iconSize = 19.dp,
                    tint = Neu.Accent,
                )
                Spacer(Modifier.width(8.dp))
                NeuIconButton(
                    icon = Icons.Filled.Delete,
                    onClick = {
                        if (playlist.encrypted || playlist.songs.any { it.encrypted || it.lrcEncrypted }) {
                            scope.launch {
                                snackbarHostState.showSnackbar("目录里还有加密歌曲，请先解密再移除")
                            }
                        } else {
                            confirmRemove = true
                        }
                    },
                    contentDescription = "移除目录",
                    size = 42.dp,
                    iconSize = 19.dp,
                    tint = Neu.TextSecondary,
                )
            }

            if (playlist.songs.isEmpty()) {
                EmptyHint(
                    text = "这个目录里没有找到音频文件",
                    modifier = Modifier.weight(1f),
                )
            } else {
                // 快捷播放操作条
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    NeuAccentButton(
                        onClick = {
                            player.play(playlist.songs, 0)
                            onOpenPlayer()
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "播放全部",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    NeuButton(
                        onClick = {
                            player.play(playlist.songs.shuffled(), 0)
                            onOpenPlayer()
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            Icons.Filled.Shuffle,
                            contentDescription = null,
                            tint = Neu.Accent,
                            modifier = Modifier.size(17.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "随机聆听",
                            color = Neu.TextPrimary,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(playlist.songs, key = { _, song -> song.id }) { index, song ->
                        val isCurrent = song.id == player.currentSongId
                        SongRow(
                            song = song,
                            index = index,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && player.isPlaying,
                            onClick = {
                                player.play(playlist.songs, index)
                                onOpenPlayer()
                            },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    // 整列表加密走自己的解锁/解除加密入口，这里只管单曲加密
                                    if (!playlist.encrypted) {
                                        val songEncrypted = song.encrypted || song.lrcEncrypted
                                        NeuIconButton(
                                            icon = if (songEncrypted) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                            onClick = {
                                                if (playlist.lock == null) {
                                                    // 必须先给列表设锁定密码，单曲加密/解密都复用它
                                                    cryptoUi.open(CryptoRequest.SetLock(playlist))
                                                } else {
                                                    cryptoUi.open(
                                                        if (songEncrypted) {
                                                            CryptoRequest.DecryptSong(song, playlist)
                                                        } else {
                                                            CryptoRequest.EncryptSong(song, playlist)
                                                        },
                                                    )
                                                }
                                            },
                                            contentDescription = if (songEncrypted) "解密这首歌" else "加密这首歌",
                                            size = 34.dp,
                                            iconSize = 17.dp,
                                            tint = if (songEncrypted) Neu.Accent else Neu.TextSecondary,
                                        )
                                        Spacer(Modifier.width(2.dp))
                                    }
                                    NeuIconButton(
                                        icon = Icons.Outlined.DeleteOutline,
                                        onClick = {
                                            deleteTarget = song
                                            deleteStage = 1
                                        },
                                        contentDescription = "删除",
                                        size = 34.dp,
                                        iconSize = 17.dp,
                                        tint = Neu.TextSecondary,
                                    )
                                    Spacer(Modifier.width(2.dp))
                                    FavoriteButton(
                                        isFavorite = song.id in favorites,
                                        songTitle = song.title,
                                        size = 34.dp,
                                    ) {
                                        scope.launch { app.library.toggleFavorite(song.id) }
                                    }
                                }
                            },
                        )
                    }
                }
            }

            MiniPlayerBar(app = app, onClick = onOpenPlayer)
        }
    }

    CryptoCoordinator(
        app = app,
        ui = cryptoUi,
        snackbarHostState = snackbarHostState,
        onOpenPlaylist = {},
    )
}

/** 列表区的居中空态提示。 */
@Composable
private fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .background(Neu.SurfaceInset, NeuShapes.pill)
                    .neuInset(NeuShapes.pill, stroke = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.FolderOff,
                    contentDescription = null,
                    tint = Neu.TextSecondary,
                    modifier = Modifier.size(34.dp),
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = Neu.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}
