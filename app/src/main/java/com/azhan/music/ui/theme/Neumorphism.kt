package com.azhan.music.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 暖瓷声学拟态（Warm Tactile Hi-Fi）设计系统。
 *
 * 质感升级要点：
 * 1) 暖瓷宣纸浅色 + 暖曜黑胶深色，搭配陶土琥珀强调色，告别冷冰冰的蓝灰；
 * 2) 阴影光晕使用二次衰减叠加（GPU 安全、无模糊滤镜依赖），边缘柔和无台阶脏边；
 * 3) 凸起面增加极细微的左上→右下陶瓷微斜面渐变与 1px 受光高光边，立体感更真实；
 * 4) 所有可交互控件配备弹簧按压缩放回弹 + 滑动式分段指示器。
 */
@Immutable
data class NeuPalette(
    val background: Color,
    val surfaceElevated: Color,
    val surfaceInset: Color,
    val highlight: Color,
    val shadow: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentSoft: Color,
    val heart: Color,
    val rimLight: Color,
    val rimDark: Color,
    /** 凸起：外圈暗影基准 alpha（按二次衰减分布到各层） */
    val raisedShadowAlpha: Float,
    /** 凸起：左上高光基准 alpha */
    val raisedHighlightAlpha: Float,
    /** 凹陷：内描边暗端 alpha */
    val insetShadowAlpha: Float,
    /** 凹陷：内描边亮端 alpha */
    val insetHighlightAlpha: Float,
    val isDark: Boolean,
)

/** 暖瓷宣纸（浅色）：温润米瓷底 + 陶土琥珀强调 + 柔和暖影 */
val LightNeuPalette = NeuPalette(
    background = Color(0xFFF3EFEA),
    surfaceElevated = Color(0xFFFAF7F3),
    surfaceInset = Color(0xFFE9E2D9),
    highlight = Color(0xFFFFFFFF),
    shadow = Color(0xFFCBBFB0),
    textPrimary = Color(0xFF282420),
    textSecondary = Color(0xFF7D746B),
    accent = Color(0xFFD96B43),
    accentSoft = Color(0xFFEE9E7B),
    heart = Color(0xFFDD5353),
    rimLight = Color(0xB8FFFFFF),
    rimDark = Color(0x28B8AA99),
    raisedShadowAlpha = 0.085f,
    raisedHighlightAlpha = 0.13f,
    insetShadowAlpha = 0.42f,
    insetHighlightAlpha = 0.92f,
    isDark = false,
)

/** 暖曜黑胶（深色）：深胡桃曜石底 + 暖电子管琥珀光 + 微弱暖铜高光 */
val DarkNeuPalette = NeuPalette(
    background = Color(0xFF1A1816),
    surfaceElevated = Color(0xFF25221F),
    surfaceInset = Color(0xFF12100F),
    highlight = Color(0xFF3A342E),
    shadow = Color(0xFF070605),
    textPrimary = Color(0xFFF3EDE6),
    textSecondary = Color(0xFF9C9389),
    accent = Color(0xFFEE8A5B),
    accentSoft = Color(0xFFF6B594),
    heart = Color(0xFFF26B6B),
    rimLight = Color(0x22FFF2E5),
    rimDark = Color(0x55000000),
    raisedShadowAlpha = 0.13f,
    raisedHighlightAlpha = 0.075f,
    insetShadowAlpha = 0.85f,
    insetHighlightAlpha = 0.32f,
    isDark = true,
)

/** 当前皮肤。MusicTheme 负责 provides，UI 不用关心深浅。 */
val LocalNeu = staticCompositionLocalOf { LightNeuPalette }

/**
 * 全局配色入口。
 * 属性都写成 `@Composable getter`，切换皮肤时自动跟随 [LocalNeu] 重组。
 */
object Neu {

    val palette: NeuPalette
        @Composable @ReadOnlyComposable get() = LocalNeu.current

