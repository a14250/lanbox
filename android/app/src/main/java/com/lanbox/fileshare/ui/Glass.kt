package com.lanbox.fileshare.ui

import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCanvasBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

/* =====================================================================
 *  LanBox 液态玻璃设计系统（文件盒子 Android）
 *
 *  分层规则：
 *   · 真正走 Backdrop 折射/模糊的「玻璃」只给浮层用 —— 悬浮顶栏、分段标签条、弹窗卡片；
 *   · 列表卡片 / 表单 / 日志这类信息密度高的地方用「材质卡片」（实色 + 细高光边），
 *     不采样背景、不叠玻璃，滚动性能好、字也清楚；
 *   · 输入框是实底 + 聚焦高亮描边，不做成玻璃。
 * ===================================================================== */

/** 页面里要拿来做玻璃采样的「底图层」标记：把它挂在内容容器上即可 */
fun Modifier.lanBoxSource(backdrop: LayerBackdrop): Modifier = this.layerBackdrop(backdrop)

/** 每个页面各自的底图：内容画在它上面，浮层玻璃从它采样 */
@Composable
fun rememberLanGlassBackdrop(): LayerBackdrop = rememberLayerBackdrop()

/* ------------------------------ 底色与光斑 ------------------------------ */

@Composable
fun LiquidBackground(content: @Composable BoxScope.() -> Unit) {
    val dark = isDarkGlass
    val transition = rememberInfiniteTransition(label = "liquid")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Reverse),
        label = "t"
    )
    val base = if (dark) {
        listOf(Color(0xFF040718), Color(0xFF101236), Color(0xFF061126))
    } else {
        listOf(Color(0xFFEAF2FD), Color(0xFFD9E7FA), Color(0xFFF0F5FD))
    }
    val blobA = if (dark) Color(0xFF6FE3FF).copy(alpha = 0.22f) else Color(0xFF5CC8F5).copy(alpha = 0.34f)
    val blobB = if (dark) Color(0xFF9B8BFF).copy(alpha = 0.22f) else Color(0xFF8F8DF5).copy(alpha = 0.28f)
    val blobC = if (dark) Color(0xFF5BE0C4).copy(alpha = 0.10f) else Color(0xFF7FE3CE).copy(alpha = 0.20f)
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(base))
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val ca = Offset(w * (0.18f + 0.16f * t), h * (0.16f + 0.04f * t))
            drawCircle(
                brush = Brush.radialGradient(listOf(blobA, Color.Transparent), center = ca, radius = w * 0.78f),
                radius = w * 0.78f, center = ca
            )
            val cb = Offset(w * (0.88f - 0.22f * t), h * (0.68f + 0.06f * t))
            drawCircle(
                brush = Brush.radialGradient(listOf(blobB, Color.Transparent), center = cb, radius = w * 0.85f),
                radius = w * 0.85f, center = cb
            )
            val cc = Offset(w * (0.1f + 0.5f * t), h * 0.95f)
            drawCircle(
                brush = Brush.radialGradient(listOf(blobC, Color.Transparent), center = cc, radius = w * 0.7f),
                radius = w * 0.7f, center = cc
            )
        }
        content()
    }
}

/* ------------------------------ 真实玻璃浮层 ------------------------------ */

/**
 * 液态玻璃表面：从 [backdrop] 采样背后的内容，做提饱和 + 模糊 + 折射 + 高光 + 投影。
 * backdrop 为空（或系统不支持）时退化为高不透明磨砂（深色 86% / 浅色 92%），保证可读。
 */
