package com.lanbox.link

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.lanbox.link.net.Channel
import com.lanbox.link.net.DlRecord
import com.lanbox.link.net.deviceOf
import com.lanbox.link.net.LinkItem
import com.lanbox.link.net.LinkUrl
import com.lanbox.link.net.PublicNet
import com.lanbox.link.net.Reach
import com.lanbox.link.net.sizeText
import com.lanbox.link.net.timeText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

// ---------------- 配色（跟随系统深浅色自动切换） ----------------
private object LgPalette { var dark by mutableStateOf(true) }
private val isDark: Boolean get() = LgPalette.dark

private val BG: Color get() = if (isDark) Color(0xFF040718) else Color(0xFFEAF2FD)
private val BG2: Color get() = if (isDark) Color(0xFF101236) else Color(0xFFD9E7FA)
private val TEXT_MAIN: Color get() = if (isDark) Color(0xFFF4F8FF) else Color(0xFF0A1A2E)
private val TEXT_SUB: Color get() = if (isDark) Color(0xB3FFFFFF) else Color(0x99102036)
private val CYAN: Color get() = if (isDark) Color(0xFF6FE3FF) else Color(0xFF0B7DB8)
private val VIOLET: Color get() = if (isDark) Color(0xFF9B8BFF) else Color(0xFF5A5FE6)
private val MINT: Color get() = if (isDark) Color(0xFF5BE0C4) else Color(0xFF0B957C)
private val WARN: Color get() = if (isDark) Color(0xFFFF7A8A) else Color(0xFFC63A4B)

/** 一条地址的可达性探测结果：ok=null 表示正在测 */
private data class ProbeUi(val ok: Boolean?, val note: String)

private val TTL_NAMES = listOf(
    3600_000L to "1 小时",
    24 * 3600_000L to "1 天",
    7 * 24 * 3600_000L to "7 天",
    30 * 24 * 3600_000L to "30 天",
    0L to "永久"
)

class MainActivity : ComponentActivity() {

    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LinkHub.init(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        // 进来就把服务拉起来：存档里的直链立即可用
        if (allFilesAllowed(this)) LinkService.start(this)
        enableEdgeToEdge()
        setContent { App() }
    }

    override fun onResume() {
        super.onResume()
        // 从「所有文件访问」设置页回来：直接把服务拉起来，不用再点一次
        if (allFilesAllowed(this) && !LinkHub.running) LinkService.start(this)
    }
}

private fun allFilesAllowed(ctx: android.content.Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

// ---------------- 液态玻璃小组件 ----------------

/** 页面底图：深浅两套渐变 + 三团缓慢漂移的光斑，给浮层玻璃当采样源 */
@Composable
private fun LiquidBg(inner: @Composable BoxScope.() -> Unit) {
    val dark = isDark
    val transition = rememberInfiniteTransition(label = "liquid")
    val t by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Reverse),
        label = "t"
    )
    val base = if (dark) listOf(Color(0xFF040718), Color(0xFF101236), Color(0xFF061126))
    else listOf(Color(0xFFEAF2FD), Color(0xFFD9E7FA), Color(0xFFF0F5FD))
    val a = if (dark) Color(0xFF6FE3FF).copy(alpha = 0.22f) else Color(0xFF5CC8F5).copy(alpha = 0.34f)
    val b = if (dark) Color(0xFF9B8BFF).copy(alpha = 0.22f) else Color(0xFF8F8DF5).copy(alpha = 0.28f)
    val c = if (dark) Color(0xFF5BE0C4).copy(alpha = 0.10f) else Color(0xFF7FE3CE).copy(alpha = 0.20f)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(base))) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val ca = Offset(w * (0.18f + 0.16f * t), h * (0.16f + 0.04f * t))
            drawCircle(Brush.radialGradient(listOf(a, Color.Transparent), center = ca, radius = w * 0.78f), w * 0.78f, ca)
            val cb = Offset(w * (0.88f - 0.22f * t), h * (0.68f + 0.06f * t))
            drawCircle(Brush.radialGradient(listOf(b, Color.Transparent), center = cb, radius = w * 0.85f), w * 0.85f, cb)
            val cc = Offset(w * (0.1f + 0.5f * t), h * 0.95f)
            drawCircle(Brush.radialGradient(listOf(c, Color.Transparent), center = cc, radius = w * 0.7f), w * 0.7f, cc)
        }
        inner()
    }
}

/** 真实液态玻璃表面：采样 [backdrop] 做提饱和 + 模糊 + 折射 + 高光 + 投影 */
@Composable
private fun GlassSurface(
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(30.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val dark = isDark
    val tint = if (dark) Color.White.copy(alpha = 0.085f) else Color.White.copy(alpha = 0.50f)
    val shadowColor = if (dark) Color.Black.copy(alpha = 0.42f) else Color(0xFF1B3A66).copy(alpha = 0.20f)
    val glassMod: Modifier = if (backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(15.dp.toPx())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    lens(18.dp.toPx(), 24.dp.toPx())
                }
            },
            highlight = { Highlight(width = 1.dp, blurRadius = 0.5.dp, alpha = if (dark) 0.85f else 0.55f) },
            shadow = { Shadow(radius = 22.dp, color = shadowColor) },
            onDrawSurface = { drawRect(tint) }
        )
    } else {
        val fallback = if (dark) Color(0xFF111A33).copy(alpha = 0.92f) else Color(0xFFF8FBFF).copy(alpha = 0.95f)
        Modifier
            .shadow(22.dp, shape, clip = false, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(shape)
            .background(fallback)
            .border(1.dp, Color.White.copy(alpha = if (dark) 0.20f else 0.75f), shape)
    }
    Box(modifier.then(glassMod).clip(shape), content = content)
}