    val Background: Color
        @Composable @ReadOnlyComposable get() = LocalNeu.current.background

    val SurfaceElevated: Color
        @Composable @ReadOnlyComposable get() = LocalNeu.current.surfaceElevated

    val SurfaceInset: Color
        @Composable @ReadOnlyComposable get() = LocalNeu.current.surfaceInset

    val Highlight: Color
        @Composable @ReadOnlyComposable get() = LocalNeu.current.highlight

    val Shadow: Color
        @Composable @ReadOnlyComposable get() = LocalNeu.current.shadow

    val TextPrimary: Color
        @Composable @ReadOnlyComposable get() = LocalNeu.current.textPrimary

    val TextSecondary: Color
        @Composable @ReadOnlyComposable get() = LocalNeu.current.textSecondary

    val Accent: Color
        @Composable @ReadOnlyComposable get() = LocalNeu.current.accent

    val AccentSoft: Color
        @Composable @ReadOnlyComposable get() = LocalNeu.current.accentSoft

    val Heart: Color
        @Composable @ReadOnlyComposable get() = LocalNeu.current.heart

    val RimLight: Color
        @Composable @ReadOnlyComposable get() = LocalNeu.current.rimLight

    val RimDark: Color
        @Composable @ReadOnlyComposable get() = LocalNeu.current.rimDark

    /** Snackbar 的「反色面」：两套皮肤都保持温润深底浅字。 */
    val SnackbarBackground: Color
        @Composable @ReadOnlyComposable get() =
            if (LocalNeu.current.isDark) Color(0xFF2E2A26) else Color(0xFF2B2622)

    val SnackbarContent: Color
        @Composable @ReadOnlyComposable get() = Color(0xFFF5EFE8)
}

object NeuShapes {
    val card = RoundedCornerShape(22.dp)
    val chip = RoundedCornerShape(16.dp)
    val pill = RoundedCornerShape(50)
    val art = RoundedCornerShape(32.dp)
}

/**
 * 凸起效果：在元素背后画两圈柔和漫反射光晕（右下暖影 + 左上柔光）。
 * 必须在它之后再绘制表面背景。
 */
@Composable
fun Modifier.neuRaised(
    shape: RoundedCornerShape = NeuShapes.card,
    blur: Dp = 14.dp,
    offset: Dp = 5.dp,
    highlight: Color = LocalNeu.current.highlight,
    shadow: Color = LocalNeu.current.shadow,
    layerAlpha: Float = LocalNeu.current.raisedShadowAlpha,
    highlightAlpha: Float = LocalNeu.current.raisedHighlightAlpha,
): Modifier = drawBehind {
    val radius = shape.topStart.toPx(size, this)
    val blurPx = blur.toPx()
    val offsetPx = offset.toPx()
    drawHalo(radius, shadow, blurPx, offsetPx, offsetPx, layerAlpha)
    drawHalo(radius, highlight, blurPx, -offsetPx * 0.85f, -offsetPx * 0.85f, highlightAlpha)
}

/** 极细腻的 1px 方向性高光轮廓边（左上受光、右下收敛），让陶瓷/金属边缘更有精致度。 */
@Composable
fun Modifier.neuRim(
    shape: RoundedCornerShape = NeuShapes.card,
    rimLight: Color = LocalNeu.current.rimLight,
    rimDark: Color = LocalNeu.current.rimDark,
    stroke: Dp = 1.dp,
): Modifier = drawWithContent {
    drawContent()
    val radius = shape.topStart.toPx(size, this)
    val width = stroke.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0f to rimLight,
                0.48f to Color.Transparent,
                1f to rimDark,
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        ),
        topLeft = Offset(width / 2f, width / 2f),
        size = Size((size.width - width).coerceAtLeast(0f), (size.height - width).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = width),
    )
}

/**
 * 凹陷效果：在元素内部沿边缘画一圈方向性渐变内影。
 * 必须在 .background(...) 之后调用。
 */
