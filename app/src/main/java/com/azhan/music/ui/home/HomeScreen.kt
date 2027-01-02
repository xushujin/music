package com.azhan.music.ui.home

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.azhan.music.MusicApp
import com.azhan.music.data.AddResult
import com.azhan.music.data.Playlist
import com.azhan.music.data.ScanState
import com.azhan.music.data.isLocked
import com.azhan.music.ui.common.AcousticDisc
import com.azhan.music.ui.common.CryptoCoordinator
import com.azhan.music.ui.common.CryptoRequest
import com.azhan.music.ui.common.MiniPlayerBar
import com.azhan.music.ui.common.rememberCryptoUiState
import com.azhan.music.ui.theme.Neu
import com.azhan.music.ui.theme.NeuAccentButton
import com.azhan.music.ui.theme.NeuBox
import com.azhan.music.ui.theme.NeuIconButton
import com.azhan.music.ui.theme.NeuShapes
import com.azhan.music.ui.theme.neuInset
import com.azhan.music.ui.theme.neuRaised
import com.azhan.music.ui.theme.neuRim
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    app: MusicApp,
    onOpenPlaylist: (String) -> Unit,
    onOpenFavorites: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playlists by app.library.playlists.collectAsStateWithLifecycle()
    val favorites by app.library.favorites.collectAsStateWithLifecycle()
    val scanning by app.library.scanning.collectAsStateWithLifecycle()
    val favoriteCount = remember(playlists, favorites) { app.library.favoriteSongs().size }
    val totalSongs = remember(playlists) { playlists.sumOf { it.songs.size } }
    val snackbarHostState = remember { SnackbarHostState() }
    val cryptoUi = rememberCryptoUiState()

    val directoryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val readWrite = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            val granted = runCatching {
                context.contentResolver.takePersistableUriPermission(uri, readWrite)
            }.isSuccess
            if (!granted) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            scope.launch {
                val result = app.library.addDirectory(uri)
                if (result is AddResult.Encrypted) {
                    // 卸载重装前的加密目录：弹窗输原列表锁定密码恢复
                    cryptoUi.open(CryptoRequest.Restore(result.treeUri, result.name, openAfter = true))
                } else {
                    snackbarHostState.showSnackbar(result.toMessage())
                }
            }
        }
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
            // 品牌顶栏：轻响 + 曲库概览 + 快捷操作
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 18.dp, top = 16.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "轻响",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            color = Neu.TextPrimary,
                        )
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(Neu.Accent, CircleShape),
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (playlists.isEmpty()) {
                            "纯粹本地声学聆听"
                        } else {
                            "${playlists.size} 个目录 · 共 $totalSongs 首"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Neu.TextSecondary,
                    )
                }
                NeuIconButton(
                    icon = Icons.Filled.Search,
                    onClick = onOpenSearch,
                    contentDescription = "搜索全部目录",
                    size = 44.dp,
                    iconSize = 20.dp,
                    tint = Neu.TextSecondary,
                )
                Spacer(Modifier.width(8.dp))
                NeuIconButton(
                    icon = Icons.Filled.CreateNewFolder,
                    onClick = { directoryPicker.launch(null) },
                    contentDescription = "添加音乐目录",
                    size = 44.dp,
                    iconSize = 20.dp,
                    tint = Neu.Accent,
                )
                Spacer(Modifier.width(8.dp))
                NeuIconButton(
                    icon = Icons.Filled.Settings,
                    onClick = onOpenSettings,
                    contentDescription = "设置",
                    size = 44.dp,
                    iconSize = 20.dp,
                    tint = Neu.TextSecondary,
                )
            }

            Box(Modifier.weight(1f)) {
                if (playlists.isEmpty()) {
                    EmptyLibrary(
                        onAdd = { directoryPicker.launch(null) },
                        modifier = Modifier.align(Alignment.Center),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 18.dp,
                            end = 18.dp,
                            top = 8.dp,
                            bottom = 18.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        item(key = "favorites") {
                            FavoritesHeroCard(count = favoriteCount, onClick = onOpenFavorites)
                        }

                        item(key = "section_folders") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 6.dp, end = 6.dp, top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "音乐目录",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Neu.TextSecondary,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${playlists.size} 个播放列表",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Neu.TextSecondary.copy(alpha = 0.78f),
                                )
                            }
                        }

                        items(playlists, key = { it.id }) { playlist ->
                            PlaylistCard(
                                playlist = playlist,
                                onClick = {
                                    if (playlist.isLocked) {
                                        cryptoUi.open(CryptoRequest.Unlock(playlist, openAfter = true))
                                    } else {
                                        onOpenPlaylist(playlist.id)
                                    }
                                },
                                onRescan = {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            app.library.rescan(playlist.id).toMessage()
                                        )
                                    }
                                },
                                onSetLock = { cryptoUi.open(CryptoRequest.SetLock(playlist)) },
                                onClearLock = { cryptoUi.open(CryptoRequest.ClearLock(playlist)) },
                                onEncrypt = { cryptoUi.open(CryptoRequest.Encrypt(playlist)) },
                                onUnlock = {
                                    cryptoUi.open(CryptoRequest.Unlock(playlist, openAfter = true))
                                },
                                onLock = {
                                    scope.launch {
                                        val ids = playlist.songs.map { it.id }.toSet()
                                        app.player.removeSongsFromQueue(ids)
                                        app.library.lockPlaylist(playlist.id)
                                        snackbarHostState.showSnackbar("已锁定「${playlist.name}」")
                                    }
                                },
                                onDecrypt = { cryptoUi.open(CryptoRequest.Decrypt(playlist)) },
                                onRemove = {
                                    scope.launch {
                        val removed = app.library.remove(playlist.id)
                        val msg = if (removed) {
                            "已移除「${playlist.name}」"
                        } else {
                            "目录里还有加密歌曲或列表已锁定，请先解锁并解密再移除"
                        }
                                        snackbarHostState.showSnackbar(msg)
                                    }
                                },
                            )
                        }
                    }
                }

                ScanBannerOverlay(
                    state = scanning,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            MiniPlayerBar(app = app, onClick = onOpenPlayer)
        }
    }

    CryptoCoordinator(
        app = app,
        ui = cryptoUi,
        snackbarHostState = snackbarHostState,
        onOpenPlaylist = onOpenPlaylist,
    )
}

