package com.lanbox.fileshare.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.lanbox.fileshare.data.Settings
import com.lanbox.fileshare.net.TStatus
import com.lanbox.fileshare.net.TransferTask
import com.lanbox.fileshare.net.Transfers
import java.io.File

/** 传输任务列表：保存目录、进度、速度、暂停/继续、打开、目录、删除 */
@Composable
fun TransferPanel() {
    val context = LocalContext.current
    val tasks = Transfers.tasks
    var pathDialog by remember { mutableStateOf<TransferTask?>(null) }
    var removeTarget by remember { mutableStateOf<TransferTask?>(null) }
    var pickDir by remember { mutableStateOf(false) }
    var dirVersion by remember { mutableStateOf(0) }
    val saveDir = remember(dirVersion) { downloadDir(context) }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("传输任务", color = GlassText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                val running = tasks.count { it.status == TStatus.RUNNING }
                val queued = tasks.count { it.status == TStatus.QUEUED }
                val speed = tasks.filter { it.status == TStatus.RUNNING }.sumOf { it.speed }
                Text(
                    if (tasks.isEmpty()) "同时最多 2 个任务，暂停后继续会从断点续传"
                    else "运行中 $running 条" + (if (queued > 0) "，排队 $queued 条" else "") +
                        (if (speed > 0) " · 合计 ${human(speed)}/s" else ""),
                    color = TextSecondary, fontSize = 10.sp
                )
            }
            if (tasks.isNotEmpty()) {
                Text(
                    "清除已完成",
                    color = AccentCyan, fontSize = 11.sp,
                    modifier = Modifier.clickable { Transfers.clearFinished() }.padding(6.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        // 下载保存目录：可自定义 + 直接跳文件管理器
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("下载保存到", color = TextSecondary, fontSize = 10.sp)
                Text(saveDir.absolutePath, color = GlassText, fontSize = 11.sp)
            }
            Spacer(Modifier.width(8.dp))
            ActionText("更改", AccentCyan) { pickDir = true }
            Spacer(Modifier.width(10.dp))
            ActionText("打开目录", AccentCyan) { openFolder(context, saveDir) }
        }
        if (tasks.isEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                "还没有传输任务。\n在「服务器」里进入目录，点文件即下载，点上传按钮即上传。",
                color = TextSecondary, fontSize = 11.sp
            )
        }
    }

    tasks.forEach { t ->
        Spacer(Modifier.height(10.dp))
        TaskCard(
            t = t,
            onPause = { Transfers.pause(t) },
            onResume = { Transfers.resume(t) },
            onOpen = { openLocal(context, t.localFile) },
            onDir = { pathDialog = t },
            onStop = { Transfers.cancel(t) },
            onRemove = { removeTarget = t }
        )
    }

    if (pickDir) {
        DirectoryPickerDialog(
            start = saveDir.absolutePath,
            onDismiss = { pickDir = false },
            onPick = {
                Settings.setDownloadDir(context, it)
                pickDir = false
                dirVersion++
                Toast.makeText(context, "下载目录已改为：$it", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // 删除确认：二选一 —— 只删记录（保留文件） / 记录和文件一起删
    removeTarget?.let { t ->
        val active = t.status == TStatus.RUNNING || t.status == TStatus.QUEUED
        val hasFile = t.direction == "DOWN" && t.localFile.exists() && t.localFile.isFile
        Dialog(onDismissRequest = { removeTarget = null }) {
            DialogBlur()
            GlassDialogCard(modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp)) {
                Text("删除这条任务？", color = GlassText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    (if (active) "会先停止传输。\n" else "") +
                        if (t.direction == "DOWN" && hasFile) "「仅删记录」会保留已下载的文件；「连文件一起删」会把本地文件也删掉。"
                        else if (t.direction == "DOWN") "本地文件已不存在，两种方式效果相同（只删记录）。"
                        else "上传任务没有本地下载文件，只移除这条记录。",
                    color = TextSecondary, fontSize = 11.sp
                )
                Spacer(Modifier.height(14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassButton("仅删除记录（保留文件）", Modifier.fillMaxWidth(), primary = true) {
                        Transfers.removeTask(t, deleteLocal = false)
                        removeTarget = null
                    }
                    if (t.direction == "DOWN" && hasFile) {
                        GlassButton("连文件一起删", Modifier.fillMaxWidth()) {
                            Transfers.removeTask(t, deleteLocal = true)
                            removeTarget = null
                        }
                    }
                    GlassButton("取消", Modifier.fillMaxWidth()) { removeTarget = null }
                }
            }
        }
    }

    // 目录：可查看所在文件夹里的内容，点文件直接打开，也能跳系统文件管理器
    pathDialog?.let { t ->
        var curDir by remember(t.id) { mutableStateOf(startDirFor(t)) }
        val children = remember(curDir) {
            (curDir.listFiles() ?: emptyArray())
                .filter { !it.name.startsWith(".") }
                .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                .take(300)
        }
        Dialog(onDismissRequest = { pathDialog = null }) {
            DialogBlur()
            GlassDialogCard(modifier = Modifier.fillMaxWidth().widthIn(max = 540.dp)) {
                Text("保存位置", color = GlassText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(t.localPath, color = AccentCyan, fontSize = 10.5.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        t.direction == "UP" -> "上传任务的本地缓存位置"
                        t.localFile.exists() -> "文件已下载完成，可直接打开或去文件管理器查看"
                        t.status == TStatus.RUNNING || t.status == TStatus.QUEUED -> "还在下载中，下面可以查看所在文件夹"
                        else -> "文件不存在（未下载完成或已被删除），下面可以查看所在文件夹"
                    },
                    color = TextSecondary, fontSize = 10.5.sp
                )
                Spacer(Modifier.height(8.dp))
                Text("文件夹：${curDir.absolutePath}", color = TextSecondary, fontSize = 10.5.sp)
                Spacer(Modifier.height(4.dp))
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 220.dp).verticalScroll(rememberScrollState())
                ) {
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val p = curDir.parentFile
                            if (p != null && p.absolutePath != "/" && curDir.absolutePath != t.localFile.parentFile?.absolutePath) curDir = p
                        }.padding(vertical = 6.dp)
                    ) {
                        Text("⬆ 上级目录", color = AccentCyan, fontSize = 11.5.sp)
                    }
                    if (children.isEmpty()) {
                        Text("这个文件夹是空的", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp))
                    }
                    children.forEach { f ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (f.isDirectory) curDir = f else openLocal(context, f)
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(if (f.isDirectory) "📁" else "📄", fontSize = 13.sp)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                f.name, color = GlassText, fontSize = 11.5.sp,
                                modifier = Modifier.weight(1f)
                            )
                            if (!f.isDirectory) Text(human(f.length()), color = TextSecondary, fontSize = 10.sp)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassButton("用文件管理器打开", Modifier.weight(1f)) {
                            openFolder(context, curDir)
                        }
                        if (t.direction == "DOWN" && t.localFile.exists()) {
                            GlassButton("打开文件", Modifier.weight(0.7f), primary = true) {
                                openLocal(context, t.localFile)
                                pathDialog = null
                            }
                        }
                    }
                    GlassButton("关闭", Modifier.fillMaxWidth()) { pathDialog = null }
                }
            }
        }
    }
}

