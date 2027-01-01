package com.azhan.music.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.azhan.music.MusicApp
import com.azhan.music.lyrics.Lyrics
import com.azhan.music.ui.common.AcousticDisc
import com.azhan.music.ui.common.AmbientBreathGlow
import com.azhan.music.ui.common.AudioWaveBars
import com.azhan.music.ui.common.FavoriteButton
import com.azhan.music.ui.common.MicroBadge
import com.azhan.music.ui.common.audioFormat
import com.azhan.music.ui.common.findSong
import com.azhan.music.ui.common.formatTime
import com.azhan.music.ui.common.isLossless
import com.azhan.music.ui.common.playlistNameOf
import com.azhan.music.ui.common.rememberLyrics
import com.azhan.music.ui.common.subFolder
import com.azhan.music.ui.theme.Neu
import com.azhan.music.ui.theme.NeuAccentIconButton
import com.azhan.music.ui.theme.NeuBox
import com.azhan.music.ui.theme.NeuChip
import com.azhan.music.ui.theme.NeuIconButton
import com.azhan.music.ui.theme.NeuShapes
import com.azhan.music.ui.theme.NeuSlider
import com.azhan.music.ui.theme.neuInset
import com.azhan.music.ui.theme.neuRim
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 定时退出的预设时长（分钟）。 */
private val SLEEP_PRESETS = listOf(15, 30, 60, 90, 120)

/** 自定义时长的合法区间（分钟）。 */
private const val SLEEP_MIN_MINUTES = 1
private const val SLEEP_MAX_MINUTES = 600

