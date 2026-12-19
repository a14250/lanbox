package com.lanbox.fileshare.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.lanbox.fileshare.data.DirPerm
import com.lanbox.fileshare.data.ShareSetup
import com.lanbox.fileshare.fsserver.FtpServerService
import com.lanbox.fileshare.net.Discovery
import com.lanbox.fileshare.util.Qr
import com.lanbox.fileshare.util.ShareLink
import kotlinx.coroutines.launch

/**
 * 共享页的二维码卡：可切换「网页访问 / App 连接」，默认收起，点「显示二维码」才出现。
 * 网页访问这条就是热点场景——另一台手机连上热点，浏览器直接打开。
 */
@Composable
fun QrCard(
    setup: ShareSetup,
    info: FtpServerService.RunningInfo?,
    onCopy: (String) -> Unit
) {
    var shown by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(0) }   // 0 网页访问，1 App 连接
    var withPwd by remember { mutableStateOf(false) }
    // 默认用普通账号出码：管理员账号不该出现在码里
    val linkAccount = setup.accounts.firstOrNull { !it.isAdmin } ?: setup.accounts.firstOrNull()

    val ip = info?.ip ?: "127.0.0.1"
    val webPort = info?.webPort ?: setup.webPort
    val webUrl = "http://$ip:$webPort"
    val appLink = ShareLink.build(
        type = if (setup.tls) "ftps" else "ftp",
        host = ip,
        port = info?.port ?: setup.port,
        user = linkAccount?.user ?: "lanbox",
        name = "手机共享",
        webPort = webPort,
        password = if (withPwd) (linkAccount?.password ?: "") else ""
    )
    val content = if (mode == 0) webUrl else appLink

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("二维码", color = GlassText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (mode == 0) "另一台设备扫码后用浏览器打开，不用装 App" else "用「文件盒子」扫码直接添加这台设备",
                    color = TextSecondary, fontSize = 10.5.sp
                )
            }
            GlassButton(if (shown) "隐藏" else "显示", primary = false) { shown = !shown }
        }

        if (info == null) {
            Spacer(Modifier.height(6.dp))
            Text("先启动共享，二维码里才会带上真实地址", color = TextSecondary, fontSize = 10.5.sp)
            return@GlassCard
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TagChip("网页访问", selected = mode == 0) { mode = 0 }
            TagChip("App 连接", selected = mode == 1) { mode = 1 }
            Spacer(Modifier.width(2.dp))
            GlassButton("复制", primary = false) { onCopy(content) }
        }

        if (mode == 1) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("带上账号密码（普通账号）", color = GlassText, fontSize = 12.sp)
                    Text("勾了别人扫完可直接连，不用再手填密码", color = TextSecondary, fontSize = 10.sp)
                }
                Switch(
                    checked = withPwd,
                    onCheckedChange = { withPwd = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = AccentCyan,
                        checkedTrackColor = Color(0x556FE3FF),
                        uncheckedThumbColor = Color(0xFFB9C4DA),
                        uncheckedTrackColor = Color(0x33FFFFFF)
                    )
                )
            }
        }

        if (!shown) {
            Spacer(Modifier.height(8.dp))
            GlassButton("显示二维码", Modifier.fillMaxWidth()) { shown = true }
            return@GlassCard
        }

        Spacer(Modifier.height(12.dp))
        val bitmap = remember(content) { runCatching { Qr.bitmap(content, 640) }.getOrNull() }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .padding(10.dp)
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "二维码",
                        modifier = Modifier.size(220.dp)
                    )
                }
            } else {
                Text("二维码生成失败", color = WarnRed, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(content, color = AccentCyan, fontSize = 10.5.sp)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton("复制地址", Modifier.weight(1f)) { onCopy(content) }
            GlassButton("隐藏二维码", Modifier.weight(1f)) { shown = false }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (mode == 0) "网页版要登录一次：链接里不带密码。"
            else if (withPwd) "已带账号密码，别把这个码发给外人。"
            else "连接串里不含密码：扫完只需补一次密码，之后加密保存。",
            color = TextSecondary, fontSize = 10.sp
        )
    }
}