@Composable
fun Modifier.neuInset(
    shape: RoundedCornerShape = NeuShapes.card,
    stroke: Dp = 2.5.dp,
    highlight: Color = LocalNeu.current.highlight,
    shadow: Color = LocalNeu.current.shadow,
    shadowAlpha: Float = LocalNeu.current.insetShadowAlpha,
    highlightAlpha: Float = LocalNeu.current.insetHighlightAlpha,
): Modifier = drawWithContent {
    drawContent()
    val radius = shape.topStart.toPx(size, this)
    val width = stroke.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0f to shadow.copy(alpha = shadowAlpha),
                0.46f to Color.Transparent,
                1f to highlight.copy(alpha = highlightAlpha),
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        ),
        topLeft = Offset(width / 2f, width / 2f),
        size = Size((size.width - width).coerceAtLeast(0f), (size.height - width).coerceAtLeast(0f)),
        cornerRadius = CornerRadius(radius, radius),
        style = Stroke(width = width),
    )
}

/**
 * 二次衰减多层圆角光晕：外层极淡、内层渐实，消除等 alpha 叠加产生的硬台阶边。
 */
private fun DrawScope.drawHalo(
    cornerRadius: Float,
    color: Color,
    blur: Float,
    dx: Float,
    dy: Float,
    baseAlpha: Float,
    steps: Int = 10,
) {
    if (blur <= 0f || baseAlpha <= 0f) return
    for (step in steps downTo 1) {
        val t = step.toFloat() / steps
        val falloff = (1f - t * 0.85f)
        val alpha = (baseAlpha * falloff * falloff).coerceIn(0f, 1f)
        val grow = blur * t
        drawRoundRect(
            color = color.copy(alpha = alpha),
            topLeft = Offset(-grow + dx * t, -grow + dy * t),
            size = Size(size.width + grow * 2f, size.height + grow * 2f),
            cornerRadius = CornerRadius(cornerRadius + grow, cornerRadius + grow),
        )
    }
}

// ---------------------------------------------------------------------------
// 组件
// ---------------------------------------------------------------------------

/** 通用拟态容器。raised=true 凸起（带微斜面渐变与细高光边），false 凹陷。 */
@Composable
fun NeuBox(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = NeuShapes.card,
    raised: Boolean = true,
    color: Color = Neu.Background,
    blur: Dp = 14.dp,
    offset: Dp = 5.dp,
    highlight: Color = Neu.Highlight,
    shadow: Color = Neu.Shadow,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val elevated = Neu.SurfaceElevated
    val insetBg = Neu.SurfaceInset
    val decorated = if (raised) {
        val surfaceBrush = if (color == Neu.Background) {
            Brush.linearGradient(listOf(elevated, color))
        } else {
            Brush.linearGradient(listOf(color, color))
        }
        Modifier
            .neuRaised(shape, blur, offset, highlight, shadow)
            .background(surfaceBrush, shape)
            .neuRim(shape)
    } else {
        Modifier
            .background(if (color == Neu.Background) insetBg else color, shape)
            .neuInset(shape, highlight = highlight, shadow = shadow)
    }
    Box(modifier.then(decorated), content = content)
}