@Composable
fun GlassSurface(
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(30.dp),
    blurRadius: Dp = 14.dp,
    lensHeight: Dp = 18.dp,
    lensAmount: Dp = 26.dp,
    elevation: Dp = 22.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val dark = isDarkGlass
    val tint = if (dark) Color.White.copy(alpha = 0.085f) else Color.White.copy(alpha = 0.50f)
    val shadowColor = if (dark) Color.Black.copy(alpha = 0.42f) else Color(0xFF1B3A66).copy(alpha = 0.20f)

    val glassMod: Modifier = if (backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(blurRadius.toPx())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    lens(lensHeight.toPx(), lensAmount.toPx())
                }
            },
            highlight = {
                if (dark) Highlight(width = 1.dp, blurRadius = 0.5.dp, alpha = 0.85f)
                else Highlight(width = 1.dp, blurRadius = 0.5.dp, alpha = 0.55f)
            },
            shadow = { Shadow(radius = elevation, color = shadowColor) },
            onDrawSurface = { drawRect(tint) }
        )
    } else {
        val fallback = if (dark) Color(0xFF111A33).copy(alpha = 0.92f) else Color(0xFFF8FBFF).copy(alpha = 0.95f)
        Modifier
            .shadow(elevation, shape, clip = false, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(shape)
            .background(fallback)
            .border(1.dp, Color.White.copy(alpha = if (dark) 0.20f else 0.75f), shape)
    }

    Box(modifier.then(glassMod).clip(shape), content = content)
}