/** 目录权限区：按相对路径配 上传/下载/删除/修改，最长前缀命中 */
@Composable
fun PermissionSection(
    perms: List<DirPerm>,
    enabled: Boolean,
    onEdit: (DirPerm?) -> Unit,
    onRemove: (DirPerm) -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Text("目录权限", color = GlassText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(2.dp))
        Text("按子目录限制；没配规则的目录默认全开", color = TextSecondary, fontSize = 10.5.sp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            GlassButton("＋ 添加规则", primary = false, enabled = enabled, compact = true) { onEdit(null) }
        }
        Spacer(Modifier.height(8.dp))
        if (perms.isEmpty()) {
            Text(
                "还没有规则。比如把 photos 设成「只下载、不许删除」，把 upload 设成「只上传、不许下载」。",
                color = TextSecondary, fontSize = 10.5.sp
            )
        }
        perms.forEach { rule ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (rule.path.isBlank()) "根目录（全部）" else rule.path,
                        color = GlassText, fontSize = 12.5.sp, maxLines = 1
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        listOfNotNull(
                            "下载".takeIf { rule.download },
                            "上传".takeIf { rule.upload },
                            "删除".takeIf { rule.delete },
                            "改名".takeIf { rule.modify }
                        ).joinToString(" · ").ifEmpty { "全部禁止" },
                        color = AccentCyan, fontSize = 10.sp, maxLines = 1
                    )
                }
                Spacer(Modifier.width(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton("修改", primary = false, enabled = enabled, compact = true) { onEdit(rule) }
                    GlassButton("删除", primary = false, enabled = enabled, compact = true) { onRemove(rule) }
                }
            }
        }
    }
}

@Composable
fun DirPermDialog(
    initial: DirPerm?,
    root: String = "",
    onDismiss: () -> Unit,
    onSave: (DirPerm) -> Unit
) {
    val context = LocalContext.current
    var path by remember { mutableStateOf(initial?.path ?: "") }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val uri = if (res.resultCode == Activity.RESULT_OK) res.data?.data else null
        if (uri != null) {
            val abs = treeUriToPath(uri)
            if (abs == null) {
                Toast.makeText(context, "这个位置读不到真实路径，请手动填", Toast.LENGTH_SHORT).show()
            } else {
                val r = root.trim().trimEnd('/')
                val rel = when {
                    abs == r -> ""
                    r.isNotEmpty() && abs.startsWith("$r/") -> abs.removePrefix(r)
                    r.isEmpty() && abs.startsWith("/storage/emulated/0") ->
                        abs.removePrefix("/storage/emulated/0")
                    else -> null
                }
                if (rel == null) {
                    Toast.makeText(context, "选的目录不在共享目录里，请先选共享目录下面的文件夹", Toast.LENGTH_LONG).show()
                } else {
                    path = rel.trim('/')
                }
            }
        }
    }
    var download by remember { mutableStateOf(initial?.download ?: true) }
    var upload by remember { mutableStateOf(initial?.upload ?: true) }
    var delete by remember { mutableStateOf(initial?.delete ?: true) }
    var modify by remember { mutableStateOf(initial?.modify ?: true) }

    Dialog(onDismissRequest = onDismiss) {
        DialogBlur()
        GlassDialogCard(modifier = Modifier.widthIn(max = 460.dp)) {
            Text(if (initial == null) "添加目录权限" else "修改目录权限", color = GlassText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "可以点「浏览」直接去文件管理器里挑文件夹，也可以手写共享目录下的相对路径；留空表示整个共享根目录",
                color = TextSecondary, fontSize = 10.5.sp
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassTextField(
                    path, { path = it },
                    modifier = Modifier.weight(1f),
                    label = "相对路径", placeholder = "photos 或 docs/2026"
                )
                Spacer(Modifier.width(8.dp))
                GlassButton("浏览", primary = false, compact = true) {
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                        addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                        )
                        addCategory(Intent.CATEGORY_DEFAULT)
                        pathToTreeUri(root)?.let {
                            putExtra(DocumentsContract.EXTRA_INITIAL_URI, it)
                        }
                    }
                    runCatching { picker.launch(intent) }.onFailure {
                        Toast.makeText(context, "这台设备没有可用的文件选择器", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            PermSwitch("允许下载", "对方可以把这个目录的文件拉走", download) { download = it }
            PermSwitch("允许上传", "对方可以往这个目录里放文件", upload) { upload = it }
            PermSwitch("允许删除", "对方可以删文件 / 删目录", delete) { delete = it }
            PermSwitch("允许改名", "对方可以重命名文件", modify) { modify = it }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton("取消", Modifier.weight(1f)) { onDismiss() }
                GlassButton("保存", Modifier.weight(1f), primary = true) {
                    onSave(DirPerm(path.trim().trim('/'), download, upload, delete, modify))
                }
            }
        }
    }
}

