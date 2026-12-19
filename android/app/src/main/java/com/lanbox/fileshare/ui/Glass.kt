package com.lanbox.fileshare.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LiquidBackground(content: @Composable BoxScope.() -> Unit) {
    val transition = rememberInfiniteTransition(label = "liquid")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Reverse),
        label = "t"
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(Color(0xFF070A1E), Color(0xFF151136), Color(0xFF0A1230)))
            )
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color(0xFF6FE3FF).copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(w * (0.2f + 0.15f * t), h * 0.18f),
                    radius = w * 0.75f
                ),
                radius = w * 0.75f,
                center = Offset(w * (0.2f + 0.15f * t), h * 0.18f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color(0xFF9B8BFF).copy(alpha = 0.20f), Color.Transparent),
                    center = Offset(w * (0.85f - 0.2f * t), h * 0.72f),
                    radius = w * 0.8f
                ),
                radius = w * 0.8f,
                center = Offset(w * (0.85f - 0.2f * t), h * 0.72f)
            )
        }
        content()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    corner: Dp = 22.dp,
    contentPadding: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(corner)
    var base = modifier
        .shadow(14.dp, shape, clip = false, ambientColor = Color(0x66000000), spotColor = Color(0x99000000))
        .clip(shape)
        .background(
            Brush.linearGradient(
                listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.06f))
            )
        )
        .border(
            1.dp,
            Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.08f))),
            shape
        )
    if (onClick != null) base = base.clickable { onClick() }
    Column(modifier = base.padding(contentPadding), content = content)
}

@Composable
fun GlassButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(if (compact) 13.dp else 18.dp)
    // Apple 风格：按下瞬间就缩一点（90ms 起步），手一松立刻弹回，不等抬手才反馈
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.965f else 1f,
        animationSpec = tween(durationMillis = if (pressed) 90 else 220),
        label = "btnPress"
    )
    val brush = if (primary) {
        Brush.horizontalGradient(listOf(AccentCyan, AccentViolet))
    } else {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.08f)))
    }
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(brush)
            .border(1.dp, Color.White.copy(alpha = if (primary) 0.35f else 0.26f), shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled
            ) { onClick() }
            .padding(
                vertical = if (compact) 8.dp else 13.dp,
                horizontal = if (compact) 12.dp else 14.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (primary) Color(0xFF06122A) else Color.White.copy(alpha = if (enabled) 1f else 0.4f),
            fontSize = if (compact) 12.sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    placeholder: String = "",
    secret: Boolean = false
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    // 标题放外面、自己画边框：原来用 OutlinedTextField 的浮动标题，
    // 标题会把边框「切」出一个缺口，看起来就是一条断层。
    Column(modifier.fillMaxWidth()) {
        if (label.isNotEmpty()) {
            Text(
                label, color = TextSecondary, fontSize = 11.sp,
                modifier = Modifier.padding(start = 2.dp, bottom = 5.dp)
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color.White.copy(alpha = if (focused) 0.10f else 0.06f))
                .border(
                    if (focused) 1.5.dp else 1.dp,
                    if (focused) AccentCyan else Color.White.copy(alpha = 0.18f),
                    shape
                )
                .padding(horizontal = 14.dp, vertical = 13.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = GlassText, fontSize = 14.5.sp),
                cursorBrush = SolidColor(AccentCyan),
                visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { focused = it.isFocused },
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty() && placeholder.isNotEmpty()) {
                            Text(placeholder, color = TextSecondary, fontSize = 14.5.sp)
                        }
                        inner()
                    }
                }
            )
        }
    }
}

@Composable
fun TagChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                if (selected) Brush.horizontalGradient(listOf(AccentCyan, AccentViolet))
                else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.08f)))
            )
            .border(1.dp, Color.White.copy(alpha = if (selected) 0.5f else 0.2f), shape)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (selected) Color(0xFF06122A) else Color.White,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

/** 让弹窗背后的界面做高斯模糊（Android 12+ 系统级模糊），并加深遮罩、卡片底更实 */
@Composable
fun DialogBlur(dim: Float = 0.52f) {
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

/** 弹窗专用卡片：比普通 GlassCard 更不透明，免得背后内容透上来看着乱 */
@Composable
fun GlassDialogCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier
            .fillMaxWidth()
            .shadow(26.dp, shape)
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xF2141D33), Color(0xF20A1022))))
            .border(1.dp, Color.White.copy(alpha = 0.22f), shape)
            .padding(18.dp)
    ) {
        Column(content = content)
    }
}