/** 圆形拟态图标按钮：带弹簧按压缩放与凹陷切换，触感温润。 */
@Composable
fun NeuIconButton(
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    size: Dp = 46.dp,
    iconSize: Dp = 20.dp,
    tint: Color = Neu.TextPrimary,
    enabled: Boolean = true,
    color: Color = Neu.Background,
    highlight: Color = Neu.Highlight,
    shadow: Color = Neu.Shadow,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 620f),
        label = "neuIconScale",
    )
    val shape = NeuShapes.pill
    val elevated = Neu.SurfaceElevated
    val insetBg = Neu.SurfaceInset
    val decorated = if (pressed && enabled) {
        Modifier
            .background(if (color == Neu.Background) insetBg else color, shape)
            .neuInset(shape, stroke = 2.dp, highlight = highlight, shadow = shadow)
    } else {
        val brush = if (color == Neu.Background) {
            Brush.linearGradient(listOf(elevated, color))
        } else {
            Brush.linearGradient(listOf(color, color))
        }
        Modifier
            .neuRaised(shape, blur = 10.dp, offset = 3.5.dp, highlight = highlight, shadow = shadow)
            .background(brush, shape)
            .neuRim(shape)
    }
    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(decorated)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.35f),
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * 暖琥珀主视觉圆形按钮（用于播放页核心播放/暂停等焦点操作）。
 * 自带暖色漫射投影、陶瓷高光边与弹簧按压回弹。
 */
@Composable
fun NeuAccentIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 80.dp,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.91f else 1f,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = 560f),
        label = "neuAccentIconScale",
    )
    val accent = Neu.Accent
    val accentSoft = Neu.AccentSoft
    val isDark = Neu.palette.isDark
    val shape = CircleShape

    Box(
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .drawBehind {
                val radius = this.size.minDimension / 2f
                // 底部暖琥珀弥散光晕
                drawHalo(
                    cornerRadius = radius,
                    color = accent,
                    blur = if (pressed) 10.dp.toPx() else 18.dp.toPx(),
                    dx = 0f,
                    dy = if (pressed) 3.dp.toPx() else 7.dp.toPx(),
                    baseAlpha = if (isDark) 0.14f else 0.13f,
                    steps = 10,
                )
            }
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(accentSoft, accent),
                    start = Offset.Zero,
                    end = Offset.Infinite,
                ),
                shape = shape,
            )
            .neuRim(
                shape = shape,
                rimLight = Color.White.copy(alpha = 0.42f),
                rimDark = Color.Black.copy(alpha = 0.18f),
                stroke = 1.2.dp,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** 胶囊拟态按钮，带弹簧按压反馈。 */
@Composable
fun NeuButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Neu.Background,
    highlight: Color = Neu.Highlight,
    shadow: Color = Neu.Shadow,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 620f),
        label = "neuButtonScale",
    )
    val shape = NeuShapes.pill
    val elevated = Neu.SurfaceElevated
    val insetBg = Neu.SurfaceInset
    val decorated = if (pressed && enabled) {
        Modifier
            .background(if (color == Neu.Background) insetBg else color, shape)
            .neuInset(shape, stroke = 2.dp, highlight = highlight, shadow = shadow)
    } else {
        val brush = if (color == Neu.Background) {
            Brush.linearGradient(listOf(elevated, color))
        } else {
            Brush.linearGradient(listOf(color, color))
        }
        Modifier
            .neuRaised(shape, blur = 10.dp, offset = 3.5.dp, highlight = highlight, shadow = shadow)
            .background(brush, shape)
            .neuRim(shape)
    }
    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(decorated)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        content()
    }
}

/** 暖琥珀强调主胶囊按钮（用于「播放全部」「添加音乐目录」等主动作）。 */
@Composable
fun NeuAccentButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 600f),
        label = "neuAccentBtnScale",
    )
    val accent = Neu.Accent
    val accentSoft = Neu.AccentSoft
    val shape = NeuShapes.pill

    Row(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (enabled) 1f else 0.45f
            }
            .drawBehind {
                val radius = size.height / 2f
                drawHalo(
                    cornerRadius = radius,
                    color = accent,
                    blur = if (pressed) 7.dp.toPx() else 13.dp.toPx(),
                    dx = 0f,
                    dy = if (pressed) 2.dp.toPx() else 5.dp.toPx(),
                    baseAlpha = 0.11f,
                    steps = 8,
                )
            }
            .background(
                Brush.horizontalGradient(listOf(accent, accentSoft)),
                shape,
            )
            .neuRim(
                shape = shape,
                rimLight = Color.White.copy(alpha = 0.35f),
                rimDark = Color.Black.copy(alpha = 0.14f),
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        content = content,
    )
}

