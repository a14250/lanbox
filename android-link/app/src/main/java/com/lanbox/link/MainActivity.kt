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

// ---------------- 配色 ----------------
private val BG = Color(0xFF0A0E18)
private val BG2 = Color(0xFF111A2E)
private val TEXT_MAIN = Color(0xFFEAF2FF)
private val TEXT_SUB = Color(0xFF9FB0C8)
private val CYAN = Color(0xFF22D3EE)
private val VIOLET = Color(0xFFA78BFA)
private val MINT = Color(0xFF34D399)
private val WARN = Color(0xFFF87171)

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

// ---------------- 主题化小组件 ----------------

@Composable
private fun Screen(inner: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(BG, BG2, BG)))
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        listOf(CYAN.copy(alpha = 0.10f), Color.Transparent),
                    )
                )
        )
        inner()
    }
}

@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    padding: Int = 16,
    inner: @Composable () -> Unit
) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.085f), Color.White.copy(alpha = 0.035f))
                )
            )
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(22.dp))
            .padding(padding.dp)
    ) { inner() }
}

@Composable
private fun Btn(
    text: String,
    primary: Boolean = false,
    small: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(if (small) 14.dp else 18.dp)
    Box(
        Modifier
            .clip(shape)
            .background(
                if (primary) Brush.horizontalGradient(listOf(CYAN, VIOLET))
                else Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.06f))
                )
            )
            .border(1.dp, Color.White.copy(alpha = if (primary) 0.35f else 0.14f), shape)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = if (small) 12.dp else 18.dp, vertical = if (small) 7.dp else 11.dp)
    ) {
        Text(
            text,
            color = if (primary) Color(0xFF06121F) else TEXT_MAIN,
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

@Composable
private fun Pill(text: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    Box(
        Modifier
            .clip(shape)
            .background(
                if (on) Brush.horizontalGradient(listOf(CYAN, VIOLET))
                else Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.05f))
                )
            )
            .border(1.dp, Color.White.copy(alpha = if (on) 0.35f else 0.12f), shape)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            if (on) "开" else "关",
            color = if (on) Color(0xFF06121F) else WARN,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    numeric: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = { v ->
            onChange(if (numeric) v.filter { it.isDigit() }.take(5) else v.take(8))
        },
        label = { Text(label, fontSize = 12.sp) },
        singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 15.sp, color = TEXT_MAIN),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = TEXT_MAIN,
            unfocusedTextColor = TEXT_MAIN,
            focusedBorderColor = CYAN,
            unfocusedBorderColor = Color.White.copy(alpha = 0.18f),
            focusedLabelColor = CYAN,
            unfocusedLabelColor = TEXT_SUB,
            cursorColor = CYAN,
            focusedContainerColor = Color.White.copy(alpha = 0.05f),
            unfocusedContainerColor = Color.White.copy(alpha = 0.03f),
        ),
        modifier = modifier
    )
}

// ---------------- 主界面 ----------------

@Composable
private fun App() {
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

    Screen {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // 标题
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("直链盒子", color = TEXT_MAIN, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Tag("单个文件或文件夹 · 令牌 + 提取码 + 有效期 · IPv4 / IPv6 · 自动测可达性")
                }
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (LinkHub.running) MINT else WARN)
                )
                Spacer(Modifier.width(6.dp))
                Tag(if (LinkHub.running) "运行中" else "未运行", if (LinkHub.running) MINT else WARN)
            }

            Spacer(Modifier.height(14.dp))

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
        AlertDialog(
            onDismissRequest = { ttlTarget = null },
            title = { Text("改有效期", color = TEXT_MAIN) },
            text = {
                Column {
                    Text("从此刻重新计算，改完立即生效", color = TEXT_SUB, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    TTL_NAMES.forEach { (ms, name) ->
                        Text(
                            name,
                            color = TEXT_MAIN,
                            fontSize = 15.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    item.expireAt = if (ms <= 0) 0L else System.currentTimeMillis() + ms
                                    if (!item.enabled) item.enabled = true
                                    LinkHub.persist()
                                    ttlTarget = null
                                    msg = "有效期已改为 $name" to MINT
                                    tick++
                                }
                                .padding(vertical = 12.dp)
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { ttlTarget = null }) { Text("取消", color = TEXT_SUB) } },
            containerColor = Color(0xFF141B2C),
        )
    }

    codeTarget?.let { item ->
        var text by remember { mutableStateOf(item.code) }
        AlertDialog(
            onDismissRequest = { codeTarget = null },
            title = { Text("改提取码", color = TEXT_MAIN) },
            text = {
                Column {
                    Field(text, { text = it }, "4–8 位，留空表示不要", Modifier.fillMaxWidth())
                    Text("改完旧链接继续有效，但对方要重新输新提取码。", color = TEXT_SUB, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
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
                }) { Text("保存", color = CYAN) }
            },
            dismissButton = { TextButton(onClick = { codeTarget = null }) { Text("取消", color = TEXT_SUB) } },
            containerColor = Color(0xFF141B2C),
        )
    }

    qrTarget?.let { item ->
        val openRows = (addrMap[item.token] ?: emptyList()).filter { item.open(it.channel) }
        val url = (openRows.firstOrNull { probes[it.url]?.ok == true }
            ?: openRows.firstOrNull { it.tag.endsWith("出口") }
            ?: openRows.firstOrNull())?.url
        AlertDialog(
            onDismissRequest = { qrTarget = null },
            title = { Text("扫码下载 · ${item.name}", color = TEXT_MAIN, fontSize = 16.sp) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (url == null) {
                        Text("现在没有可用的地址（启动服务或打开某一路再试）", color = WARN, fontSize = 12.sp)
                    } else {
                        val bmp = remember(url) { qrBitmap(url, 520) }
                        bmp?.let {
                            Image(
                                it.asImageBitmap(),
                                contentDescription = "二维码",
                                modifier = Modifier.size(240.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        SelectionContainer {
                            Text(url, color = CYAN, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { qrTarget = null }) { Text("关闭", color = CYAN) } },
            containerColor = Color(0xFF141B2C),
        )
    }

    delTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { delTarget = null },
            title = { Text("删除直链", color = TEXT_MAIN) },
            text = { Text("删除后「${item.name}」这条链接立即失效，确定？", color = TEXT_SUB, fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    LinkHub.server?.remove(item)
                    LinkHub.persist()
                    delTarget = null
                    msg = "已删除" to TEXT_SUB
                    tick++
                }) { Text("删除", color = WARN) }
            },
            dismissButton = { TextButton(onClick = { delTarget = null }) { Text("取消", color = TEXT_SUB) } },
            containerColor = Color(0xFF141B2C),
        )
    }
}

@Composable
private fun DlPanel(records: List<DlRecord>, onClear: () -> Unit) {
    var expand by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.04f))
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
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF16203A), Color(0xFF0D1424))))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(22.dp))
                .padding(16.dp)
        ) {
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
