package com.azhan.music.ui.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.azhan.music.MusicApp
import com.azhan.music.player.PlaybackController
import com.azhan.music.ui.theme.Neu
import com.azhan.music.ui.theme.NeuAccentIconButton
import com.azhan.music.ui.theme.NeuBox
import com.azhan.music.ui.theme.NeuIconButton
import com.azhan.music.ui.theme.NeuShapes

/**
 * 悬浮迷你播放条：
 * - 左侧旋转黑胶微盘；
 * - 副标题优先展示实时歌词句，无歌词时展示音频格式与播放状态；
 * - 卡片底边嵌入一条细腻的暖琥珀实时进度丝带。
 */
@Composable
fun MiniPlayerBar(app: MusicApp, onClick: () -> Unit) {
    val player = app.player
    val songId = player.currentSongId ?: return
    val playlists by app.library.playlists.collectAsStateWithLifecycle()
    val song = remember(playlists, songId) { playlists.findSong(songId) }
    val lyrics = rememberLyrics(app, song)

    val currentLyric by remember(lyrics, songId) {
        derivedStateOf {
            if (lyrics.isEmpty) null
            else lyrics.lines.getOrNull(lyrics.indexAt(player.positionMs + app.lyricPrefs.offsetOf(songId)))?.text
        }
    }

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val cardScale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 700f),
        label = "miniBarScale",
    )

    val statusText = remember(song?.fileName, player.isPlaying) {
        val fmt = song?.audioFormat.orEmpty()
        val state = if (player.isPlaying) "正在播放" else "已暂停"
        if (fmt.isNotEmpty()) "$fmt · $state" else state
    }

    NeuBox(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 12.dp)
            .graphicsLayer {
                scaleX = cardScale
                scaleY = cardScale
            },
        shape = NeuShapes.card,
        blur = 14.dp,
        offset = 5.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(NeuShapes.card)
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 旋转迷你声学黑胶盘
                AcousticDisc(
                    isPlaying = player.isPlaying,
                    size = 44.dp,
                )

                Spacer(Modifier.width(12.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        text = song?.title ?: "未知曲目",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Neu.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    AnimatedContent(
                        targetState = currentLyric ?: statusText,
                        transitionSpec = {
                            fadeIn(tween(240)) togetherWith fadeOut(tween(180))
                        },
                        label = "miniSubtitle",
                    ) { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (currentLyric != null) Neu.Accent else Neu.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                // 暖琥珀主播放/暂停小圆钮
                NeuAccentIconButton(
                    onClick = { player.toggle() },
                    size = 40.dp,
                ) {
                    AnimatedContent(
                        targetState = player.isPlaying,
                        transitionSpec = {
                            (fadeIn(tween(160)) + scaleIn(initialScale = 0.72f)) togetherWith
                                (fadeOut(tween(120)) + scaleOut(targetScale = 0.72f))
                        },
                        label = "miniPlayIcon",
                    ) { playing ->
                        Icon(
                            imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (playing) "暂停" else "播放",
                            tint = Color.White,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                NeuIconButton(
                    icon = Icons.Filled.SkipNext,
                    onClick = { player.next() },
                    contentDescription = "下一首",
                    size = 38.dp,
                    iconSize = 19.dp,
                )
            }

            // 底边细腻进度丝带（独立组合作用域，避免 80ms 进度刷新带动整个迷你条重组）
            MiniProgressRibbon(player = player)
        }
    }
}

@Composable
private fun MiniProgressRibbon(player: PlaybackController) {
    val duration = player.durationMs
    val progress = if (duration > 0L) (player.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.5.dp)
            .background(Neu.SurfaceInset.copy(alpha = 0.7f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress)
                .height(2.5.dp)
                .background(
                    Brush.horizontalGradient(listOf(Neu.AccentSoft, Neu.Accent)),
                    RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp),
                ),
        )
    }
}