/**
 * 拟态滑杆：温润内凹槽 + 琥珀渐变进度条 + 拖动自动放大的触感滑块。
 */
@Composable
fun NeuSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = Neu.Accent,
    accentSoft: Color = Neu.AccentSoft,
    trackColor: Color = Neu.SurfaceInset,
    highlight: Color = Neu.Highlight,
    shadow: Color = Neu.Shadow,
) {
    val safeValue = value.coerceIn(0f, 1f)
    var isDragging by remember { mutableStateOf(false) }
    val thumbSize by animateDpAsState(
        targetValue = if (isDragging) 25.dp else 20.dp,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 550f),
        label = "neuSliderThumb",
    )
    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 9.dp else 7.dp,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 550f),
        label = "neuSliderTrack",
    )
    val surfaceColor = Neu.SurfaceElevated

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onValueChange((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                    onValueChangeFinished()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { isDragging = true },
                    onDragEnd = {
                        isDragging = false
                        onValueChangeFinished()
                    },
                    onDragCancel = {
                        isDragging = false
                        onValueChangeFinished()
                    },
                ) { change, _ ->
                    onValueChange((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        // 凹陷轨道
        Box(
            Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .clip(NeuShapes.pill)
                .background(trackColor)
                .neuInset(NeuShapes.pill, stroke = 1.8.dp, highlight = highlight, shadow = shadow)
        ) {
            // 暖色渐变已播放进度
            Box(
                Modifier
                    .fillMaxWidth(safeValue)
                    .height(trackHeight)
                    .background(
                        Brush.horizontalGradient(listOf(accentSoft, accent)),
                        NeuShapes.pill,
                    )
            )
        }

        // 凸起触感滑块
        if (enabled) {
            Box(
                Modifier
                    .offset(x = (maxWidth - thumbSize).coerceAtLeast(0.dp) * safeValue)
                    .size(thumbSize)
                    .drawBehind {
                        if (isDragging) {
                            drawCircle(
                                color = accent.copy(alpha = 0.24f),
                                radius = size.minDimension * 0.85f,
                            )
                        }
                    }
                    .neuRaised(NeuShapes.pill, blur = 7.dp, offset = 2.dp, highlight = highlight, shadow = shadow)
                    .background(surfaceColor, NeuShapes.pill)
                    .neuRim(NeuShapes.pill)
                    .padding(if (isDragging) 6.dp else 5.dp)
                    .background(accent, NeuShapes.pill)
            )
        }
    }
}

/**
 * 拟态小胶囊按钮（预设时长、时间微调、字号 ±）。
 * 选中/强调态带暖琥珀柔和描边与微染，按下弹簧回弹。
 */
@Composable
fun NeuChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.93f else 1f,
        animationSpec = spring(dampingRatio = 0.56f, stiffness = 620f),
        label = "neuChipScale",
    )
    val shape = NeuShapes.pill
    val elevated = Neu.SurfaceElevated
    val insetBg = Neu.SurfaceInset
    val accentColor = Neu.Accent
    val decorated = if (pressed && enabled) {
        Modifier
            .background(insetBg, shape)
            .neuInset(shape, stroke = 2.dp)
    } else if (accent && enabled) {
        Modifier
            .neuRaised(shape, blur = 8.dp, offset = 2.5.dp)
            .background(
                Brush.linearGradient(
                    listOf(
                        elevated,
                        accentColor.copy(alpha = if (Neu.palette.isDark) 0.16f else 0.10f),
                    )
                ),
                shape,
            )
            .neuRim(shape, rimLight = accentColor.copy(alpha = 0.45f), rimDark = accentColor.copy(alpha = 0.18f))
    } else {
        Modifier
            .neuRaised(shape, blur = 8.dp, offset = 2.5.dp)
            .background(Brush.linearGradient(listOf(elevated, Neu.Background)), shape)
            .neuRim(shape)
    }
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(decorated)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = when {
                !enabled -> Neu.TextSecondary.copy(alpha = 0.42f)
                accent -> Neu.Accent
                else -> Neu.TextPrimary
            },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (accent && enabled) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/**
 * 滑动式拟态分段选择器：凹陷轨道 + 弹簧滑动的凸起指示块。
 */
@Composable
fun <T> NeuSegmented(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 13.dp,
    label: (T) -> String,
) {
    val trackShape = RoundedCornerShape(cornerRadius + 5.dp)
    val itemShape = RoundedCornerShape(cornerRadius)
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    val count = options.size.coerceAtLeast(1)
    val itemHeight = 38.dp

    BoxWithConstraints(
        modifier = modifier
            .padding(2.dp)
            .background(Neu.SurfaceInset, trackShape)
            .neuInset(trackShape, stroke = 2.dp)
            .padding(4.dp),
    ) {
        val slotWidth = maxWidth / count
        val indicatorOffset by animateDpAsState(
            targetValue = slotWidth * selectedIndex,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow,
            ),
            label = "neuSegSlide",
        )

        // 滑动的凸起选中块
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(slotWidth)
                .height(itemHeight)
                .neuRaised(itemShape, blur = 8.dp, offset = 2.5.dp)
                .background(
                    Brush.linearGradient(listOf(Neu.SurfaceElevated, Neu.Background)),
                    itemShape,
                )
                .neuRim(itemShape),
        )

        Row(modifier = Modifier.fillMaxWidth()) {
            options.forEach { option ->
                val active = option == selected
                val textColor by animateColorAsState(
                    targetValue = if (active) Neu.Accent else Neu.TextSecondary,
                    animationSpec = tween(durationMillis = 180),
                    label = "neuSegText",
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(itemHeight)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(option) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label(option),
                        color = textColor,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 拟态弹簧开关：开启时凹槽泛起暖琥珀微光，圆钮弹性滑至右侧。 */
@Composable
fun NeuSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val trackWidth = 54.dp
    val trackHeight = 30.dp
    val thumbSize = 24.dp
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) trackWidth - thumbSize - 6.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 500f),
        label = "neuSwitchThumb",
    )
    val trackBg by animateColorAsState(
        targetValue = if (checked) {
            Neu.Accent.copy(alpha = if (Neu.palette.isDark) 0.28f else 0.20f)
        } else {
            Neu.SurfaceInset
        },
        animationSpec = tween(durationMillis = 200),
        label = "neuSwitchTrack",
    )
    val thumbBg by animateColorAsState(
        targetValue = if (checked) Neu.Accent else Neu.SurfaceElevated,
        animationSpec = tween(durationMillis = 200),
        label = "neuSwitchThumbColor",
    )

    Box(
        modifier = modifier
            .size(trackWidth, trackHeight)
            .background(trackBg, RoundedCornerShape(trackHeight / 2))
            .neuInset(RoundedCornerShape(trackHeight / 2), stroke = 2.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
            ) { onCheckedChange(!checked) }
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(thumbSize)
                .neuRaised(CircleShape, blur = 6.dp, offset = 2.dp)
                .background(thumbBg, CircleShape)
                .neuRim(
                    shape = CircleShape,
                    rimLight = Color.White.copy(alpha = if (checked) 0.45f else 0.7f),
                    rimDark = Color.Black.copy(alpha = 0.14f),
                ),
            contentAlignment = Alignment.Center,
        ) {
            // 实体拨动感小微点
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(
                        if (checked) Color.White.copy(alpha = 0.85f) else Neu.TextSecondary.copy(alpha = 0.35f),
                        CircleShape,
                    )
            )
        }
    }
}
