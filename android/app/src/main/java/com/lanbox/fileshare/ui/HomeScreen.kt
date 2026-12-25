package com.lanbox.fileshare.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.lanbox.fileshare.data.ServerConfig
import com.lanbox.fileshare.data.ServerStore
import com.lanbox.fileshare.data.DirPerm
import com.lanbox.fileshare.data.ShareAccount
import com.lanbox.fileshare.data.SharePrefs
import com.lanbox.fileshare.data.ShareSetup
import com.lanbox.fileshare.data.Perms
import com.lanbox.fileshare.data.UserPerm
import com.lanbox.fileshare.fsserver.FtpServerService
import com.lanbox.fileshare.net.Discovery
import com.lanbox.fileshare.util.ShareLink
import java.io.File
import java.util.UUID

@Composable
fun HomeScreen(store: ServerStore, onOpen: (Page) -> Unit) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var servers by remember { mutableStateOf(store.list()) }
    var showAdd by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<ServerConfig?>(null) }
    var deleteTarget by remember { mutableStateOf<ServerConfig?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var prefill by remember { mutableStateOf<ServerConfig?>(null) }

    val backdrop = rememberLanGlassBackdrop()
    Box(Modifier.fillMaxSize()) {
        // ---------- 内容层：滚动内容画在底图上，供顶栏玻璃采样 ----------
        Box(Modifier.fillMaxSize().lanBoxSource(backdrop)) {
            LiquidBackground {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 16.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Spacer(Modifier.height(142.dp))   // 给悬浮玻璃顶栏让位

                    when (tab) {
                0 -> {
                    // 进入该页时从存储重新读，避免新增/删除后不刷新
                    LaunchedEffect(tab) { if (tab == 0) servers = store.list() }
                    if (servers.isEmpty()) {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Text("还没有服务器", color = GlassText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "点下面的「添加服务器」，填上 NAS、电脑或路由器的地址即可。\n" +
                                    "· FTP / FTPS 默认端口 21\n" +
                                    "· SMB 默认端口 445，路径填共享名，如 share 或 D",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                    servers.forEach { server ->
                        Spacer(Modifier.height(10.dp))
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpen(Page.Browse(server)) }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(server.name, color = GlassText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.height(3.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "${server.typeLabel} · ${server.address}" +
                                                if (server.path.isNotBlank()) " · ${server.path}" else "",
                                            color = TextSecondary,
                                            fontSize = 11.sp
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        CopyChip("复制") { copyToClipboard(context, server.address) }
                                    }
                                    if (server.user.isNotBlank()) {
                                        Text("账号 ${server.user} · 密码已加密保存", color = TextSecondary, fontSize = 10.sp)
                                    }
                                }
                                Text(
                                    text = if (server.type == "smb") "SMB" else if (server.type == "ftps") "FTPS" else "FTP",
                                    color = if (server.type == "smb") AccentMint else AccentCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "修改",
                                    color = AccentCyan,
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .padding(4.dp)
                                        .clickable { editTarget = server }
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "✕",
                                    color = WarnRed,
                                    fontSize = 13.sp,
                                    modifier = Modifier
                                        .padding(4.dp)
                                        .clickable { deleteTarget = server }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton("⌨ 手动输入", Modifier.weight(1f), primary = true) {
                            prefill = null
                            showAdd = true
                        }
                        GlassButton("⛶ 扫码添加", Modifier.weight(1f)) { scanning = true }
                    }
                    Spacer(Modifier.height(10.dp))
                    NearbyDevices { peer ->
                        store.add(
                            ServerConfig(
                                id = UUID.randomUUID().toString(),
                                name = peer.name,
                                type = if (peer.tls) "ftps" else "ftp",
                                host = peer.host,
                                port = peer.port,
                                user = "",
                                password = ""
                            )
                        )
                        servers = store.list()
                        Toast.makeText(context, "已添加 ${peer.name}", Toast.LENGTH_SHORT).show()
                    }
                }

                1 -> SharePanel(context)
                else -> TransferPanel()
            }
            Spacer(Modifier.height(26.dp))
                }
            }
        }

        // ---------- 浮层：液态玻璃顶栏（品牌角标 + 标题 + 分段标签） ----------
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            GlassSurface(
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(30.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(
                                    Brush.linearGradient(
                                        if (isDarkGlass) listOf(Color(0xFF6FE3FF), Color(0xFF9B8BFF))
                                        else listOf(Color(0xFF2E9BE0), Color(0xFF6C6BF2))
                                    )
                                )
                                .border(1.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(11.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "盒",
                                color = if (isDarkGlass) Color(0xFF04101F) else Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("文件盒子", color = GlassText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "FTP · FTPS · SMB 一体客户端 + 本机共享",
                                color = TextSecondary, fontSize = 10.sp, maxLines = 1
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    GlassTabBar(
                        tabs = listOf("🗄 服务器", "📡 我的共享", "⇅ 传输"),
                        selected = tab,
                        onSelect = { tab = it }
                    )
                }
            }
        }
    }

    if (showAdd) {
        ServerDialog(
            initial = prefill,
            title = if (prefill == null) "添加服务器" else "确认连接信息",
            onDismiss = { showAdd = false; prefill = null },
            onSave = { cfg ->
                store.add(if (prefill != null) cfg.copy(id = UUID.randomUUID().toString()) else cfg)
                servers = store.list()
                showAdd = false
                prefill = null
            }
        )
    }

    if (scanning) {
        ScanScreen(
            onClose = { scanning = false },
            onScanned = { raw ->
                val parsed = ShareLink.parse(raw)
                if (parsed == null) {
                    Toast.makeText(context, "这个码不是文件盒子的连接码", Toast.LENGTH_SHORT).show()
                    false   // 继续扫下一帧
                } else {
                    scanning = false
                    prefill = ServerConfig(
                        id = UUID.randomUUID().toString(),
                        name = parsed.name,
                        type = parsed.type,
                        host = parsed.host,
                        port = parsed.port,
                        user = parsed.user,
                        password = parsed.password
                    )
                    showAdd = true
                    true
                }
            }
        )
    }

    editTarget?.let { old ->
        ServerDialog(
            initial = old,
            onDismiss = { editTarget = null },
            onSave = { cfg ->
                store.update(cfg)
                servers = store.list()
                editTarget = null
                Toast.makeText(context, "已保存修改：${cfg.name}", Toast.LENGTH_SHORT).show()
            }
        )
    }

    deleteTarget?.let { server ->
        Dialog(onDismissRequest = { deleteTarget = null }) {
            DialogBlur()
            GlassDialogCard(modifier = Modifier.widthIn(max = 460.dp)) {
                Text("删除服务器？", color = GlassText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("${server.name}（${server.address}）的配置和密码会一并清除。", color = TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton("取消", Modifier.weight(1f)) { deleteTarget = null }
                    GlassButton("删除", Modifier.weight(1f), primary = true) {
                        store.remove(server.id)
                        servers = store.list()
                        deleteTarget = null
                    }
                }
            }
        }
    }
}

@Composable
private fun SharePanel(context: Context) {
    val prefs = remember { SharePrefs(context) }
    var setup by remember { mutableStateOf(prefs.load()) }
    var accounts by remember { mutableStateOf(setup.accounts) }
    var port by remember { mutableStateOf(setup.port.toString()) }
    var tls by remember { mutableStateOf(setup.tls) }
    var root by remember { mutableStateOf(setup.root) }
    var notice by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<ShareAccount?>(null) }
    var addingUser by remember { mutableStateOf(false) }
    var showDirPicker by remember { mutableStateOf(false) }
    var webPort by remember { mutableStateOf(setup.webPort.toString()) }
    var speed by remember { mutableStateOf(setup.speedKBps.toString()) }
    var perms by remember { mutableStateOf(setup.perms) }
    var editingPerm by remember { mutableStateOf<DirPerm?>(null) }
    var permDialog by remember { mutableStateOf(false) }

    val info = FtpServerService.runningInfo   // Compose 可观察，启动/停止立即刷新

    // 在线连接：每 1.5 秒读一次内置服务端的会话表
    var onlineUsers by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(info != null) {
        while (info != null) {
            val srv = FtpServerService.serverRef
            onlineUsers = if (srv == null) emptyList() else srv.online.map { "${it.user}·${it.ip}·${it.action}" }
            kotlinx.coroutines.delay(1500)
        }
        onlineUsers = emptyList()
    }

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun persist() {
        val cfg = ShareSetup(
            port = port.toIntOrNull() ?: 2121,
            webPort = webPort.toIntOrNull() ?: 8080,
            tls = tls,
            root = root,
            accounts = accounts,
            speedKBps = speed.toIntOrNull() ?: 0,
            perms = perms
        )
        setup = cfg
        prefs.save(cfg)
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text("本机共享", color = GlassText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            "把这台手机的文件以 ${if (tls) "FTPS（加密）" else "FTP"} 共享给同一 WiFi 下的电脑 / 电视 / 其他手机。",
            color = TextSecondary,
            fontSize = 11.sp
        )
        Spacer(Modifier.height(12.dp))

        if (info != null) {
            GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                Text("运行中", color = AccentMint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${if (info.tls) "ftps" else "ftp"}://${info.ip}:${info.port}",
                        color = GlassText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.width(8.dp))
                    CopyChip("复制") { copyToClipboard(context, "${if (info.tls) "ftps" else "ftp"}://${info.ip}:${info.port}") }
                }
                Text("账号 ${info.users.joinToString("、")}", color = TextSecondary, fontSize = 10.sp)
                Text("目录 ${info.root}", color = TextSecondary, fontSize = 10.sp)
                Spacer(Modifier.height(6.dp))
                Text("在线连接 ${onlineUsers.size}", color = GlassText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (onlineUsers.isEmpty()) {
                    Text("暂时没有设备连接", color = TextSecondary, fontSize = 10.sp)
                } else {
                    onlineUsers.take(4).forEach { line ->
                        val parts = line.split("·")
                        Text(
                            "${parts.getOrElse(0) { "-" }}  ·  ${parts.getOrElse(1) { "-" }}  ·  ${parts.getOrElse(2) { "" }}",
                            color = AccentCyan, fontSize = 10.sp
                        )
                    }
                    if (onlineUsers.size > 4) {
                        Text("… 还有 ${onlineUsers.size - 4} 个", color = TextSecondary, fontSize = 10.sp)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "手机 / 另一台电脑：用「文件盒子」App 填上面的地址即可。\n" +
                        (if (info.tls) "Windows 资源管理器只认明文 FTP，要用它访问请先停掉共享、关闭「加密传输」再启动。\n"
                        else "Windows 资源管理器地址栏输入 ftp://${info.ip}:${info.port} 即可。\n") +
                        "浏览器直接打开 http://${info.ip}:${info.webPort} 就能上传下载，不用装 App。",
                    color = TextSecondary, fontSize = 10.sp
                )
            }
            Spacer(Modifier.height(10.dp))
            QrCard(setup = ShareSetup(
                port = info.port, webPort = info.webPort, tls = info.tls,
                root = info.root, accounts = accounts, speedKBps = 0, perms = perms
            ), info = info) { copyToClipboard(context, it) }
            Spacer(Modifier.height(10.dp))
            GlassButton("停止共享", Modifier.fillMaxWidth()) {
                FtpServerService.stop(context)
                notice = "已停止"
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassTextField(
                    value = port,
                    onValueChange = { port = it.filter { c -> c.isDigit() }.take(5) },
                    modifier = Modifier.weight(1f),
                    label = "FTP 端口", placeholder = "2121"
                )
                GlassTextField(
                    value = webPort,
                    onValueChange = { webPort = it.filter { c -> c.isDigit() }.take(5) },
                    modifier = Modifier.weight(1f),
                    label = "网页端口", placeholder = "8080"
                )
            }
            Spacer(Modifier.height(10.dp))

            Text("共享目录", color = TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                root.ifBlank { "未设置（默认用应用私有目录）" },
                color = GlassText, fontSize = 11.sp
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassButton("选择目录", Modifier.weight(1f)) { showDirPicker = true }
                GlassButton("清除", Modifier.weight(0.6f)) { root = "" }
            }
            if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "提示：共享手机公共目录（Download、DCIM 等）需要「所有文件访问」权限，点下面按钮去开启。",
                    color = WarnRed, fontSize = 10.sp
                )
                Spacer(Modifier.height(4.dp))
                GlassButton("去开启所有文件访问权限", Modifier.fillMaxWidth()) {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:" + context.packageName)
                            )
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "登录账号", color = TextSecondary, fontSize = 11.sp,
                    modifier = Modifier.weight(1f)
                )
                GlassButton("＋ 添加账号", primary = false, compact = true) { addingUser = true }
            }
            Spacer(Modifier.height(6.dp))
            accounts.forEach { acc ->
                val permText = if (acc.isAdmin) "全部权限" else buildList {
                    if (acc.perm.download) add("下载")
                    if (acc.perm.upload) add("上传")
                    if (acc.perm.delete) add("删除")
                    if (acc.perm.modify) add("改名")
                }.joinToString(" · ").ifEmpty { "无权限" }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "${acc.user}  ·  ${mask(acc.password)}",
                            color = GlassText, fontSize = 12.5.sp, maxLines = 1
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "${if (acc.isAdmin) "管理员" else "普通账号"} · $permText",
                            color = if (acc.isAdmin) AccentCyan else TextSecondary,
                            fontSize = 10.sp, maxLines = 1
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassButton("修改", primary = false, compact = true) { editing = acc }
                        GlassButton("删除", primary = false, compact = true) {
                            if (accounts.size <= 1) {
                                notice = "至少保留一个账号"
                            } else {
                                accounts = accounts.filter { it != acc }
                                persist()
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("加密传输（FTPS）", color = GlassText, fontSize = 13.sp)
                    Text("自签证书；手机「文件盒子」可用，Windows 资源管理器连不上，用资源管理器请关闭", color = TextSecondary, fontSize = 10.sp)
                }
                Switch(
                    checked = tls,
                    onCheckedChange = { tls = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = AccentCyan,
                        checkedTrackColor = Color(0x556FE3FF),
                        uncheckedThumbColor = Color(0xFFB9C4DA),
                        uncheckedTrackColor = Color(0x33FFFFFF)
                    )
                )
            }
            Spacer(Modifier.height(12.dp))
            GlassTextField(
                value = speed,
                onValueChange = { speed = it.filter { c -> c.isDigit() }.take(5) },
                label = "限速（KB/s，0 = 不限）", placeholder = "0"
            )
            Spacer(Modifier.height(12.dp))
            PermissionSection(
                perms = perms,
                enabled = true,
                onEdit = { rule -> editingPerm = rule; permDialog = true },
                onRemove = { rule ->
                    perms = perms.filter { it != rule }
                    persist()
                }
            )
            Spacer(Modifier.height(12.dp))
            GlassButton("启动共享", Modifier.fillMaxWidth(), primary = true) {
                val bad = accounts.firstOrNull { it.password.length < 4 }
                if (bad != null) {
                    notice = "账号 ${bad.user} 的密码至少 4 位"
                    return@GlassButton
                }
                persist()
                if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
                FtpServerService.start(context)
                notice = "已启动，通知栏可查看地址"
            }
        }

        if (notice.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(notice, color = AccentCyan, fontSize = 11.sp)
        }
    }

    Spacer(Modifier.height(12.dp))
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text("安全说明", color = GlassText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            "· 共享只在局域网内可达，不会暴露到公网\n" +
                "· 必须密码登录，错误 3 次自动断开\n" +
                "· 共享目录之外的文件无法被访问（路径做了逃逸校验）\n" +
                "· 开启 FTPS 后控制通道与数据通道都走 TLS 加密\n" +
                "· 连接配置与共享账号用 AES-256（Android Keystore）加密保存",
            color = TextSecondary,
            fontSize = 11.sp
        )
    }

    if (addingUser || editing != null) {
        AccountDialog(
            initial = editing,
            onDismiss = { addingUser = false; editing = null },
            onSave = { acc ->
                accounts = if (editing == null) {
                    if (accounts.any { it.user == acc.user }) accounts
                    else accounts + acc
                } else {
                    accounts.map { if (it.user == (editing?.user ?: acc.user)) acc else it }
                        .let { list ->
                            // 改名时去掉重名
                            list.distinctBy { it.user }
                        }
                }
                persist()
                addingUser = false
                editing = null
                notice = "账号已保存，重启共享后生效"
            }
        )
    }

    if (permDialog) {
        DirPermDialog(
            initial = editingPerm,
            root = root,
            onDismiss = { permDialog = false; editingPerm = null },
            onSave = { rule ->
                perms = if (editingPerm == null) {
                    perms.filter { it.path != rule.path } + rule
                } else {
                    perms.map { if (it == editingPerm) rule else it }
                }
                persist()
                permDialog = false
                editingPerm = null
                notice = "权限已保存，重启共享后生效"
            }
        )
    }

    if (showDirPicker) {
        DirectoryPickerDialog(
            start = root.ifBlank {
                (Environment.getExternalStorageDirectory() ?: File("/sdcard")).absolutePath
            },
            onDismiss = { showDirPicker = false },
            onPick = {
                root = it
                showDirPicker = false
                persist()
                notice = "已选择共享目录"
            }
        )
    }
}

