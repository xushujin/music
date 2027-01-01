package com.azhan.music.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.azhan.music.data.Song
import com.azhan.music.ui.theme.Neu
import com.azhan.music.ui.theme.NeuShapes
import com.azhan.music.ui.theme.neuInset
import com.azhan.music.ui.theme.neuRaised
import com.azhan.music.ui.theme.neuRim
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * 歌曲行。播放列表页、收藏页、搜索页共用。
 *
 * - 当前播放行采用温润内凹底衬 + 左侧琥珀指示条 + 律动声波柱；
 * - 彻底去除「未知艺术家」，改用音频格式微徽章（FLAC/MP3 等）+ 可选目录名 + LRC 歌词标。
 */
@Composable
fun SongRow(
    song: Song,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 700f),
        label = "songRowScale",
    )

    val shape = NeuShapes.chip
    val accent = Neu.Accent
    val activeBg = if (Neu.palette.isDark) {
        Neu.SurfaceElevated
    } else {
        Neu.SurfaceInset
    }
    val decorated = if (isCurrent) {
        Modifier
            .background(activeBg, shape)
            .neuInset(shape, stroke = 2.dp)
            .neuRim(shape, rimLight = accent.copy(alpha = 0.28f), rimDark = accent.copy(alpha = 0.10f))
    } else if (pressed) {
        Modifier.background(Neu.SurfaceInset.copy(alpha = 0.55f), shape)
    } else {
        Modifier
    }

    val format = remember(song.fileName) { song.audioFormat }
    val lossless = remember(song.fileName) { song.isLossless }
    val secondaryText = subtitle ?: remember(song.relPath) { song.subFolder }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(decorated)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(start = 10.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 当前播放的左侧琥珀指示细条
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(24.dp)
                    .background(accent, RoundedCornerShape(50)),
            )
            Spacer(Modifier.width(7.dp))
        } else {
            Spacer(Modifier.width(4.dp))
        }

        // 序号 / 律动声波
        Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
            if (isCurrent) {
                AudioWaveBars(
                    isPlaying = isPlaying,
                    color = accent,
                    barCount = 3,
                    modifier = Modifier.size(width = 16.dp, height = 15.dp),
                )
            } else {
                Text(
                    text = String.format(Locale.US, "%02d", index + 1),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = Neu.TextSecondary.copy(alpha = 0.72f),
                )
            }
        }

        Spacer(Modifier.width(10.dp))

        Column(Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isCurrent) accent else Neu.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (format.isNotEmpty()) {
                    MicroBadge(text = format, highlighted = lossless)
                }
                if (song.lrcUri != null) {
                    if (format.isNotEmpty()) Spacer(Modifier.width(5.dp))
                    MicroBadge(text = "LRC", highlighted = true)
                }
                if (song.encrypted || song.lrcEncrypted) {
                    Spacer(Modifier.width(5.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .background(
                                Neu.Accent.copy(alpha = if (Neu.palette.isDark) 0.18f else 0.12f),
                                RoundedCornerShape(6.dp),
                            )
                            .border(
                                width = 0.75.dp,
                                color = Neu.Accent.copy(alpha = 0.32f),
                                shape = RoundedCornerShape(6.dp),
                            )
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "已加密",
                            tint = Neu.Accent,
                            modifier = Modifier.size(10.dp),
                        )
                        Spacer(Modifier.width(2.dp))
                        Text(
                            text = "已加密",
                            color = Neu.Accent,
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
                if (!secondaryText.isNullOrBlank()) {
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = secondaryText,
                        style = MaterialTheme.typography.labelSmall,
                        color = Neu.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
        }

        if (song.durationMs > 0) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatTime(song.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = Neu.TextSecondary,
            )
        }

        trailing?.let {
            Spacer(Modifier.width(4.dp))
            it()
        }
    }
}

/**
 * 带心跳弹性动效的收藏红心按钮：
 * 已收藏使用温润朱砂红 [Neu.Heart]，点击收藏时触发轻微心跳放大回弹。
 */
@Composable
fun FavoriteButton(
    isFavorite: Boolean,
    size: Dp = 38.dp,
    songTitle: String? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var pulse by remember { mutableStateOf(false) }
    var lastFavorite by remember { mutableStateOf(isFavorite) }
    var confirmUnfavorite by remember { mutableStateOf(false) }

    LaunchedEffect(isFavorite) {
        if (!lastFavorite && isFavorite) {
            pulse = true
            delay(140)
            pulse = false
        }
        lastFavorite = isFavorite
    }

    val iconScale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.84f
            pulse -> 1.24f
            else -> 1f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "heartBounce",
    )
    val tint by animateColorAsState(
        targetValue = if (isFavorite) Neu.Heart else Neu.TextSecondary,
        animationSpec = tween(durationMillis = 200),
        label = "heartColor",
    )

    val shape = NeuShapes.pill
    val decorated = if (pressed) {
        Modifier
            .background(Neu.SurfaceInset, shape)
            .neuInset(shape, stroke = 2.dp)
    } else {
        Modifier
            .neuRaised(shape, blur = 8.dp, offset = 3.dp)
            .background(Brush.linearGradient(listOf(Neu.SurfaceElevated, Neu.Background)), shape)
            .neuRim(shape)
    }

    Box(
        modifier = Modifier
            .size(size)
            .then(decorated)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = {
                    // 收藏直接生效，取消收藏需要二次确认，避免误触
                    if (isFavorite) confirmUnfavorite = true else onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            contentDescription = if (isFavorite) "取消收藏" else "收藏",
            tint = tint,
            modifier = Modifier
                .size(18.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                },
        )
    }

    if (confirmUnfavorite) {
        AlertDialog(
            onDismissRequest = { confirmUnfavorite = false },
            shape = NeuShapes.card,
            containerColor = Neu.SurfaceElevated,
            titleContentColor = Neu.TextPrimary,
            textContentColor = Neu.TextSecondary,
            title = { Text("取消收藏？", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    text = if (songTitle.isNullOrBlank()) {
                        "确定把这首歌从收藏中移除吗？音频文件本身不会被删除。"
                    } else {
                        "确定把「$songTitle」从收藏中移除吗？音频文件本身不会被删除。"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmUnfavorite = false
                        onClick()
                    },
                ) {
                    Text("取消收藏", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnfavorite = false }) {
                    Text("保留", color = Neu.TextSecondary)
                }
            },
        )
    }
}