/** 悬浮玻璃顶栏 */
@Composable
private fun GlassTopBar(
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(28.dp),
    content: @Composable RowScope.() -> Unit
) {
    GlassSurface(backdrop = backdrop, modifier = modifier, shape = shape) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

/** 信息卡片（实色材质 + 镜面细边 + 投影）—— 列表和表单用材质，不做玻璃叠玻璃 */
@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    padding: Int = 16,
    inner: @Composable () -> Unit
) {
    val dark = isDark
    val shape = RoundedCornerShape(22.dp)
    val fill = if (dark) Brush.verticalGradient(listOf(Color(0xFF15203C), Color(0xFF0D152B)))
    else Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF3F8FF)))
    val borderBrush = if (dark) Brush.linearGradient(listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.05f)))
    else Brush.linearGradient(listOf(Color.White, Color(0xFF0A1A2E).copy(alpha = 0.08f)))
    val shadowColor = if (dark) Color.Black.copy(alpha = 0.45f) else Color(0xFF1B3A66).copy(alpha = 0.16f)
    Box(
        modifier
            .fillMaxWidth()
            .shadow(if (dark) 14.dp else 10.dp, shape, clip = false, ambientColor = shadowColor, spotColor = shadowColor)
            .clip(shape)
            .background(fill)
            .border(1.dp, borderBrush, shape)
            .padding(padding.dp)
    ) { inner() }
}