/** 悬浮玻璃顶栏：把若干行的内容装进一块圆角玻璃里 */
@Composable
fun GlassTopBar(
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(26.dp),
    contentPadding: PaddingValues = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
    content: @Composable RowScope.() -> Unit
) {
    GlassSurface(backdrop = backdrop, modifier = modifier, shape = shape, blurRadius = 16.dp, lensHeight = 16.dp, lensAmount = 24.dp, elevation = 18.dp) {
        Row(
            modifier = Modifier.padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

/**
 * 分段标签条（装在玻璃面板里面，所以自己不再采样背景）：
 * 三个标签等宽，选中项是一枚会滑动的实色渐变胶囊。
 */
@Composable
fun GlassTabBar(
    tabs: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 42.dp
) {
    val dark = isDarkGlass
    val shape = RoundedCornerShape(percent = 50)
    val track = if (dark) Color.White.copy(alpha = 0.07f) else Color(0xFF0A1A2E).copy(alpha = 0.06f)
    val trackBorder = if (dark) Color.White.copy(alpha = 0.10f) else Color(0xFF0A1A2E).copy(alpha = 0.08f)
    val grad = if (dark) listOf(Color(0xFF6FE3FF), Color(0xFF9B8BFF))
    else listOf(Color(0xFF2E9BE0), Color(0xFF6C6BF2))
    val onGrad = if (dark) Color(0xFF04101F) else Color.White

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(track)
            .border(1.dp, trackBorder, shape)
            .padding(4.dp)
    ) {
        val n = tabs.size.coerceAtLeast(1)
        val tabW = (maxWidth - 8.dp) / n
        val offset by animateDpAsState(
            targetValue = tabW * selected.coerceIn(0, n - 1),
            animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow),
            label = "tabIndicator"
        )
        Box(
            Modifier
                .offset(x = offset)
                .width(tabW)
                .height(height)
                .shadow(if (dark) 10.dp else 6.dp, shape, clip = false, ambientColor = grad[0].copy(alpha = 0.45f), spotColor = grad[1].copy(alpha = 0.35f))
                .clip(shape)
                .background(Brush.horizontalGradient(grad))
                .border(1.dp, Color.White.copy(alpha = 0.35f), shape)
        )
        Row(Modifier.fillMaxWidth()) {
            tabs.forEachIndexed { i, label ->
                val sel = i == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(height)
                        .clip(shape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelect(i) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (sel) onGrad else GlassText.copy(alpha = 0.72f),
                        fontSize = 13.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

/* ------------------------------ 材质卡片 ------------------------------ */

/**
 * 信息卡片（列表 / 表单 / 日志）：实色材质 + 顶部镜面高光细边 + 悬浮投影。
 * 可点击时带 0.985 的按压回弹。
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    corner: Dp = 22.dp,
    contentPadding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val dark = isDarkGlass
    val shape = RoundedCornerShape(corner)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (onClick != null && pressed) 0.985f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 800f),
        label = "cardPress"
    )
    val fill = if (dark) {
        Brush.verticalGradient(listOf(Color(0xFF15203C), Color(0xFF0D152B)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF3F8FF)))
    }
    val borderBrush = if (dark) {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.05f)))
    } else {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 1f), Color(0xFF0A1A2E).copy(alpha = 0.08f)))
    }
    val shadowColor = if (dark) Color.Black.copy(alpha = 0.45f) else Color(0xFF1B3A66).copy(alpha = 0.16f)

    var base = modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .shadow(if (dark) 14.dp else 10.dp, shape, clip = false, ambientColor = shadowColor, spotColor = shadowColor)
        .clip(shape)
        .background(fill)
        .background(
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = if (dark) 0.06f else 0.35f), Color.Transparent),
                endY = 90f
            )
        )
        .border(1.dp, borderBrush, shape)
    if (onClick != null) {
        base = base.clickable(interactionSource = interaction, indication = null) { onClick() }
    }
    Column(modifier = base.padding(contentPadding), content = content)
}

/* ------------------------------ 胶囊按钮 ------------------------------ */

@Composable
fun GlassButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val dark = isDarkGlass
    val shape = RoundedCornerShape(percent = 50)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.955f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 900f),
        label = "btnPress"
    )
    val gradA = if (dark) Color(0xFF6FE3FF) else Color(0xFF2E9BE0)
    val gradB = if (dark) Color(0xFF9B8BFF) else Color(0xFF6C6BF2)
    val fillBrush = if (primary) {
        Brush.horizontalGradient(listOf(gradA, gradB))
    } else {
        if (dark) Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.07f)))
        else Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.92f), Color.White.copy(alpha = 0.68f)))
    }
    val stroke = if (primary) {
        Color.White.copy(alpha = 0.35f)
    } else {
        if (dark) Color.White.copy(alpha = 0.20f) else Color(0xFF0A1A2E).copy(alpha = 0.12f)
    }
    val fg = if (primary) (if (dark) Color(0xFF04101F) else Color.White) else GlassText

    var boxMod = modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = if (enabled) 1f else 0.45f
        }
    if (primary && enabled) {
        boxMod = boxMod.shadow(
            14.dp, shape, clip = false,
            ambientColor = gradA.copy(alpha = 0.55f),
            spotColor = gradB.copy(alpha = 0.45f)
        )
    }
    Box(
        modifier = boxMod
            .clip(shape)
            .background(fillBrush)
            .border(1.dp, stroke, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled
            ) { onClick() }
            .padding(
                vertical = if (compact) 7.dp else 13.dp,
                horizontal = if (compact) 14.dp else 18.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = if (compact) 12.sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/* ------------------------------ 输入框 ------------------------------ */

/** 实底输入框 + 聚焦高亮描边（不是玻璃，保证可读） */
@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    placeholder: String = "",
    secret: Boolean = false
) {
    val dark = isDarkGlass
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(15.dp)
    val accent = AccentCyan
    val stroke by animateColorAsState(
        targetValue = if (focused) accent else (if (dark) Color.White.copy(alpha = 0.14f) else Color(0xFF0A1A2E).copy(alpha = 0.14f)),
        label = "fieldStroke"
    )
    val fieldBg = if (dark) Color(0xFF0A1124) else Color.White

    Column(modifier.fillMaxWidth()) {
        if (label.isNotEmpty()) {
            Text(
                label, color = if (focused) accent else TextSecondary, fontSize = 11.sp,
                modifier = Modifier.padding(start = 4.dp, bottom = 5.dp)
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .then(
                    if (focused) Modifier.shadow(
                        8.dp, shape, clip = false,
                        ambientColor = accent.copy(alpha = 0.45f),
                        spotColor = accent.copy(alpha = 0.35f)
                    ) else Modifier
                )
                .clip(shape)
                .background(fieldBg)
                .border(if (focused) 1.6.dp else 1.dp, stroke, shape)
                .padding(horizontal = 14.dp, vertical = 13.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = GlassText, fontSize = 14.5.sp),
                cursorBrush = SolidColor(accent),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty() && placeholder.isNotEmpty()) {
                            Text(placeholder, color = TextSecondary.copy(alpha = 0.6f), fontSize = 14.5.sp)
                        }
                        inner()
                    }
                }
            )
        }
    }
}

/* ------------------------------ 小标签 ------------------------------ */