@Composable
fun PlayerScreen(
    app: MusicApp,
    onBack: () -> Unit,
    onOpenLyrics: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val player = app.player
    val playlists by app.library.playlists.collectAsStateWithLifecycle()
    val favorites by app.library.favorites.collectAsStateWithLifecycle()
    val song = remember(playlists, player.currentSongId) { playlists.findSong(player.currentSongId) }
    val sourceLabel = remember(playlists, song) {
        val listName = playlists.playlistNameOf(song)
        val sub = song?.subFolder
        when {
            listName != null && sub != null -> "$listName · $sub"
            listName != null -> listName
            sub != null -> sub
            else -> null
        }
    }
    val lyrics = rememberLyrics(app, song)

    // 只有「当前行」变化时才重组，80ms 一次的位置刷新不会打穿整个界面
    val currentIndex by remember(lyrics, song?.id) {
        derivedStateOf { lyrics.indexAt(player.positionMs + app.lyricPrefs.offsetOf(song?.id)) }
    }

    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var timerPanelVisible by remember { mutableStateOf(false) }
    val duration = player.durationMs
    val fraction = when {
        duration <= 0L -> 0f
        dragging -> dragFraction
        else -> (player.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    }
    val shownPositionMs = if (dragging && duration > 0L) {
        (duration * dragFraction).toLong()
    } else {
        player.positionMs
    }

    LaunchedEffect(player.errorMessage) {
        if (player.errorMessage == null) return@LaunchedEffect
        delay(4000)
        player.clearError()
    }

    Scaffold(containerColor = Neu.Background) { padding ->
        if (song == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Neu.Background)
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    AcousticDisc(isPlaying = false, size = 120.dp)
                    Spacer(Modifier.height(18.dp))
                    Text("还没有在播放的歌曲", color = Neu.TextSecondary)
                }
            }
            return@Scaffold
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Neu.Background)
                .padding(padding),
        ) {
            // 氛围呼吸暖光
            AmbientBreathGlow(
                isPlaying = player.isPlaying,
                modifier = Modifier.fillMaxSize(),
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 顶栏：返回 + 声波/格式胶囊 + 红心 + 定时退出
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NeuIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        onClick = onBack,
                        contentDescription = "返回",
                        size = 44.dp,
                        iconSize = 20.dp,
                    )

                    Spacer(Modifier.width(10.dp))

                    // 中间状态徽章
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .background(Neu.SurfaceInset.copy(alpha = 0.85f), NeuShapes.pill)
                                .neuInset(NeuShapes.pill, stroke = 1.5.dp)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AudioWaveBars(
                                isPlaying = player.isPlaying,
                                color = if (player.isPlaying) Neu.Accent else Neu.TextSecondary,
                                barCount = 3,
                                modifier = Modifier.size(width = 14.dp, height = 12.dp),
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = song.audioFormat.ifEmpty { "轻响" },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.8.sp,
                                color = if (song.isLossless) Neu.Accent else Neu.TextSecondary,
                            )
                        }
                    }

                    Spacer(Modifier.width(10.dp))

                    FavoriteButton(
                        isFavorite = song.id in favorites,
                        size = 44.dp,
                        songTitle = song.title,
                    ) {
                        scope.launch { app.library.toggleFavorite(song.id) }
                    }
                    Spacer(Modifier.width(8.dp))
                    SleepTimerButton(
                        remainingMs = player.sleepRemainingMs,
                        onClick = { timerPanelVisible = true },
                    )
                }

                Spacer(Modifier.height(14.dp))

                // 歌名 + 来源目录（切歌时平滑过渡）
                AnimatedContent(
                    targetState = song.id to song.title,
                    transitionSpec = {
                        fadeIn(tween(260)) togetherWith fadeOut(tween(180))
                    },
                    label = "playerTitle",
                ) { (_, title) ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Neu.TextPrimary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 31.sp,
                        )
                        if (!sourceLabel.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = sourceLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = Neu.TextSecondary,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                // 中央主视觉舞台：有词走温润多行歌词舞台，无词展示旋转声学黑胶微盘
                PlayerCenterStage(
                    lyrics = lyrics,
                    currentIndex = currentIndex,
                    isPlaying = player.isPlaying,
                    onOpenLyrics = onOpenLyrics,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )

                Spacer(Modifier.height(20.dp))

                // 进度滑杆与时间
                NeuSlider(
                    value = fraction,
                    onValueChange = {
                        dragging = true
                        dragFraction = it
                    },
                    onValueChangeFinished = {
                        if (dragging) {
                            player.seekToFraction(dragFraction)
                            dragging = false
                        }
                    },
                    enabled = duration > 0L,
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val leftColor by animateColorAsState(
                        targetValue = if (dragging) Neu.Accent else Neu.TextSecondary,
                        animationSpec = tween(160),
                        label = "timeDragColor",
                    )
                    Text(
                        text = formatTime(shownPositionMs),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (dragging) FontWeight.SemiBold else FontWeight.Normal,
                        color = leftColor,
                    )
                    Text(
                        text = formatTime(duration),
                        style = MaterialTheme.typography.labelMedium,
                        color = Neu.TextSecondary,
                    )
                }

                Spacer(Modifier.height(16.dp))

                // 播放控制区：标志性暖琥珀主圆钮 + 激活态小指示点
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModeControlButton(
                        active = player.shuffleEnabled,
                        icon = Icons.Filled.Shuffle,
                        contentDescription = "随机播放",
                        onClick = { player.toggleShuffle() },
                    )
                    NeuIconButton(
                        icon = Icons.Filled.SkipPrevious,
                        onClick = { player.previous() },
                        contentDescription = "上一首",
                        size = 56.dp,
                        iconSize = 27.dp,
                    )
                    NeuAccentIconButton(
                        onClick = { player.toggle() },
                        size = 82.dp,
                    ) {
                        AnimatedContent(
                            targetState = player.isPlaying,
                            transitionSpec = {
                                (fadeIn(tween(180)) + scaleIn(initialScale = 0.72f)) togetherWith
                                    (fadeOut(tween(130)) + scaleOut(targetScale = 0.72f))
                            },
                            label = "heroPlayPause",
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (playing) "暂停" else "播放",
                                tint = Color.White,
                                modifier = Modifier.size(38.dp),
                            )
                        }
                    }
                    NeuIconButton(
                        icon = Icons.Filled.SkipNext,
                        onClick = { player.next() },
                        contentDescription = "下一首",
                        size = 56.dp,
                        iconSize = 27.dp,
                    )
                    ModeControlButton(
                        active = player.repeatMode != Player.REPEAT_MODE_OFF,
                        icon = when (player.repeatMode) {
                            Player.REPEAT_MODE_ONE -> Icons.Filled.RepeatOne
                            else -> Icons.Filled.Repeat
                        },
                        contentDescription = "循环模式",
                        onClick = { player.cycleRepeatMode() },
                    )
                }

                player.preparingMessage?.let { message ->
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = message,
                        color = Neu.Accent,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                    )
                }

                player.errorMessage?.let { message ->
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(Modifier.height(22.dp))
            }

            // 定时面板背景暗罩
            AnimatedVisibility(
                visible = timerPanelVisible,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(180)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = if (Neu.palette.isDark) 0.48f else 0.22f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { timerPanelVisible = false },
                )
            }

            // 定时退出面板（底部浮层）
            AnimatedVisibility(
                visible = timerPanelVisible,
                enter = fadeIn(tween(220)) + slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it / 2 },
                exit = fadeOut(tween(180)) + slideOutVertically(tween(200)) { it / 2 },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                SleepTimerPanel(
                    remainingMs = player.sleepRemainingMs,
                    activeMinutes = player.sleepTotalMinutes,
                    onStart = { player.startSleepTimer(it) },
                    onCancel = { player.cancelSleepTimer() },
                    onClose = { timerPanelVisible = false },
                )
            }
        }
    }
}

