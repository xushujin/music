package com.azhan.music.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.azhan.music.ui.theme.Neu
import kotlin.math.PI
import kotlin.math.sin

/**
 * 律动声波条：播放时 4 根音柱以错落相位自然起伏，暂停时平缓收拢。
 * 纯 Canvas 绘制，无额外布局开销。
 */
@Composable
fun AudioWaveBars(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    color: Color = Neu.Accent,
    barCount: Int = 4,
) {
    val activity by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(durationMillis = 360),
        label = "waveActivity",
    )
    val phase = if (isPlaying || activity > 0.01f) {
        val transition = rememberInfiniteTransition(label = "waveLoop")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1250, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "wavePhase",
        ).value
    } else {
        0f
    }

    Canvas(modifier = modifier) {
        val count = barCount.coerceAtLeast(1)
        val totalW = size.width
        val totalH = size.height
        val gap = totalW * 0.14f
        val barW = ((totalW - gap * (count - 1)) / count).coerceAtLeast(1.5f)
        val radius = CornerRadius(barW / 2f, barW / 2f)

        for (i in 0 until count) {
            val freq = 1f + (i % 2) * 0.35f
            val wave = (sin((phase * freq + i * 1.25f).toDouble()).toFloat() + 1f) * 0.5f
            val idleH = 0.24f + (i % 2) * 0.12f
            val activeH = 0.25f + wave * 0.75f
            val ratio = idleH + (activeH - idleH) * activity
            val barH = (totalH * ratio).coerceAtLeast(barW)
            val left = i * (barW + gap)
            val top = totalH - barH
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(barW, barH),
                cornerRadius = radius,
            )
        }
    }
}

/**
 * 标志性「声学黑胶微盘」：
 * 即使不读取专辑封面，也能为播放页与迷你播放条带来黑胶唱机般的温度与仪式感。
 * - 播放时优雅匀速旋转（18 秒/圈），暂停时平滑停留在当前角度不跳回；
 * - 细密同心声纹 + 暖琥珀轴心标 + 固定左上光源的柔光反光。
 */
@Composable
fun AcousticDisc(
    isPlaying: Boolean,
    size: Dp,
    modifier: Modifier = Modifier,
    showBreathRing: Boolean = false,
) {
    val isDark = Neu.palette.isDark
    val accent = Neu.Accent
    val accentSoft = Neu.AccentSoft
    val bg = Neu.Background
    val shadow = Neu.Shadow
    val highlight = Neu.Highlight

    // 暂停时停在当前角度，恢复播放从原角度续转
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (true) {
                val start = rotation.value % 360f
                rotation.snapTo(start)
                rotation.animateTo(
                    targetValue = start + 360f,
                    animationSpec = tween(durationMillis = 18_000, easing = LinearEasing),
                )
            }
        }
    }

    val playFactor by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(durationMillis = 500),
        label = "discPlayFactor",
    )
    val breath = if (showBreathRing && (isPlaying || playFactor > 0.01f)) {
        val breathTransition = rememberInfiniteTransition(label = "discBreath")
        breathTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "discBreathVal",
        ).value
    } else {
        0f
    }

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val maxR = this.size.minDimension / 2f
            val discR = if (showBreathRing) maxR * 0.84f else maxR * 0.94f

            // 外圈呼吸暖光环（播放页大盘启用）
            if (showBreathRing) {
                val ringScale = 1.0f + (0.08f + 0.08f * breath) * playFactor
                val auraAlpha = (0.06f + 0.10f * breath) * playFactor
                if (auraAlpha > 0.005f) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colorStops = arrayOf(
                                0.55f to accent.copy(alpha = auraAlpha),
                                0.85f to accentSoft.copy(alpha = auraAlpha * 0.45f),
                                1f to Color.Transparent,
                            ),
                            center = center,
                            radius = discR * ringScale * 1.15f,
                        ),
                        radius = discR * ringScale * 1.15f,
                        center = center,
                    )
                }
            }

            // 唱片底盘柔和投影
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.68f to shadow.copy(alpha = if (isDark) 0.55f else 0.35f),
                        1f to Color.Transparent,
                    ),
                    center = Offset(center.x + discR * 0.06f, center.y + discR * 0.08f),
                    radius = discR * 1.12f,
                ),
                radius = discR * 1.12f,
                center = Offset(center.x + discR * 0.06f, center.y + discR * 0.08f),
            )

            // 唱片本体（暖炭黑胶质感）
            val vinylOuter = if (isDark) Color(0xFF282421) else Color(0xFF332E2A)
            val vinylMid = if (isDark) Color(0xFF191614) else Color(0xFF23201D)
            val vinylEdge = if (isDark) Color(0xFF0E0C0B) else Color(0xFF181513)

            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to vinylOuter,
                        0.65f to vinylMid,
                        1.0f to vinylEdge,
                    ),
                    center = center,
                    radius = discR,
                ),
                radius = discR,
                center = center,
            )

            // 随播放旋转的声纹细线 + 细微反光刻度
            rotate(degrees = rotation.value, pivot = center) {
                val grooveColor = Color(0xFFEBDCD0).copy(alpha = if (isDark) 0.09f else 0.11f)
                val grooveCount = if (discR > 70f) 7 else 3
                val strokeW = if (discR > 70f) 1.2f else 0.9f
                for (i in 1..grooveCount) {
                    val t = 0.44f + (i.toFloat() / (grooveCount + 1)) * 0.48f
                    drawCircle(
                        color = grooveColor,
                        radius = discR * t,
                        center = center,
                        style = Stroke(width = strokeW),
                    )
                }
                // 一条极淡的唱针纹理高光弧，旋转时能直观感知转动
                drawArc(
                    color = Color.White.copy(alpha = 0.14f),
                    startAngle = -35f,
                    sweepAngle = 52f,
                    useCenter = false,
                    topLeft = Offset(center.x - discR * 0.78f, center.y - discR * 0.78f),
                    size = Size(discR * 1.56f, discR * 1.56f),
                    style = Stroke(width = if (discR > 70f) 2.2f else 1.4f),
                )
                drawArc(
                    color = Color.White.copy(alpha = 0.10f),
                    startAngle = 145f,
                    sweepAngle = 48f,
                    useCenter = false,
                    topLeft = Offset(center.x - discR * 0.62f, center.y - discR * 0.62f),
                    size = Size(discR * 1.24f, discR * 1.24f),
                    style = Stroke(width = if (discR > 70f) 1.8f else 1.1f),
                )

                // 暖琥珀中心唱片标（带一点位置标记点，随盘转动更有实体感）
                val labelR = discR * 0.36f
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(accentSoft, accent),
                        start = Offset(center.x - labelR, center.y - labelR),
                        end = Offset(center.x + labelR, center.y + labelR),
                    ),
                    radius = labelR,
                    center = center,
                )
                // 标签上的一颗极小刻点
                drawCircle(
                    color = Color.White.copy(alpha = 0.65f),
                    radius = (labelR * 0.11f).coerceAtLeast(1.4f),
                    center = Offset(center.x, center.y - labelR * 0.56f),
                )
            }

            // 固定的左上柔光反光（模拟真实光源，不随唱片旋转）
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0f to highlight.copy(alpha = if (isDark) 0.14f else 0.18f),
                        0.7f to Color.Transparent,
                    ),
                    center = Offset(center.x - discR * 0.34f, center.y - discR * 0.34f),
                    radius = discR * 0.85f,
                ),
                radius = discR,
                center = center,
            )

            // 唱片外圈精致高光边
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (isDark) 0.18f else 0.30f),
                        Color.Transparent,
                        Color.Black.copy(alpha = 0.35f),
                    ),
                    start = Offset(center.x - discR, center.y - discR),
                    end = Offset(center.x + discR, center.y + discR),
                ),
                radius = discR - 1f,
                center = center,
                style = Stroke(width = if (discR > 70f) 1.6f else 1.0f),
            )

            // 中心轴孔
            val spindleR = (discR * 0.11f).coerceAtLeast(2.2f)
            drawCircle(color = bg, radius = spindleR, center = center)
            drawCircle(
                color = Color.Black.copy(alpha = 0.25f),
                radius = spindleR,
                center = center,
                style = Stroke(width = 1f),
            )
        }
    }
}