private fun AddResult.toMessage(): String = when (this) {
    is AddResult.Added -> "已添加「$name」，共 $count 首"
    is AddResult.Rescanned -> "已更新「$name」，共 $count 首"
    is AddResult.Encrypted -> "检测到加密目录「$name」，请输入列表锁定密码恢复"
    is AddResult.Failed -> "失败：$message"
}

/** 首页暖色视觉锚点：我的收藏卡片，带温润朱砂微光，与普通目录自然区分。 */
@Composable
private fun FavoritesHeroCard(count: Int, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 650f),
        label = "favCardScale",
    )
    val isDark = Neu.palette.isDark
    val heart = Neu.Heart
    val accent = Neu.Accent
    val cardShape = NeuShapes.card

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .neuRaised(cardShape, blur = 14.dp, offset = 5.dp)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        heart.copy(alpha = if (isDark) 0.17f else 0.11f),
                        accent.copy(alpha = if (isDark) 0.08f else 0.05f),
                        Neu.SurfaceElevated,
                    ),
                ),
                cardShape,
            )
            .neuRim(
                shape = cardShape,
                rimLight = heart.copy(alpha = if (isDark) 0.28f else 0.34f),
                rimDark = Neu.RimDark,
            )
            .clip(cardShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 18.dp, vertical = 18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 朱砂红心徽章
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .background(
                        Brush.linearGradient(
                            listOf(heart.copy(alpha = 0.92f), accent.copy(alpha = 0.88f)),
                        ),
                        CircleShape,
                    )
                    .neuRim(
                        shape = CircleShape,
                        rimLight = Color.White.copy(alpha = 0.42f),
                        rimDark = Color.Black.copy(alpha = 0.16f),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(23.dp),
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "我的收藏",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Neu.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (count > 0) "$count 首心动曲目" else "点亮红心，珍藏喜欢的旋律",
                    style = MaterialTheme.typography.bodySmall,
                    color = Neu.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = heart.copy(alpha = 0.72f),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun PlaylistCard(
    playlist: Playlist,
    onClick: () -> Unit,
    onRescan: () -> Unit,
    onSetLock: () -> Unit,
    onClearLock: () -> Unit,
    onEncrypt: () -> Unit,
    onUnlock: () -> Unit,
    onLock: () -> Unit,
    onDecrypt: () -> Unit,
    onRemove: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 680f),
        label = "playlistCardScale",
    )
    val lyricCount = remember(playlist.songs) { playlist.songs.count { it.lrcUri != null } }
    val locked = playlist.isLocked

    NeuBox(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        shape = NeuShapes.card,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(NeuShapes.card)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                )
                .padding(start = 16.dp, end = 10.dp, top = 15.dp, bottom = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 凹陷温润目录槽
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .background(Neu.SurfaceInset, RoundedCornerShape(16.dp))
                    .neuInset(RoundedCornerShape(16.dp), stroke = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (playlist.encrypted || playlist.listLocked) {
                        if (locked) Icons.Filled.Lock else Icons.Filled.LockOpen
                    } else {
                        Icons.Filled.Folder
                    },
                    contentDescription = if (playlist.encrypted || playlist.listLocked) "已锁定" else null,
                    tint = Neu.Accent,
                    modifier = Modifier.size(24.dp),
                )
            }

            Spacer(Modifier.width(15.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Neu.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = when {
                        locked -> if (playlist.encrypted) "已加密 · 点击输入密码解锁" else "已锁定 · 点击输入密码解锁"
                        playlist.encrypted -> {
                            val count = playlist.songs.size
                            if (lyricCount > 0) "$count 首 · $lyricCount 首配词 · 已解锁"
                            else "$count 首 · 已解锁"
                        }
                        playlist.songs.any { it.encrypted || it.lrcEncrypted } ->
                            "${playlist.songs.size} 首 · 部分已加密"
                        playlist.listLocked -> "${playlist.songs.size} 首 · 已解锁（锁定已开启）"
                        playlist.lock != null -> "${playlist.songs.size} 首 · 已设锁定密码"
                        lyricCount > 0 -> "${playlist.songs.size} 首 · $lyricCount 首配词"
                        else -> "${playlist.songs.size} 首"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Neu.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Box {
                NeuIconButton(
                    icon = Icons.Filled.MoreVert,
                    onClick = { menuOpen = true },
                    contentDescription = "更多操作",
                    size = 38.dp,
                    iconSize = 18.dp,
                    tint = Neu.TextSecondary,
                )
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = Neu.SurfaceElevated,
                    shape = NeuShapes.chip,
                ) {
                    if (playlist.encrypted) {
                        if (locked) {
                            DropdownMenuItem(
                                text = { Text("解锁…", color = Neu.TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Filled.LockOpen, contentDescription = null, tint = Neu.Accent)
                                },
                                onClick = { menuOpen = false; onUnlock() },
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text("锁定", color = Neu.TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Lock, contentDescription = null, tint = Neu.Accent)
                                },
                                onClick = { menuOpen = false; onLock() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("解除加密…", color = Neu.TextPrimary) },
                            leadingIcon = {
                                Icon(Icons.Filled.LockOpen, contentDescription = null, tint = Neu.TextSecondary)
                            },
                            onClick = { menuOpen = false; onDecrypt() },
                        )
                    } else {
                        if (!locked) {
                            DropdownMenuItem(
                                text = { Text("重新扫描", color = Neu.TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = Neu.Accent)
                                },
                                onClick = { menuOpen = false; onRescan() },
                            )
                        }
                        if (playlist.lock == null) {
                            DropdownMenuItem(
                                text = { Text("设置密码…", color = Neu.TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Lock, contentDescription = null, tint = Neu.Accent)
                                },
                                onClick = { menuOpen = false; onSetLock() },
                            )
                        } else {
                            if (locked) {
                                DropdownMenuItem(
                                    text = { Text("解锁…", color = Neu.TextPrimary) },
                                    leadingIcon = {
                                        Icon(Icons.Filled.LockOpen, contentDescription = null, tint = Neu.Accent)
                                    },
                                    onClick = { menuOpen = false; onUnlock() },
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text("锁定列表", color = Neu.TextPrimary) },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Lock, contentDescription = null, tint = Neu.Accent)
                                    },
                                    onClick = { menuOpen = false; onLock() },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("加密列表…", color = Neu.TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Lock, contentDescription = null, tint = Neu.Accent)
                                },
                                onClick = { menuOpen = false; onEncrypt() },
                            )
                            DropdownMenuItem(
                                text = { Text("清除锁定密码…", color = Neu.TextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Filled.LockOpen, contentDescription = null, tint = Neu.TextSecondary)
                                },
                                onClick = { menuOpen = false; onClearLock() },
                            )
                        }
                    }
                    DropdownMenuItem(
                        text = { Text("移除目录", color = Neu.TextPrimary) },
                        leadingIcon = {
                            Icon(Icons.Filled.Delete, contentDescription = null, tint = Neu.TextSecondary)
                        },
                        onClick = { menuOpen = false; onRemove() },
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLibrary(onAdd: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // 温润声学唱片视觉中心
        AcousticDisc(
            isPlaying = false,
            size = 136.dp,
            showBreathRing = false,
        )
        Spacer(Modifier.height(28.dp))
        Text(
            text = "放入你的第一份歌单",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = Neu.TextPrimary,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "选择一个本地音乐目录，按目录名自动建立播放列表。\n同级目录下的同名 .lrc 将自动配对歌词。",
            style = MaterialTheme.typography.bodyMedium,
            color = Neu.TextSecondary,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp,
        )
        Spacer(Modifier.height(30.dp))
        NeuAccentButton(onClick = onAdd) {
            Icon(
                Icons.Filled.CreateNewFolder,
                contentDescription = null,
                modifier = Modifier.size(19.dp),
                tint = Color.White,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "添加音乐目录",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun ScanBannerOverlay(state: ScanState?, modifier: Modifier = Modifier) {
    var lastState by remember { mutableStateOf(state) }
    if (state != null) lastState = state
    AnimatedVisibility(
        visible = state != null,
        enter = fadeIn(tween(220)) + slideInVertically { it / 2 },
        exit = fadeOut(tween(180)) + slideOutVertically { it / 2 },
        modifier = modifier,
    ) {
        lastState?.let { ScanBanner(state = it) }
    }
}

@Composable
private fun ScanBanner(state: ScanState, modifier: Modifier = Modifier) {
    val pulseTransition = rememberInfiniteTransition(label = "scanPulse")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "scanDot",
    )

    NeuBox(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(Neu.Accent.copy(alpha = dotAlpha), CircleShape),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "正在扫描「${state.playlistName}」",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Neu.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${state.found} 首",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Neu.Accent,
                )
            }
            if (state.currentDir.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = state.currentDir,
                    style = MaterialTheme.typography.bodySmall,
                    color = Neu.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(NeuShapes.pill)
                    .background(Neu.SurfaceInset)
                    .neuInset(NeuShapes.pill, stroke = 1.5.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp),
                    color = Neu.Accent,
                    trackColor = Color.Transparent,
                    strokeCap = StrokeCap.Round,
                )
            }
        }
    }
}