@Composable
private fun AccountDialog(initial: ShareAccount?, onDismiss: () -> Unit, onSave: (ShareAccount) -> Unit) {
    var user by remember { mutableStateOf(initial?.user ?: "") }
    var pass by remember { mutableStateOf(initial?.password ?: "") }
    var admin by remember { mutableStateOf(initial?.isAdmin ?: false) }
    var canDownload by remember { mutableStateOf(initial?.perm?.download ?: true) }
    var canUpload by remember { mutableStateOf(initial?.perm?.upload ?: false) }
    var canDelete by remember { mutableStateOf(initial?.perm?.delete ?: false) }
    var canModify by remember { mutableStateOf(initial?.perm?.modify ?: false) }

    Dialog(onDismissRequest = onDismiss) {
        DialogBlur()
        GlassDialogCard(modifier = Modifier.widthIn(max = 460.dp)) {
            Text(if (initial == null) "添加账号" else "修改账号", color = GlassText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            GlassTextField(user, { user = it }, label = "用户名", placeholder = "user2")
            Spacer(Modifier.height(10.dp))
            GlassTextField(pass, { pass = it }, label = "密码（至少 4 位）", secret = true)
            Spacer(Modifier.height(10.dp))
            AccountSwitch(
                "管理员", "拥有全部权限，不受目录规则限制",
                admin
            ) { admin = it; if (it) {
                canDownload = true; canUpload = true; canDelete = true; canModify = true
            } }
            AccountSwitch("允许下载", "能把文件拉走", canDownload, enabled = !admin) { canDownload = it }
            AccountSwitch("允许上传", "能往共享目录里放文件", canUpload, enabled = !admin) { canUpload = it }
            AccountSwitch("允许删除", "能删文件 / 删目录", canDelete, enabled = !admin) { canDelete = it }
            AccountSwitch("允许改名", "能重命名文件 / 目录", canModify, enabled = !admin) { canModify = it }
            Spacer(Modifier.height(4.dp))
            Text("普通账号默认只有下载，其余权限在这里逐项打开。", color = TextSecondary, fontSize = 10.sp)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton("取消", Modifier.weight(1f)) { onDismiss() }
                GlassButton(
                    "保存", Modifier.weight(1f), primary = true,
                    enabled = user.isNotBlank() && pass.length >= 4
                ) {
                    onSave(
                        ShareAccount(
                            user = user.trim(),
                            password = pass,
                            role = if (admin) Perms.ROLE_ADMIN else Perms.ROLE_USER,
                            perm = if (admin) UserPerm.ADMIN
                            else UserPerm(canDownload, canUpload, canDelete, canModify)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountSwitch(
    title: String,
    hint: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) GlassText else TextSecondary, fontSize = 12.5.sp)
            Text(hint, color = TextSecondary, fontSize = 10.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AccentCyan,
                checkedTrackColor = Color(0x556FE3FF),
                uncheckedThumbColor = Color(0xFFB9C4DA),
                uncheckedTrackColor = Color(0x33FFFFFF)
            )
        )
    }
}

/** 简单的目录选择：本地文件系统逐级浏览 */
@Composable
fun DirectoryPickerDialog(start: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var current by remember { mutableStateOf(File(start).let { if (it.isDirectory) it else File("/sdcard") }) }
    val children = remember(current) {
        (current.listFiles() ?: emptyArray())
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedBy { it.name.lowercase() }
            .take(500)
    }

    Dialog(onDismissRequest = onDismiss) {
        DialogBlur()
        GlassDialogCard(modifier = Modifier.widthIn(max = 460.dp)) {
            Text("选择共享目录", color = GlassText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(current.absolutePath, color = TextSecondary, fontSize = 10.sp)
            Spacer(Modifier.height(10.dp))
            Column(Modifier.height(320.dp).verticalScroll(rememberScrollState())) {
                Row(
                    Modifier.fillMaxWidth().clickable {
                        val p = current.parentFile
                        if (p != null && current.absolutePath != "/") current = p
                    }.padding(vertical = 8.dp)
                ) {
                    Text("⬆ 上级目录", color = AccentCyan, fontSize = 12.sp)
                }
                if (children.isEmpty()) {
                    Text("这个目录下没有子目录", color = TextSecondary, fontSize = 11.sp)
                }
                children.forEach { d ->
                    Row(
                        Modifier.fillMaxWidth().clickable { current = d }.padding(vertical = 8.dp)
                    ) {
                        Text("📁 ${d.name}", color = GlassText, fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton("取消", Modifier.weight(1f)) { onDismiss() }
                GlassButton("用这个目录", Modifier.weight(1.2f), primary = true) { onPick(current.absolutePath) }
            }
        }
    }
}

private fun mask(p: String): String = if (p.length <= 2) "••" else p.first() + "•".repeat(p.length - 1)

@Composable
private fun ServerDialog(
    onDismiss: () -> Unit,
    onSave: (ServerConfig) -> Unit,
    initial: ServerConfig? = null,
    title: String = if (initial == null) "添加服务器" else "修改服务器"
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var type by remember { mutableStateOf(initial?.type ?: "ftp") }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var port by remember { mutableStateOf((initial?.port ?: 21).toString()) }
    var user by remember { mutableStateOf(initial?.user ?: "") }
    var pass by remember { mutableStateOf(initial?.password ?: "") }
    var path by remember { mutableStateOf(initial?.path ?: "") }
    var selfSigned by remember { mutableStateOf(initial?.allowSelfSigned ?: true) }

    Dialog(onDismissRequest = onDismiss) {
        DialogBlur()
        GlassDialogCard(modifier = Modifier.widthIn(max = 460.dp)) {
            Text(title, color = GlassText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            GlassTextField(value = name, onValueChange = { name = it }, label = "名称", placeholder = "家里的 NAS")
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TagChip("FTP", type == "ftp") { type = "ftp"; port = "21" }
                TagChip("FTPS", type == "ftps") { type = "ftps"; port = "21" }
                TagChip("SMB", type == "smb") { type = "smb"; port = "445" }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTextField(host, { host = it }, Modifier.weight(2f), label = "地址", placeholder = "192.168.1.10")
                GlassTextField(port, { port = it.filter { c -> c.isDigit() }.take(5) }, Modifier.weight(1f), label = "端口")
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTextField(user, { user = it }, Modifier.weight(1f), label = "用户名")
                GlassTextField(pass, { pass = it }, Modifier.weight(1f), label = "密码", secret = true)
            }
            Spacer(Modifier.height(8.dp))
            GlassTextField(
                value = path,
                onValueChange = { path = it },
                label = if (type == "smb") "共享名 / 子目录" else "起始目录（可选）",
                placeholder = if (type == "smb") "share 或 share/照片" else "/"
            )
            if (type == "ftps") {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("允许自签证书", color = TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = selfSigned,
                        onCheckedChange = { selfSigned = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = AccentCyan,
                            checkedTrackColor = Color(0x556FE3FF),
                            uncheckedThumbColor = Color(0xFFB9C4DA)
                        )
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            GlassButton(
                "保存",
                Modifier.fillMaxWidth(),
                primary = true,
                enabled = name.isNotBlank() && host.isNotBlank()
            ) {
                onSave(
                    ServerConfig(
                        id = initial?.id ?: UUID.randomUUID().toString(),
                        name = name.trim(),
                        type = type,
                        host = host.trim(),
                        port = port.toIntOrNull() ?: if (type == "smb") 445 else 21,
                        user = user,
                        password = pass,
                        path = path.trim(),
                        allowSelfSigned = selfSigned,
                        readOnly = initial?.readOnly ?: false
                    )
                )
            }
            Spacer(Modifier.height(8.dp))
            GlassButton("取消", Modifier.fillMaxWidth()) { onDismiss() }
        }
    }
}

private fun randomPass(): String {
    val chars = "abcdefghijkmnpqrstuvwxyz23456789"
    return (1..8).map { chars.random() }.joinToString("")
}


/** 小号「复制」文字按钮：点一下写入剪贴板并弹提示 */
@Composable
fun CopyChip(text: String = "复制", modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(
        text, color = AccentCyan, fontSize = 10.5.sp,
        modifier = modifier.clickable { onClick() }.padding(vertical = 2.dp, horizontal = 2.dp)
    )
}

/** 复制到系统剪贴板，并 Toast 告知复制的内容 */
fun copyToClipboard(context: Context, content: String) {
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("文件盒子", content))
    }
    Toast.makeText(context, "已复制：$content", Toast.LENGTH_SHORT).show()
}