/** 任务文件所在的、当前实际存在的最近一层目录 */
private fun startDirFor(t: TransferTask): File {
    var d: File? = t.localFile.parentFile
    while (d != null && !d.isDirectory) d = d.parentFile
    return d ?: File(Environment.getExternalStorageDirectory()?.absolutePath ?: "/sdcard")
}

@Composable
private fun TaskCard(
    t: TransferTask,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onOpen: () -> Unit,
    onDir: () -> Unit,
    onStop: () -> Unit,
    onRemove: () -> Unit
) {
    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 13.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(t.displayName, color = GlassText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(subtitle(t), color = statusColor(t), fontSize = 10.5.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(7.dp)
                .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction = t.progress / 100f)
                    .height(7.dp)
                    .background(
                        Brush.horizontalGradient(
                            if (t.status == TStatus.FAILED) listOf(WarnRed, WarnRed)
                            else listOf(AccentCyan, AccentMint)
                        ),
                        RoundedCornerShape(4.dp)
                    )
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            when (t.status) {
                TStatus.RUNNING -> {
                    ActionText("暂停", AccentCyan, onPause)
                    ActionText("终止", WarnRed, onStop)
                }
                TStatus.PAUSED -> {
                    ActionText("继续", AccentMint, onResume)
                    ActionText("终止", WarnRed, onStop)
                }
                TStatus.QUEUED -> ActionText("暂停", TextSecondary, onPause)
                else -> {}
            }
            if (t.localFile.exists() && t.direction == "DOWN") ActionText("打开", AccentCyan, onOpen)
            ActionText("目录", AccentCyan, onDir)
            ActionText("删除", WarnRed, onRemove)
        }
    }
}