@Composable
fun TagChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val dark = isDarkGlass
    val shape = RoundedCornerShape(percent = 50)
    val bg by animateColorAsState(
        targetValue = if (selected) Color.Transparent else (if (dark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.75f)),
        label = "chipBg"
    )
    val stroke = if (selected) Color.White.copy(alpha = 0.4f)
    else (if (dark) Color.White.copy(alpha = 0.18f) else Color(0xFF0A1A2E).copy(alpha = 0.12f))
    val grad = if (dark) listOf(Color(0xFF6FE3FF), Color(0xFF9B8BFF)) else listOf(Color(0xFF2E9BE0), Color(0xFF6C6BF2))
    val fg = if (selected) (if (dark) Color(0xFF04101F) else Color.White) else GlassText

    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) Brush.horizontalGradient(grad) else SolidColor(bg))
            .border(1.dp, stroke, shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

/* ------------------------------ 弹窗 ------------------------------ */

/** 让弹窗背后的界面做背景模糊（Android 12+ 系统能力）并把遮罩调成半透明 */
@Composable
fun DialogBlur(dim: Float = 0.46f) {
    val view = LocalView.current
    LaunchedEffect(Unit) {
        val provider = view.parent as? DialogWindowProvider ?: return@LaunchedEffect
        val w = provider.window ?: return@LaunchedEffect
        w.setDimAmount(dim)
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { w.setBackgroundBlurRadius(56) }
        }
    }
}

/**
 * 弹窗玻璃卡片：弹窗是独立窗口采不到页面图层，所以自带一张「壁纸底」做 Backdrop，
 * 在壁纸上真的走 blur + lens + 高光；低版本退化成实色磨砂。
 */
@Composable
fun GlassDialogCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val dark = isDarkGlass
    val shape = RoundedCornerShape(28.dp)
    val wallpaper = rememberCanvasBackdrop {
        if (dark) {
            drawRect(Brush.verticalGradient(listOf(Color(0xFF040718), Color(0xFF1A1748), Color(0xFF081327))))
        } else {
            drawRect(Brush.verticalGradient(listOf(Color(0xFFE6F0FD), Color(0xFFCBDDF9), Color(0xFFEFF5FD))))
        }
        drawCircle(
            brush = Brush.radialGradient(
                listOf(if (dark) Color(0xFF6FE3FF).copy(alpha = 0.50f) else Color(0xFF4FC0F0).copy(alpha = 0.55f), Color.Transparent),
                center = Offset(size.width * 0.12f, size.height * 0.08f),
                radius = size.width * 0.85f
            ),
            radius = size.width * 0.85f, center = Offset(size.width * 0.12f, size.height * 0.08f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(if (dark) Color(0xFF9B8BFF).copy(alpha = 0.50f) else Color(0xFF8F8DF5).copy(alpha = 0.45f), Color.Transparent),
                center = Offset(size.width * 0.9f, size.height * 0.9f),
                radius = size.width * 0.9f
            ),
            radius = size.width * 0.9f, center = Offset(size.width * 0.9f, size.height * 0.9f)
        )
    }
    val tint = if (dark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.55f)
    val shadowColor = if (dark) Color.Black.copy(alpha = 0.5f) else Color(0xFF1B3A66).copy(alpha = 0.28f)
    val mod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.drawBackdrop(
            backdrop = wallpaper,
            shape = { shape },
            effects = {
                vibrancy()
                blur(20.dp.toPx())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    lens(20.dp.toPx(), 28.dp.toPx())
                }
            },
            highlight = { Highlight(width = 1.dp, blurRadius = 0.5.dp, alpha = 0.9f) },
            shadow = { Shadow(radius = 30.dp, color = shadowColor) },
            onDrawSurface = { drawRect(tint) }
        )
    } else {
        Modifier
            .shadow(26.dp, shape, clip = false, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(shape)
            .background(if (dark) Color(0xFF121B34) else Color(0xFFF7FAFF))
            .border(1.dp, Color.White.copy(alpha = if (dark) 0.22f else 0.8f), shape)
    }
    Column(
        modifier
            .fillMaxWidth()
            .then(mod)
            .padding(18.dp),
        content = content
    )
}