/**
 * 氛围呼吸背景暖光：贴在播放页与全屏歌词页后方，极克制地营造电子管/黑胶般的声学温度。
 */
@Composable
fun AmbientBreathGlow(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    color: Color = Neu.Accent,
) {
    val isDark = Neu.palette.isDark
    val active by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(durationMillis = 700),
        label = "ambientActive",
    )
    val breath = if (isPlaying || active > 0.01f) {
        val transition = rememberInfiniteTransition(label = "ambientBreath")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "ambientVal",
        ).value
    } else {
        0f
    }

    Canvas(modifier = modifier) {
        val base = if (isDark) 0.06f else 0.045f
        val peak = if (isDark) 0.15f else 0.11f
        val alpha = base + (peak - base) * (0.35f + 0.65f * breath) * active
        val center = Offset(size.width * 0.5f, size.height * 0.34f)
        val radius = size.minDimension * (0.78f + 0.10f * breath * active)
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0f to color.copy(alpha = alpha),
                    0.52f to color.copy(alpha = alpha * 0.36f),
                    1f to Color.Transparent,
                ),
                center = center,
                radius = radius,
            ),
            radius = radius,
            center = center,
        )
    }
}

/**
 * 精致微型徽章（用于 FLAC / MP3 格式标、LRC 歌词标）。
 */
@Composable
fun MicroBadge(
    text: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    val shape = RoundedCornerShape(6.dp)
    val accent = Neu.Accent
    val bgColor = if (highlighted) {
        accent.copy(alpha = if (Neu.palette.isDark) 0.18f else 0.12f)
    } else {
        Neu.SurfaceInset.copy(alpha = 0.85f)
    }
    val borderColor = if (highlighted) {
        accent.copy(alpha = 0.32f)
    } else {
        Neu.TextSecondary.copy(alpha = 0.16f)
    }
    val textColor = if (highlighted) accent else Neu.TextSecondary

    Box(
        modifier = modifier
            .background(bgColor, shape)
            .border(width = 0.75.dp, color = borderColor, shape = shape)
            .padding(horizontal = 6.dp, vertical = 1.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp,
            maxLines = 1,
        )
    }
}