@Composable
private fun ActionText(text: String, color: Color, onClick: () -> Unit) {
    Text(
        text, color = color, fontSize = 11.sp,
        modifier = Modifier.clickable { onClick() }.padding(vertical = 4.dp)
    )
}

private fun subtitle(t: TransferTask): String {
    val dir = if (t.direction == "UP") "上传" else "下载"
    val size = if (t.total > 0) "${human(t.done)} / ${human(t.total)}" else human(t.done)
    return when (t.status) {
        TStatus.QUEUED -> "$dir · 排队中 · $size"
        TStatus.RUNNING -> "$dir · ${t.progress}% · $size" + if (t.speed > 0) " · ${human(t.speed)}/s" else ""
        TStatus.PAUSED -> "$dir · 已暂停 · $size"
        TStatus.DONE -> "$dir · 完成 · $size"
        TStatus.FAILED -> "$dir · 失败：${t.error ?: ""}" + if (t.cleaned) "（残留已清理）" else ""
        TStatus.CANCELLED -> "$dir · 已终止" + if (t.cleaned) " · 残留已清理" else ""
    }
}

private fun statusColor(t: TransferTask): Color = when (t.status) {
    TStatus.FAILED -> WarnRed
    TStatus.DONE -> AccentMint
    TStatus.CANCELLED -> TextSecondary
    TStatus.PAUSED -> AccentCyan
    else -> TextSecondary
}

/** 用系统应用打开本地文件（FileProvider，兼容 Android 7+） */
fun openLocal(context: Context, file: File) {
    if (!file.exists()) return
    val uri: Uri = runCatching {
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    }.getOrNull() ?: return
    val mime = when (file.extension.lowercase()) {
        "apk" -> "application/vnd.android.package-archive"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "pdf" -> "application/pdf"
        "mp4" -> "video/mp4"
        "mp3", "wav" -> "audio/*"
        "zip" -> "application/zip"
        "txt" -> "text/plain"
        else -> "*/*"
    }
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(intent) }.isFailure) {
        Toast.makeText(context, "没有能打开 ${file.name} 的应用", Toast.LENGTH_SHORT).show()
    }
}

/**
 * 跳转文件管理器打开某个目录。
 * 顺序：小米/澎湃 文件管理器显式组件 → DocumentsUI（点名包名）→ FileProvider resource/folder
 *      → 系统目录选择器（定位到该目录）→ 文件管理器首页（并提示路径），全部失败才 Toast。
 * 注意不用 resolveActivity 预判：Android 11+ 包可见性限制下它会返回 null，但 startActivity 仍可用。
 */