/** 胶囊按钮：主按钮青紫渐变带辉光，次按钮半透明玻璃片；按下回弹 */
@Composable
private fun Btn(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    small: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val dark = isDark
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
    val fill = if (primary) Brush.horizontalGradient(listOf(gradA, gradB))
    else if (dark) Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.07f)))
    else Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.92f), Color.White.copy(alpha = 0.68f)))
    val stroke = if (primary) Color.White.copy(alpha = 0.35f)
    else if (dark) Color.White.copy(alpha = 0.20f) else Color(0xFF0A1A2E).copy(alpha = 0.12f)
    var m = modifier.graphicsLayer {
        scaleX = scale
        scaleY = scale
        alpha = if (enabled) 1f else 0.45f
    }
    if (primary && enabled) {
        m = m.shadow(14.dp, shape, clip = false, ambientColor = gradA.copy(alpha = 0.55f), spotColor = gradB.copy(alpha = 0.45f))
    }
    Box(
        modifier = m
            .clip(shape)
            .background(fill)
            .border(1.dp, stroke, shape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled) { onClick() }
            .padding(horizontal = if (small) 13.dp else 18.dp, vertical = if (small) 7.dp else 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (primary) (if (dark) Color(0xFF04101F) else Color.White) else TEXT_MAIN,
            fontSize = if (small) 12.sp else 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun Tag(text: String, color: Color = TEXT_SUB) {
    Text(text, color = color, fontSize = 11.sp)
}

/** 每一路地址的开关：开=青紫渐变胶囊，关=暗底红字 */
@Composable
private fun Pill(text: String, on: Boolean, onClick: () -> Unit) {
    val dark = isDark
    val shape = RoundedCornerShape(percent = 50)
    val grad = if (dark) listOf(Color(0xFF6FE3FF), Color(0xFF9B8BFF)) else listOf(Color(0xFF2E9BE0), Color(0xFF6C6BF2))
    val bg by animateColorAsState(
        targetValue = if (on) Color.Transparent else (if (dark) Color.White.copy(alpha = 0.10f) else Color(0xFF0A1A2E).copy(alpha = 0.06f)),
        label = "pillBg"
    )
    Box(
        Modifier
            .clip(shape)
            .background(if (on) Brush.horizontalGradient(grad) else SolidColor(bg))
            .border(1.dp, if (on) Color.White.copy(alpha = 0.35f) else WARN.copy(alpha = 0.45f), shape)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
            .padding(horizontal = 11.dp, vertical = 4.dp)
    ) {
        Text(
            if (on) "开" else "关",
            color = if (on) (if (dark) Color(0xFF04101F) else Color.White) else WARN,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/** 实底输入框 + 聚焦高亮描边（不做成玻璃，保证可读） */
@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    numeric: Boolean = false
) {
    val dark = isDark
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(15.dp)
    val accent = CYAN
    val stroke by animateColorAsState(
        targetValue = if (focused) accent else (if (dark) Color.White.copy(alpha = 0.14f) else Color(0xFF0A1A2E).copy(alpha = 0.14f)),
        label = "fieldStroke"
    )
    val fieldBg = if (dark) Color(0xFF0A1124) else Color.White
    Column(modifier) {
        Text(
            label, color = if (focused) accent else TEXT_SUB, fontSize = 11.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 5.dp)
        )
        Box(
            Modifier
                .fillMaxWidth()
                .then(
                    if (focused) Modifier.shadow(8.dp, shape, clip = false, ambientColor = accent.copy(alpha = 0.45f), spotColor = accent.copy(alpha = 0.35f))
                    else Modifier
                )
                .clip(shape)
                .background(fieldBg)
                .border(if (focused) 1.6.dp else 1.dp, stroke, shape)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            BasicTextField(
                value = value,
                onValueChange = { v -> onChange(if (numeric) v.filter { it.isDigit() }.take(5) else v.take(8)) },
                singleLine = true,
                textStyle = TextStyle(fontSize = 15.sp, color = TEXT_MAIN),
                cursorBrush = SolidColor(accent),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }
            )
        }
    }
}

/** 弹窗背后的系统级背景模糊（Android 12+） */
@Composable
private fun DialogBlur(dim: Float = 0.46f) {
    val view = LocalView.current
    LaunchedEffect(Unit) {
        val provider = view.parent as? DialogWindowProvider ?: return@LaunchedEffect
        val w = provider.window ?: return@LaunchedEffect
        w.setDimAmount(dim)
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) runCatching { w.setBackgroundBlurRadius(56) }
    }
}

/**
 * 弹窗玻璃卡片：弹窗是独立窗口采不到页面图层，自带一张「壁纸底」做 Backdrop，
 * 在壁纸上真的走 blur + lens + 高光；低版本退化成实色磨砂。
 */
@Composable
private fun GlassDialogCard(
    modifier: Modifier = Modifier,
    padding: Int = 18,
    inner: @Composable ColumnScope.() -> Unit
) {
    val dark = isDark
    val shape = RoundedCornerShape(28.dp)
    val wallpaper = rememberCanvasBackdrop {
        if (dark) drawRect(Brush.verticalGradient(listOf(Color(0xFF040718), Color(0xFF1A1748), Color(0xFF081327))))
        else drawRect(Brush.verticalGradient(listOf(Color(0xFFE6F0FD), Color(0xFFCBDDF9), Color(0xFFEFF5FD))))
        drawCircle(
            brush = Brush.radialGradient(
                listOf(if (dark) Color(0xFF6FE3FF).copy(alpha = 0.50f) else Color(0xFF4FC0F0).copy(alpha = 0.55f), Color.Transparent),
                center = Offset(size.width * 0.12f, size.height * 0.08f), radius = size.width * 0.85f
            ),
            radius = size.width * 0.85f, center = Offset(size.width * 0.12f, size.height * 0.08f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(if (dark) Color(0xFF9B8BFF).copy(alpha = 0.50f) else Color(0xFF8F8DF5).copy(alpha = 0.45f), Color.Transparent),
                center = Offset(size.width * 0.9f, size.height * 0.9f), radius = size.width * 0.9f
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
    Column(modifier.fillMaxWidth().then(mod).padding(padding.dp), content = inner)
}

// ---------------- 主界面 ----------------

@Composable
private fun App() {
    val sysDark = isSystemInDarkTheme()
    SideEffect { LgPalette.dark = sysDark }
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            tick++
        }
    }

    var links by remember { mutableStateOf<List<LinkItem>>(emptyList()) }
    var addrMap by remember { mutableStateOf<Map<String, List<LinkUrl>>>(emptyMap()) }
    var recMap by remember { mutableStateOf<Map<String, List<DlRecord>>>(emptyMap()) }
    var ipv4 by remember { mutableStateOf(PublicNet.localIpv4()) }
    var pubV4 by remember { mutableStateOf<String?>(null) }
    var v6 by remember { mutableStateOf(PublicNet.globalIpv6()) }
    var hbOk by remember { mutableStateOf<Boolean?>(null) }
    var probes by remember { mutableStateOf<Map<String, ProbeUi>>(emptyMap()) }
    var probeKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(tick / 3) {
        val srv = LinkHub.server
        if (srv != null && srv.running) {
            val ls = srv.list()
            links = ls
            withContext(Dispatchers.IO) {
                addrMap = ls.associate { it.token to srv.allUrls(it) }
                recMap = ls.associate { it.token to srv.downloads(it) }
                ipv4 = PublicNet.localIpv4()
                pubV4 = PublicNet.publicIpv4()
                v6 = PublicNet.globalIpv6()
                hbOk = pingLocal(LinkHub.port)
            }
        } else {
            links = emptyList()
            addrMap = emptyMap()
            withContext(Dispatchers.IO) {
                ipv4 = PublicNet.localIpv4()
                v6 = PublicNet.globalIpv6()
            }
        }
    }

    // 可达性探测：进页面先测一轮、生成直链后立刻重测，之后每 5 秒复测一轮。
    // 每条地址并行测（各自 2.5 秒超时），一轮最多 2.5 秒；不再挂在 tick 上，避免测到一半被取消。
    LaunchedEffect(probeKey) {
        while (true) {
            val srv = LinkHub.server
            if (srv == null || !srv.running) {
                if (probes.isNotEmpty()) probes = emptyMap()
            } else {
                val rows: List<LinkUrl> = withContext(Dispatchers.IO) {
                    srv.list().flatMap { srv.allUrls(it) }
                }.distinctBy { it.url }
                if (rows.isEmpty()) {
                    if (probes.isNotEmpty()) probes = emptyMap()
                } else {
                    val known = probes
                    if (rows.any { known[it.url] == null }) {
                        probes = rows.associate { it.url to (known[it.url] ?: ProbeUi(null, "检测中…")) }
                    }
                    val egress = withContext(Dispatchers.IO) { PublicNet.publicIpv6() }
                    val fresh = coroutineScope {
                        rows.map { lu ->
                            async(Dispatchers.IO) {
                                val r = Reach.ping(lu.url)
                                val host = Reach.hostOf(lu.url)
                                lu.url to when {
                                    !r.ok -> ProbeUi(false, "不可达 · " + r.note)
                                    // 只有公网 IPv6 要看出口：能应答但不是运营商出口那条，外面照样连不上
                                    lu.channel == Channel.V6 && egress != null && !host.equals(egress, true) ->
                                        ProbeUi(false, "不可达 · 不是出口地址")
                                    lu.channel == Channel.LAN -> ProbeUi(true, "可达 · ${r.ms} ms（仅局域网）")
                                    lu.channel == Channel.V6 && egress == null -> ProbeUi(true, "可达 · ${r.ms} ms（出口未确认）")
                                    else -> ProbeUi(true, "可达 · ${r.ms} ms")
                                }
                            }
                        }.awaitAll()
                    }.toMap()
                    probes = fresh
                }
            }
            delay(5000)
        }
    }

    // 新建区状态
    var picked by remember { mutableStateOf<File?>(null) }
    var ttl by remember { mutableStateOf(TTL_NAMES[1].first) }
    var code by remember { mutableStateOf(randomCode()) }
    var portText by remember { mutableStateOf(LinkHub.port.toString()) }
    var showPicker by remember { mutableStateOf(false) }
    var pickerMode by remember { mutableStateOf(PickMode.FILE) }
    // 每秒的 tick 会触发重组，这里直接现算，从设置页授权回来就能刷新
    val permOk = allFilesAllowed(ctx)
    var msg by remember { mutableStateOf<Pair<String, Color>?>(null) }

    // 弹窗
    var ttlTarget by remember { mutableStateOf<LinkItem?>(null) }
    var codeTarget by remember { mutableStateOf<LinkItem?>(null) }
    var qrTarget by remember { mutableStateOf<LinkItem?>(null) }
    var delTarget by remember { mutableStateOf<LinkItem?>(null) }

    val backdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize()) {
        // ---------- 内容层：滚动内容画在底图上，供顶栏玻璃采样 ----------
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            LiquidBg {
                Column(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                ) {
                    Spacer(Modifier.height(92.dp))   // 给悬浮玻璃顶栏让位

                    // 服务状态
            GlassCard {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("服务", color = TEXT_MAIN, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Btn(if (LinkHub.running) "停止" else "启动") {
                            if (LinkHub.running) {
                                LinkService.stop(ctx)
                                LinkHub.stop()
                                msg = "已停止" to TEXT_SUB
                            } else {
                                LinkService.start(ctx)
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { LinkHub.ensureStarted() }
                                    msg = if (ok) "已在端口 ${LinkHub.port} 启动" to MINT
                                    else ("启动失败：" + (LinkHub.lastError ?: "端口可能被占用")) to WARN
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val srv = LinkHub.server
                    StatusLine("监听端口", "${LinkHub.port}" + if (srv?.running == true)
                        "（IPv4 ${if (srv.boundV4) "已监听" else "未监听"} · IPv6 ${if (srv.boundV6) "已监听" else "未监听"}）" else "（未启动）")
                    StatusLine("本机内网", "IPv4 $ipv4（只做自测用，不对外发）")
                    StatusLine(
                        "公网 IPv6",
                        if (v6.isEmpty()) "没有（这个网络拿不到 IPv6，直链出不去）"
                        else "${v6.size} 个 · 卡片里逐条标可达 / 不可达"
                    )
                    StatusLine(
                        "公网 IPv4",
                        (pubV4 ?: "没探测到") + "（要在路由器做端口映射或 DMZ 才能从外面连）"
                    )
                    if (v6.isEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "当前网络没有全局 IPv6：IPv6 直链在外面打不开，只能看下面 IPv4 那条通不通（一般要端口映射）。",
                            color = WARN, fontSize = 11.sp
                        )
                    }
                    StatusLine(
                        "自检",
                        when (hbOk) {
                            true -> "本机回环应答正常"
                            false -> "本机回环无应答（进程可能被系统冻结了）"
                            null -> "检测中…"
                        }
                    )
                    val ign = batteryIgnoring(ctx)
                    StatusLine("电池白名单", if (ign) "已加入（息屏不会冻）" else "未加入 → 息屏可能被冻结")
                    if (!ign) {
                        Spacer(Modifier.height(8.dp))
                        Btn("免电池优化") {
                            runCatching {
                                ctx.startActivity(
                                    Intent(
                                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                        Uri.parse("package:${ctx.packageName}")
                                    )
                                )
                            }.onFailure {
                                runCatching {
                                    ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                }
                            }
                        }
                        Text(
                            "不加的话：手机息屏几分钟后系统会冻结进程，外面能连上端口但没有任何响应。给了「所有文件访问」和免电池优化，再加上系统里把它锁后台，才能长时间挂着。",
                            color = WARN, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    if (!permOk) {
                        Spacer(Modifier.height(8.dp))
                        Btn("申请「所有文件访问」") {
                            runCatching {
                                ctx.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                        Uri.parse("package:${ctx.packageName}")
                                    )
                                )
                            }
                        }
                        Text(
                            "不给这个权限也能用：只能放 App 私有目录的文件；给了才能直接放手机里任意目录（不复制文件）。",
                            color = TEXT_SUB, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Field(portText, { portText = it }, "端口", Modifier.width(120.dp), numeric = true)
                        Spacer(Modifier.width(10.dp))
                        Btn("应用端口", small = true) {
                            val p = portText.toIntOrNull() ?: 0
                            if (p in 1024..65535) {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        LinkHub.stop()
                                        LinkHub.setPort(ctx, p)
                                        if (LinkHub.running) LinkHub.ensureStarted()
                                    }
                                    msg = "端口改为 $p" to MINT
                                }
                            } else msg = "端口要 1024–65535" to WARN
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // 新建直链
            GlassCard {
                Column {
                    Text("新建直链", color = TEXT_MAIN, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        picked?.absolutePath ?: "还没选内容：点下面「选文件」或「选文件夹」",
                        color = if (picked != null) CYAN else TEXT_SUB,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(8.dp))
                    Row {
                        Btn("选文件", small = true) {
                            pickerMode = PickMode.FILE
                            showPicker = true
                        }
                        Spacer(Modifier.width(8.dp))
                        Btn("选文件夹", small = true) {
                            pickerMode = PickMode.DIR
                            showPicker = true
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Tag("有效期")
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TTL_NAMES.forEach { (ms, name) ->
                            Box(Modifier.padding(end = 8.dp)) {
                                Btn(name, primary = ttl == ms, small = true) { ttl = ms }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Field(code, { code = it }, "提取码（留空不要）", Modifier.width(180.dp))
                        Spacer(Modifier.width(10.dp))
                        Btn("换一个", small = true) { code = randomCode() }
                    }
                    Spacer(Modifier.height(12.dp))
                    Btn("生成直链", primary = true) {
                        val f = picked
                        if (f == null) {
                            msg = "先选一个文件或文件夹" to WARN
                            return@Btn
                        }
                        if (!f.exists()) {
                            msg = "这个路径读不到了，重新选一次" to WARN
                            return@Btn
                        }
                        scope.launch {
                            val item = withContext(Dispatchers.IO) {
                                val srv = LinkHub.server ?: run {
                                    LinkHub.ensureStarted()
                                    LinkHub.server
                                }
                                srv?.create(f, code.trim(), ttl)
                            }
                            if (item == null) {
                                msg = "服务没起来，先点上面的启动" to WARN
                            } else {
                                LinkHub.persist()
                                msg = "已生成：${item.name} · 正在测各地址可达性" to MINT
                                picked = null
                                code = randomCode()
                                probeKey++
                                tick++
                            }
                        }
                    }
                    msg?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it.first, color = it.second, fontSize = 12.sp)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text("已生成的直链（${links.count { it.alive }} 条有效）", color = TEXT_MAIN, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))

            if (links.isEmpty()) {
                GlassCard {
                    Text(
                        "还没有直链。选好文件或文件夹，点「生成直链」，再把网址发给对方就能下载。",
                        color = TEXT_SUB, fontSize = 12.sp
                    )
                }
            }

            links.forEach { item ->
                LinkCard(
                    item = item,
                    rows = addrMap[item.token] ?: emptyList(),
                    probes = probes,
                    records = recMap[item.token] ?: emptyList(),
                    onClearRecords = {
                        LinkHub.server?.clearDownloads(item)
                        tick++
                    },
                    onCopy = { url ->
                        clip.setText(AnnotatedString(url))
                        msg = "已复制" to MINT
                    },
                    onToggleChannel = { ch, on ->
                        item.setOpen(ch, on)
                        LinkHub.persist()
                        tick++
                    },
                    onChangeTtl = { ttlTarget = item },
                    onToggleEnabled = {
                        if (item.enabled) item.enabled = false else {
                            if (item.expired) item.expireAt = System.currentTimeMillis() + 24 * 3600_000L
                            item.enabled = true
                        }
                        LinkHub.persist()
                        tick++
                    },
                    onChangeCode = { codeTarget = item },
                    onQr = { qrTarget = item },
                    onDelete = { delTarget = item }
                )
                Spacer(Modifier.height(10.dp))
            }

                    Spacer(Modifier.height(24.dp))
                    Tag("提示：关掉本页或锁屏不影响，服务跑在前台服务里；在通知栏可以一键停止。")
                    Spacer(Modifier.height(30.dp))
                }
            }
        }

        // ---------- 浮层：液态玻璃顶栏（品牌角标 + 标题 + 运行状态） ----------
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            GlassTopBar(backdrop = backdrop, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(
                                if (isDark) listOf(Color(0xFF6FE3FF), Color(0xFF9B8BFF))
                                else listOf(Color(0xFF2E9BE0), Color(0xFF6C6BF2))
                            )
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "链", color = if (isDark) Color(0xFF04101F) else Color.White,
                        fontSize = 17.sp, fontWeight = FontWeight.Black
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("直链盒子", color = TEXT_MAIN, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Tag("文件 / 文件夹 · IPv4 / IPv6 · 自动测可达性", TEXT_SUB)
                }
                Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (LinkHub.running) MINT else WARN)
                )
                Spacer(Modifier.width(5.dp))
                Tag(if (LinkHub.running) "运行中" else "未运行", if (LinkHub.running) MINT else WARN)
            }
        }
    }

    if (showPicker) {
        FilePickerDialog(
            mode = pickerMode,
            onDismiss = { showPicker = false },
            onPick = { f ->
                picked = f
                showPicker = false
                msg = ("已选：" + (if (f.isDirectory) "文件夹 " else "文件 ") + f.name) to CYAN
            }
        )
    }

    ttlTarget?.let { item ->
        Dialog(onDismissRequest = { ttlTarget = null }) {
            DialogBlur()
            GlassDialogCard(modifier = Modifier.fillMaxWidth()) {
                Text("改有效期", color = TEXT_MAIN, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text("从此刻重新计算，改完立即生效", color = TEXT_SUB, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                TTL_NAMES.forEach { (ms, name) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                item.expireAt = if (ms <= 0) 0L else System.currentTimeMillis() + ms
                                if (!item.enabled) item.enabled = true
                                LinkHub.persist()
                                ttlTarget = null
                                msg = "有效期已改为 $name" to MINT
                                tick++
                            }
                            .padding(vertical = 12.dp, horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(name, color = TEXT_MAIN, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text("›", color = TEXT_SUB, fontSize = 18.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Btn("取消", modifier = Modifier.fillMaxWidth()) { ttlTarget = null }
            }
        }
    }

    codeTarget?.let { item ->
        var text by remember { mutableStateOf(item.code) }
        Dialog(onDismissRequest = { codeTarget = null }) {
            DialogBlur()
            GlassDialogCard(modifier = Modifier.fillMaxWidth()) {
                Text("改提取码", color = TEXT_MAIN, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Field(text, { text = it }, "4–8 位，留空表示不要", Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Text("改完旧链接继续有效，但对方要重新输新提取码。", color = TEXT_SUB, fontSize = 11.sp)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("取消", modifier = Modifier.weight(1f)) { codeTarget = null }
                    Btn("保存", modifier = Modifier.weight(1f), primary = true) {
                        val c = text.trim()
                        if (c.isNotEmpty() && c.length !in 4..8) {
                            msg = "提取码请填 4–8 位" to WARN
                        } else {
                            item.code = c
                            LinkHub.persist()
                            msg = (if (c.isEmpty()) "已取消提取码" else "提取码已改为 $c") to MINT
                            codeTarget = null
                            tick++
                        }
                    }
                }
            }
        }
    }

    qrTarget?.let { item ->
        val openRows = (addrMap[item.token] ?: emptyList()).filter { item.open(it.channel) }
        val url = (openRows.firstOrNull { probes[it.url]?.ok == true }
            ?: openRows.firstOrNull { it.tag.endsWith("出口") }
            ?: openRows.firstOrNull())?.url
        Dialog(onDismissRequest = { qrTarget = null }) {
            DialogBlur()
            GlassDialogCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "扫码下载 · ${item.name}", color = TEXT_MAIN,
                    fontSize = 17.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(12.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    if (url == null) {
                        Text("现在没有可用的地址（启动服务或打开某一路再试）", color = WARN, fontSize = 12.sp)
                    } else {
                        val bmp = remember(url) { qrBitmap(url, 520) }
                        bmp?.let {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White)
                                    .padding(10.dp)
                            ) {
                                Image(
                                    it.asImageBitmap(),
                                    contentDescription = "二维码",
                                    modifier = Modifier.size(220.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        SelectionContainer {
                            Text(url, color = CYAN, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Btn("关闭", modifier = Modifier.fillMaxWidth(), primary = true) { qrTarget = null }
            }
        }
    }

    delTarget?.let { item ->
        Dialog(onDismissRequest = { delTarget = null }) {
            DialogBlur()
            GlassDialogCard(modifier = Modifier.fillMaxWidth()) {
                Text("删除直链", color = TEXT_MAIN, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("删除后「${item.name}」这条链接立即失效，确定？", color = TEXT_SUB, fontSize = 13.sp)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("取消", modifier = Modifier.weight(1f)) { delTarget = null }
                    Btn("删除", modifier = Modifier.weight(1f), primary = true) {
                        LinkHub.server?.remove(item)
                        LinkHub.persist()
                        delTarget = null
                        msg = "已删除" to TEXT_SUB
                        tick++
                    }
                }
            }
        }
    }
}

@Composable
private fun DlPanel(records: List<DlRecord>, onClear: () -> Unit) {
    var expand by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (isDark) Color.White.copy(alpha = 0.05f) else Color(0xFF0A1A2E).copy(alpha = 0.04f))
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("下载记录", color = TEXT_MAIN, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(6.dp))
            Text(
                if (records.isEmpty()) "还没有人下载" else "${records.size} 次",
                color = if (records.isEmpty()) TEXT_SUB else MINT,
                fontSize = 11.sp
            )
            Spacer(Modifier.weight(1f))
            if (records.isNotEmpty()) {
                Text("清空", color = WARN, fontSize = 11.sp, modifier = Modifier.clickable { onClear() })
            }
        }
        if (records.isNotEmpty()) {
            val shown = if (expand) records.take(30) else records.take(3)
            Spacer(Modifier.height(6.dp))
            shown.forEach { r ->
                Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        timeText(r.at).takeLast(11),
                        color = TEXT_SUB, fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.width(84.dp)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            deviceOf(r.ua) + if (r.kind == "打包") " · 打包" else "",
                            color = TEXT_MAIN, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            r.ip + "　" + sizeText(r.bytes) + if (r.partial) "　分片" else "",
                            color = TEXT_SUB, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (records.size > 3) {
                Text(
                    if (expand) "收起" else "展开全部 ${records.size} 条",
                    color = CYAN, fontSize = 11.sp,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .clickable { expand = !expand }
                )
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(label, color = TEXT_SUB, fontSize = 12.sp, modifier = Modifier.width(96.dp))
        Text(value, color = TEXT_MAIN, fontSize = 12.sp)
    }
}

@Composable
private fun LinkCard(
    item: LinkItem,
    rows: List<LinkUrl>,
    probes: Map<String, ProbeUi>,
    records: List<DlRecord>,
    onClearRecords: () -> Unit,
    onCopy: (String) -> Unit,
    onToggleChannel: (Channel, Boolean) -> Unit,
    onChangeTtl: () -> Unit,
    onToggleEnabled: () -> Unit,
    onChangeCode: () -> Unit,
    onQr: () -> Unit,
    onDelete: () -> Unit
) {
    GlassCard(padding = 14) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (if (item.isDir) "📁 " else "📄 ") + item.name,
                    color = TEXT_MAIN, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    item.stateText,
                    color = if (item.alive) MINT else WARN,
                    fontSize = 11.sp
                )
            }
            Spacer(Modifier.height(4.dp))
            Tag(
                (if (item.isDir) "文件夹" else "文件 · ${sizeText(item.target.length())}") +
                    "　｜　提取码 ${if (item.code.isEmpty()) "无" else item.code}" +
                    "　｜　" + if (item.expireAt == 0L) "永久有效" else "到 ${timeText(item.expireAt)}"
            )
            Spacer(Modifier.height(8.dp))

            rows.forEach { lu ->
                val on = item.open(lu.channel)
                val pr = probes[lu.url]
                val stColor = when {
                    !on -> TEXT_SUB.copy(alpha = 0.55f)
                    pr?.ok == true -> MINT
                    pr?.ok == false -> WARN
                    else -> TEXT_SUB
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            lu.tag,
                            color = if (on) TEXT_SUB else WARN, fontSize = 11.sp, modifier = Modifier.width(96.dp)
                        )
                        Pill(if (on) "开" else "关", on) { onToggleChannel(lu.channel, !on) }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            shortUrl(lu.url),
                            color = when {
                                !on -> TEXT_SUB.copy(alpha = 0.55f)
                                pr?.ok == true -> MINT
                                pr?.ok == false -> WARN
                                else -> CYAN
                            },
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = on) { onCopy(lu.url) }
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "复制",
                            color = if (on) VIOLET else TEXT_SUB.copy(alpha = 0.4f),
                            fontSize = 11.sp,
                            modifier = Modifier.clickable(enabled = on) { onCopy(lu.url) }
                        )
                    }
                    // 可达性：绿点=可达，红点=不可达（附原因）
                    Row(
                        Modifier.padding(start = 138.dp, top = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(stColor)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            when {
                                !on -> "这一路已关，外面访问会被拒"
                                pr == null -> "检测中…"
                                else -> pr.note
                            },
                            color = stColor,
                            fontSize = 10.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            DlPanel(records = records, onClear = onClearRecords)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Btn("改有效期", small = true) { onChangeTtl() }
                Spacer(Modifier.width(8.dp))
                Btn(if (item.enabled) "关闭" else "重新开启", small = true) { onToggleEnabled() }
                Spacer(Modifier.width(8.dp))
                Btn("改提取码", small = true) { onChangeCode() }
                Spacer(Modifier.width(8.dp))
                Btn("二维码", small = true) { onQr() }
                Spacer(Modifier.width(8.dp))
                Btn("复制分享", small = true) {
                    val sb = StringBuilder()
                    sb.append("文件盒子分享：").append(item.name).append('\n')
                    if (item.code.isNotEmpty()) sb.append("提取码：").append(item.code).append('\n')
                    if (item.expireAt > 0) sb.append("有效期至：").append(timeText(item.expireAt)).append('\n')
                    val on = rows.filter { item.open(it.channel) }
                    // 只发当前探测「可达」的地址；一条都没测通就退回出口那条（再看 IPv4）
                    val good = on.filter { probes[it.url]?.ok == true }
                    val use = if (good.isNotEmpty()) good
                    else on.filter { it.tag.endsWith("出口") }.ifEmpty { on.take(1) }
                    if (use.isEmpty()) sb.append("（公网那几路都关着）\n")
                    else use.forEach { sb.append(it.tag).append("：").append(it.url).append('\n') }
                    onCopy(sb.toString().trim())
                }
                Spacer(Modifier.width(8.dp))
                Btn("删除", small = true) { onDelete() }
            }
        }
    }
}

// ---------------- 选文件 / 选文件夹 ----------------

private enum class PickMode { FILE, DIR }

@Composable
private fun FilePickerDialog(mode: PickMode, onDismiss: () -> Unit, onPick: (File) -> Unit) {
    val roots = remember {
        val list = ArrayList<File>()
        runCatching {
            val ext = Environment.getExternalStorageDirectory()
            if (ext != null && ext.exists()) list.add(ext)
            list.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
            list.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM))
            list.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES))
            list.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS))
        }
        list.filter { it.exists() }
    }
    var dir by remember { mutableStateOf(roots.firstOrNull() ?: File("/sdcard")) }
    var entries by remember { mutableStateOf(listOf<File>()) }
    var err by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(dir) {
        err = null
        entries = runCatching {
            (dir.listFiles() ?: emptyArray()).toList()
                .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.CHINA) }))
        }.getOrElse {
            err = "读不到这个目录（可能没给「所有文件访问」权限）"
            emptyList()
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        DialogBlur()
        GlassDialogCard(modifier = Modifier.fillMaxWidth().heightIn(max = 620.dp), padding = 16) {
            Column {
                Text(
                    if (mode == PickMode.FILE) "选一个文件" else "选一个文件夹",
                    color = TEXT_MAIN, fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    dir.absolutePath, color = CYAN, fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    Btn("上一级", small = true) {
                        val up = dir.parentFile
                        if (up != null) dir = up
                    }
                    Spacer(Modifier.width(8.dp))
                    roots.take(4).forEach { r ->
                        Btn(r.name.ifBlank { "/" }, small = true) { dir = r }
                        Spacer(Modifier.width(8.dp))
                    }
                    if (mode == PickMode.DIR) {
                        Btn("选此文件夹", primary = true, small = true) { onPick(dir) }
                    }
                }
                Spacer(Modifier.height(10.dp))
                err?.let {
                    Text(it, color = WARN, fontSize = 11.sp)
                    Spacer(Modifier.height(6.dp))
                }
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(entries) { f ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (f.isDirectory) dir = f
                                    else if (mode == PickMode.FILE) onPick(f)
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                (if (f.isDirectory) "📁  " else "📄  ") + f.name,
                                color = TEXT_MAIN, fontSize = 13.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row {
                    Btn("取消", small = true) { onDismiss() }
                }
            }
        }
    }
}

// ---------------- 小工具 ----------------

private fun batteryIgnoring(ctx: android.content.Context): Boolean = runCatching {
    (ctx.getSystemService(android.content.Context.POWER_SERVICE) as PowerManager)
        .isIgnoringBatteryOptimizations(ctx.packageName)
}.getOrDefault(false)

/** 自己连自己：能应答说明服务线程活着，端口也确实在收发 */
private fun pingLocal(port: Int, timeoutMs: Int = 1500): Boolean = runCatching {
    val c = URL("http://127.0.0.1:$port/ping").openConnection() as HttpURLConnection
    c.connectTimeout = timeoutMs
    c.readTimeout = timeoutMs
    try {
        c.responseCode == 200
    } finally {
        runCatching { c.disconnect() }
    }
}.getOrDefault(false)

private fun randomCode(): String = (1000 + Random.nextInt(9000)).toString()

private fun shortUrl(url: String): String =
    if (url.length <= 76) url else url.take(44) + "…" + url.takeLast(22)

private fun qrBitmap(text: String, size: Int): Bitmap? = runCatching {
    val matrix = MultiFormatWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val bmp = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    for (x in 0 until matrix.width) {
        for (y in 0 until matrix.height) {
            bmp.setPixel(x, y, if (matrix[x, y]) 0xFF0A0E18.toInt() else 0xFFFFFFFF.toInt())
        }
    }
    bmp
}.getOrNull()