/**
 * 播放页中央主视觉舞台：
 * - 有歌词：内凹暖瓷歌词窗，平滑滚动切换「上一句 / 当前句+译文 / 下一句」；
 * - 无歌词：居中呈现旋转声学黑胶盘 + 呼吸光环，点按仍可进入全屏歌词页重新加载。
 */
@Composable
private fun PlayerCenterStage(
    lyrics: Lyrics,
    currentIndex: Int,
    isPlaying: Boolean,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (lyrics.isEmpty) {
        Column(
            modifier = modifier
                .clip(NeuShapes.card)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onOpenLyrics,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AcousticDisc(
                isPlaying = isPlaying,
                size = 224.dp,
                showBreathRing = true,
            )
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier
                    .background(Neu.SurfaceInset.copy(alpha = 0.78f), NeuShapes.pill)
                    .neuInset(NeuShapes.pill, stroke = 1.5.dp)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "暂无匹配歌词 · 轻触查看",
                    style = MaterialTheme.typography.labelSmall,
                    color = Neu.TextSecondary,
                )
            }
        }
        return
    }

    // 有歌词：温润凹陷歌词舞台
    val stageShape = RoundedCornerShape(26.dp)
    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    listOf(
                        Neu.SurfaceInset.copy(alpha = 0.92f),
                        Neu.Background.copy(alpha = 0.75f),
                        Neu.SurfaceInset.copy(alpha = 0.92f),
                    ),
                ),
                stageShape,
            )
            .neuInset(stageShape, stroke = 2.dp)
            .neuRim(stageShape, rimLight = Neu.RimLight.copy(alpha = 0.35f), rimDark = Neu.RimDark)
            .clip(stageShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onOpenLyrics,
            )
            .padding(horizontal = 22.dp, vertical = 18.dp),
    ) {
        AnimatedContent(
            targetState = lyrics to currentIndex,
            transitionSpec = {
                (fadeIn(tween(300)) + slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 6 }) togetherWith
                    (fadeOut(tween(220)) + slideOutVertically(tween(220)) { -it / 8 })
            },
            modifier = Modifier.align(Alignment.Center),
            label = "lyricStageLine",
        ) { (activeLyrics, idx) ->
            val prev = if (idx > 0) activeLyrics.lines.getOrNull(idx - 1) else null
            val current = if (idx >= 0) activeLyrics.lines.getOrNull(idx) else null
            val next = activeLyrics.lines.getOrNull(if (idx >= 0) idx + 1 else 0)
            val afterNext = activeLyrics.lines.getOrNull(if (idx >= 0) idx + 2 else 1)

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (prev != null) {
                    Text(
                        text = prev.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Neu.TextSecondary.copy(alpha = 0.45f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(14.dp))
                }

                if (current != null) {
                    Text(
                        text = current.text,
                        fontSize = 20.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Neu.Accent,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    current.translation?.let { trans ->
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = trans,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Neu.Accent.copy(alpha = 0.72f),
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text(
                        text = "·  前奏  ·",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = Neu.Accent.copy(alpha = 0.85f),
                        letterSpacing = 2.sp,
                    )
                }

                if (next != null) {
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = next.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Neu.TextSecondary.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (afterNext != null && prev == null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = afterNext.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = Neu.TextSecondary.copy(alpha = 0.45f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // 右下角极克制的全屏提示微标
        MicroBadge(
            text = "全屏歌词",
            highlighted = false,
            modifier = Modifier.align(Alignment.BottomEnd),
        )
    }
}

/** 带底部激活指示点的辅助控制按钮（随机 / 循环）。 */
@Composable
private fun ModeControlButton(
    active: Boolean,
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val dotAlpha by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(200),
        label = "modeDot",
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        NeuIconButton(
            icon = icon,
            onClick = onClick,
            contentDescription = contentDescription,
            size = 46.dp,
            iconSize = 20.dp,
            tint = if (active) Neu.Accent else Neu.TextSecondary,
        )
        Spacer(Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .size(4.dp)
                .background(Neu.Accent.copy(alpha = dotAlpha), CircleShape),
        )
    }
}

/** 顶栏右侧的定时入口：未启用时是图标，启用后变成暖琥珀倒计时胶囊。 */
@Composable
private fun SleepTimerButton(remainingMs: Long, onClick: () -> Unit) {
    if (remainingMs <= 0L) {
        NeuIconButton(
            icon = Icons.Filled.Timer,
            onClick = onClick,
            contentDescription = "定时退出",
            size = 44.dp,
            iconSize = 20.dp,
            tint = Neu.TextSecondary,
        )
        return
    }

    Row(
        modifier = Modifier
            .background(
                Neu.Accent.copy(alpha = if (Neu.palette.isDark) 0.20f else 0.14f),
                NeuShapes.pill,
            )
            .border(1.dp, Neu.Accent.copy(alpha = 0.35f), NeuShapes.pill)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Filled.Timer,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = Neu.Accent,
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = formatTime(remainingMs),
            color = Neu.Accent,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** 定时退出设置面板：预设时长 + 自定义分钟数；已启用时显示剩余并可取消。 */
@Composable
private fun SleepTimerPanel(
    remainingMs: Long,
    activeMinutes: Int,
    onStart: (Int) -> Unit,
    onCancel: () -> Unit,
    onClose: () -> Unit,
) {
    var custom by remember { mutableStateOf("") }
    val customMinutes = custom.toIntOrNull()
    val customValid = customMinutes != null && customMinutes in SLEEP_MIN_MINUTES..SLEEP_MAX_MINUTES

    NeuBox(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 14.dp),
        shape = RoundedCornerShape(26.dp),
        blur = 16.dp,
        offset = 6.dp,
    ) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "定时退出",
                    color = Neu.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                NeuIconButton(
                    icon = Icons.Filled.Close,
                    onClick = onClose,
                    contentDescription = "收起",
                    size = 34.dp,
                    iconSize = 16.dp,
                    tint = Neu.TextSecondary,
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = "到点后自动停止播放并按设置执行动作",
                color = Neu.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
            )

            if (remainingMs > 0L) {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Neu.SurfaceInset, NeuShapes.chip)
                        .neuInset(NeuShapes.chip, stroke = 1.8.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "剩余倒计时",
                        color = Neu.TextSecondary,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = formatTime(remainingMs),
                        color = Neu.Accent,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(12.dp))
                    NeuChip(text = "取消", onClick = onCancel)
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("快速选择（分钟）", color = Neu.TextSecondary, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SLEEP_PRESETS.forEach { minutes ->
                    NeuChip(
                        text = "$minutes",
                        onClick = { onStart(minutes) },
                        modifier = Modifier.weight(1f),
                        accent = activeMinutes == minutes,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("自定义", color = Neu.TextSecondary, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    value = custom,
                    onValueChange = { input -> custom = input.filter { it.isDigit() }.take(4) },
                    singleLine = true,
                    cursorBrush = SolidColor(Neu.Accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = Neu.TextPrimary,
                        textAlign = TextAlign.Center,
                    ),
                    modifier = Modifier
                        .width(88.dp)
                        .background(Neu.SurfaceInset, NeuShapes.pill)
                        .neuInset(NeuShapes.pill, stroke = 2.dp)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.Center) {
                            if (custom.isEmpty()) {
                                Text(
                                    text = "1–600",
                                    color = Neu.TextSecondary.copy(alpha = 0.55f),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                Spacer(Modifier.weight(1f))
                NeuChip(
                    text = "开始定时",
                    onClick = { customMinutes?.let(onStart) },
                    enabled = customValid,
                    accent = true,
                )
            }
        }
    }
}