@Composable
private fun PermSwitch(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, color = GlassText, fontSize = 12.5.sp)
            Text(hint, color = TextSecondary, fontSize = 10.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AccentCyan,
                checkedTrackColor = Color(0x556FE3FF),
                uncheckedThumbColor = Color(0xFFB9C4DA),
                uncheckedTrackColor = Color(0x33FFFFFF)
            )
        )
    }
}

/** 把真实路径换成 SAF 的目录 Uri（只覆盖内部存储与 SD 卡） */
fun pathToTreeUri(path: String): Uri? {
    val p = path.trim().trimEnd('/')
    if (p.isEmpty()) return null
    val docId = when {
        p.startsWith("/storage/emulated/0") -> "primary:" + p.removePrefix("/storage/emulated/0").trim('/')
        p.startsWith("/storage/") -> {
            val rest = p.removePrefix("/storage/")
            val vol = rest.substringBefore('/')
            val rel = rest.substringAfter('/', "")
            "$vol:$rel"
        }
        else -> return null
    }.trimEnd(':')
    return Uri.parse("content://com.android.externalstorage.documents/document/${Uri.encode(docId)}")
}

/** 把 SAF 选中的目录 Uri 换成真实文件系统路径 */
fun treeUriToPath(uri: Uri): String? {
    val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        ?: runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
        ?: return null
    val split = docId.split(":", limit = 2)
    val volume = split[0]
    val rel = split.getOrElse(1) { "" }
    return when {
        volume.equals("primary", true) -> "/storage/emulated/0/$rel"
        volume.isEmpty() -> rel
        else -> "/storage/$volume/$rel"
    }.trimEnd('/')
}

/** 附近设备：同网段 / 同一热点里开了共享的设备 */
@Composable
fun NearbyDevices(onPick: (Discovery.Peer) -> Unit) {
    var peers by remember { mutableStateOf(emptyList<Discovery.Peer>()) }
    var scanning by remember { mutableStateOf(false) }
    var scanned by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    fun scan() {
        if (scanning) return
        scanning = true
        scanned = false
        scope.launch {
            val found = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    Discovery.scanOnce(4000)
                }
            }.getOrDefault(emptyList())
            peers = found
            scanning = false
            scanned = true
        }
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("附近设备", color = GlassText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("点「扫描」才开始找，不会一直搜；本机自己的共享不会列进来", color = TextSecondary, fontSize = 10.5.sp)
            }
            GlassButton(if (scanning) "扫描中…" else "扫描", primary = true, enabled = !scanning) { scan() }
        }
        Spacer(Modifier.height(8.dp))
        if (scanning) {
            Text("扫描中，约 4 秒（对方要正在共享）", color = TextSecondary, fontSize = 11.sp)
        } else if (peers.isEmpty()) {
            Text(if (scanned) "没找到别的设备" else "还没扫描", color = TextSecondary, fontSize = 11.sp)
        }
        peers.forEach { peer ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(peer) }.padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(peer.name, color = GlassText, fontSize = 12.5.sp)
                    Text(
                        "${if (peer.tls) "ftps" else "ftp"}://${peer.host}:${peer.port} · 网页 :${peer.webPort}",
                        color = TextSecondary, fontSize = 10.sp
                    )
                }
                Text("连接", color = AccentCyan, fontSize = 11.sp)
            }
        }
    }
}