fun openFolder(context: Context, dir: File) {
    var target = dir
    while (!target.exists() && target.parentFile != null) target = target.parentFile!!
    if (!target.isDirectory) {
        Toast.makeText(context, "文件夹不存在：${dir.absolutePath}", Toast.LENGTH_SHORT).show()
        return
    }
    val path = target.absolutePath

    // 方案 1：小米 / 澎湃 文件管理器的显式入口（历史上 FileActivity 认 path 字符串）
    val xiaomiComponents = listOf(
        "com.android.fileexplorer" to "com.android.fileexplorer.activity.FileActivity",
        "com.android.fileexplorer" to "com.android.fileexplorer.activity.FileExplorerActivity",
        "com.miui.fileexplorer" to "com.miui.fileexplorer.FileExplorerActivity",
        "com.xiaomi.fileexplorer" to "com.xiaomi.fileexplorer.activity.FileExplorerActivity"
    )
    for ((pkg, cls) in xiaomiComponents) {
        val i = Intent(Intent.ACTION_VIEW).apply {
            setClassName(pkg, cls)
            data = Uri.parse(path)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(i) }.isSuccess) return
    }

    val docUri = externalStorageDocUri(target)

    // 方案 2：DocumentsUI 外部存储文档 URI，点名包名避免被别的 App 抢去弹「打开方式」
    if (docUri != null) {
        for (pkg in listOf("com.google.android.documentsui", "com.android.documentsui")) {
            val i = Intent(Intent.ACTION_VIEW).apply {
                setPackage(pkg)
                setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (runCatching { context.startActivity(i) }.isSuccess) return
        }
    }

    // 方案 3：content:// + resource/folder（MIUI / ES / MT 等认这个 type）
    val fpUri = runCatching {
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", target)
    }.getOrNull()
    if (fpUri != null) {
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fpUri, "resource/folder")
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION or
                    Intent.FLAG_ACTIVITY_NEW_TASK
            )
        }
        if (runCatching { context.startActivity(i) }.isSuccess) return
    }

    // 方案 4：系统目录选择器（DocumentsUI 的 OPEN_DOCUMENT_TREE），并尽量定位到该目录
    if (docUri != null) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            putExtra(DocumentsContract.EXTRA_INITIAL_URI, docUri)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(i) }.isSuccess) {
            Toast.makeText(context, "已打开系统文件管理器，目录：$path", Toast.LENGTH_LONG).show()
            return
        }
    }

    // 方案 5：直接拉起文件管理器 / 文档界面（只能到首页，至少跳过去了）
    val homePkgs = listOf(
        "com.android.fileexplorer", "com.miui.fileexplorer", "com.xiaomi.fileexplorer",
        "com.android.documentsui", "com.google.android.documentsui"
    )
    for (pkg in homePkgs) {
        val launch = runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull() ?: continue
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(launch) }.isSuccess) {
            Toast.makeText(context, "已打开文件管理器，请前往：$path", Toast.LENGTH_LONG).show()
            return
        }
    }

    Toast.makeText(context, "没找到能打开文件夹的文件管理器，路径：$path", Toast.LENGTH_LONG).show()
}

/** 把 /storage/emulated/0/... 或 /storage/XXXX-XXXX/... 转成系统文件管理器的文档 URI */
private fun externalStorageDocUri(dir: File): Uri? {
    val path = dir.absolutePath
    val emulated = "/storage/emulated/0"
    val pair: Pair<String, String>? = when {
        path == emulated -> "primary" to ""
        path.startsWith("$emulated/") -> "primary" to path.removePrefix("$emulated/")
        path == "/sdcard" -> "primary" to ""
        path.startsWith("/sdcard/") -> "primary" to path.removePrefix("/sdcard/")
        else -> {
            val m = Regex("^/storage/([A-Za-z0-9-]+)/(.*)$").matchEntire(path)
            if (m != null) m.groupValues[1] to m.groupValues[2] else null
        }
    }
    val (volume, rel) = pair ?: return null
    val docId = if (rel.isEmpty()) volume else "$volume:$rel"
    return runCatching {
        DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", docId)
    }.getOrNull()
}

/** 下载目录：优先用用户自定义的文件夹，没设置时用手机公共 Download/文件盒子，再不行回退应用私有目录 */
fun downloadDir(context: Context): File {
    val custom = Settings.downloadDir(context)
    if (!custom.isNullOrBlank()) {
        val f = File(custom)
        if (f.isDirectory || f.mkdirs()) return f
    }
    val pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    val target = File(pub, "文件盒子")
    if (target.exists() || target.mkdirs()) return target
    return File(context.getExternalFilesDir(null) ?: context.filesDir, "downloads").also { it.mkdirs() }
}

fun human(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1 -> "%.2f GB".format(gb)
        mb >= 1 -> "%.1f MB".format(mb)
        kb >= 1 -> "%.0f KB".format(kb)
        else -> "$bytes B"
    }
}