package com.lanbox.fileshare.ui

import android.content.Context
import android.net.Uri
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.lanbox.fileshare.data.ServerConfig
import com.lanbox.fileshare.net.FtpRemote
import com.lanbox.fileshare.net.RemoteClient
import com.lanbox.fileshare.net.RemoteEntry
import com.lanbox.fileshare.net.SmbRemote
import com.lanbox.fileshare.net.TStatus
import com.lanbox.fileshare.net.Transfers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun BrowseScreen(config: ServerConfig, onBack: () -> Unit, onOpenTransfers: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var client by remember { mutableStateOf<RemoteClient?>(null) }
    var path by remember { mutableStateOf(config.path.trim().trim('/')) }
    var entries by remember { mutableStateOf<List<RemoteEntry>>(emptyList()) }
    var status by remember { mutableStateOf("连接中…") }
    var busy by remember { mutableStateOf(true) }
    var deleteTarget by remember { mutableStateOf<RemoteEntry?>(null) }
    var showMkdir by remember { mutableStateOf(false) }

    // ---- 多选 / 全选 ----
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var deleteManyTarget by remember { mutableStateOf<List<RemoteEntry>?>(null) }

    suspend fun refresh(target: String, keepStatus: String? = null) {
        val c = client ?: return
        busy = true
        val res = withContext(Dispatchers.IO) {
            runCatching { c.list(target) }
        }
        busy = false
        res.onSuccess {
            val changedDir = target != path
            entries = it
            path = target
            if (changedDir) {
                selected = emptySet()
                selectMode = false
            }
            status = keepStatus ?: "共 ${it.size} 项"
        }.onFailure { status = it.message ?: "读取失败" }
    }

    LaunchedEffect(Unit) {
        val c = withContext(Dispatchers.IO) {
            runCatching {
                val remote = if (config.type == "smb") SmbRemote(config) else FtpRemote(config)
                remote.connect()
                remote
            }
        }
        c.onSuccess {
            client = it
            refresh(path)
        }.onFailure {
            status = it.message ?: "连接失败"
            busy = false
        }
    }

    fun doAction(label: String, block: (RemoteClient) -> String) {
        val c = client
        if (c == null) {
            status = "未连接"
            return
        }
        busy = true
        status = "$label…"
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { block(c) } }
            busy = false
            res.onSuccess {
                refresh(path, keepStatus = it)
            }.onFailure { status = "$label 失败：${it.message}" }
        }
    }

    fun waitThenRefresh() {
        scope.launch {
            while (Transfers.tasks.any { it.direction == "UP" && (it.status == TStatus.RUNNING || it.status == TStatus.QUEUED) }) {
                delay(400)
            }
            refresh(path)
        }
    }

    fun toggleSelect(name: String) {
        selected = if (name in selected) selected - name else selected + name
    }

    fun toggleSelectAll() {
        val all = entries.isNotEmpty() && entries.all { it.name in selected }
        selected = if (all) emptySet() else entries.map { it.name }.toSet()
    }

    fun exitSelectMode() {
        selectMode = false
        selected = emptySet()
    }

    fun downloadSelected() {
        val files = entries.filter { !it.isDir && it.name in selected }
        if (files.isEmpty()) {
            status = if (selected.isEmpty()) "先勾选要下载的文件"
            else "选中的都是文件夹：批量下载只支持文件，文件夹请点进去单独下"
            return
        }
        val dir = downloadDir(context)
        dir.mkdirs()
        files.forEach { entry ->
            val remote = if (path.isEmpty()) entry.name else "$path/${entry.name}"
            Transfers.submit(config, "DOWN", remote, File(dir, entry.name), entry.size, entry.name)
        }
        status = "已加入下载队列 ${files.size} 项 → ${dir.absolutePath}（进度见「传输」）"
        exitSelectMode()
    }

    fun deleteSelected(list: List<RemoteEntry>) {
        val c = client ?: run {
            status = "未连接"
            return
        }
        if (list.isEmpty()) return
        busy = true
        status = "正在删除 ${list.size} 项…"
        scope.launch {
            val (ok, errs) = withContext(Dispatchers.IO) {
                var okCount = 0
                val errors = ArrayList<String>()
                list.forEach { entry ->
                    val remote = if (path.isEmpty()) entry.name else "$path/${entry.name}"
                    runCatching { c.delete(remote, entry.isDir) }
                        .onSuccess { okCount++ }
                        .onFailure { errors.add("${entry.name}（${it.message ?: "失败"}）") }
                }
                okCount to errors
            }
            busy = false
            exitSelectMode()
            val msg = if (errs.isEmpty()) "已删除 $ok 项" else "已删除 $ok 项，失败 ${errs.size} 项：${errs.first()}"
            refresh(path, keepStatus = msg)
        }
    }

    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = queryName(context, uri)
        status = "准备上传 $name…"
        scope.launch {
            val tmp = withContext(Dispatchers.IO) {
                val f = File(context.cacheDir, name)
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        f.outputStream().use { out -> input.copyTo(out) }
                    }
                }
                f
            }
            if (!tmp.exists() || tmp.length() == 0L) {
                status = "上传失败：无法读取所选文件"
                return@launch
            }
            val remote = if (path.isEmpty()) name else "$path/$name"
            Transfers.submit(config, "UP", remote, tmp, tmp.length(), name)
            status = "已加入上传队列：$name（进度见「传输」）"
            waitThenRefresh()
        }
    }

    val backdrop = rememberLanGlassBackdrop()
    Box(Modifier.fillMaxSize()) {
        // ---------- 内容层：列表 / 状态都画在底图上，供顶栏玻璃采样 ----------
        Box(Modifier.fillMaxSize().lanBoxSource(backdrop)) {
            LiquidBackground {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 16.dp)
                ) {
                    Spacer(Modifier.height(74.dp))   // 给悬浮玻璃顶栏让位

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
                Text(
                    text = "${config.typeLabel} · ${config.address} · /${path}",
                    color = TextSecondary,
                    fontSize = 10.sp
                )
                Spacer(Modifier.width(6.dp))
                CopyChip("复制") { copyToClipboard(context, config.address) }
            }
            Text(status, color = if (status.contains("失败") || status.contains("错误")) WarnRed else AccentMint, fontSize = 11.sp)
            if (Transfers.activeCount > 0) {
                Text(
                    "⇅ 正在传输 ${Transfers.activeCount} 项 · 点击查看进度",
                    color = AccentCyan,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable { onOpenTransfers() }.padding(vertical = 4.dp)
                )
            }

            if (selectMode) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp)
                ) {
                    val allSelected = entries.isNotEmpty() && entries.all { it.name in selected }
                    Text(
                        if (allSelected) "取消全选" else "全选",
                        color = AccentCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clickable(enabled = entries.isNotEmpty()) { toggleSelectAll() }
                            .padding(vertical = 4.dp, horizontal = 2.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Text(
                        if (selected.isEmpty()) "点条目勾选，可多选 / 全选" else "已选 ${selected.size} 项",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.weight(1f))
                    Text("多选模式", color = TextSecondary.copy(alpha = 0.65f), fontSize = 10.sp)
                }
            } else {
                Spacer(Modifier.height(8.dp))
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (path.isNotEmpty()) {
                    item {
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = 12.dp,
                            onClick = {
                                val parent = if (path.contains('/')) path.substringBeforeLast('/') else ""
                                scope.launch { refresh(parent) }
                            }
                        ) {
                            Text("⬆ 上级目录", color = AccentCyan, fontSize = 13.sp)
                        }
                    }
                }
                items(entries, key = { it.name }) { entry ->
                    val checked = entry.name in selected
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = 13.dp,
                        onClick = {
                            when {
                                selectMode -> toggleSelect(entry.name)
                                entry.isDir -> {
                                    val next = if (path.isEmpty()) entry.name else "$path/${entry.name}"
                                    scope.launch { refresh(next) }
                                }
                                else -> {
                                    val dir = downloadDir(context)
                                    dir.mkdirs()
                                    val sink = File(dir, entry.name)
                                    val remote = if (path.isEmpty()) entry.name else "$path/${entry.name}"
                                    Transfers.submit(config, "DOWN", remote, sink, entry.size, entry.name)
                                    status = "已加入下载队列：${entry.name}（进度见「传输」）"
                                }
                            }
                        }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (selectMode) {
                                Box(
                                    Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(if (checked) AccentCyan else Color.Transparent)
                                        .border(
                                            1.2.dp,
                                            if (checked) AccentCyan else Color.White.copy(alpha = 0.45f),
                                            CircleShape
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (checked) {
                                        Text("✓", color = Color(0xFF06122A), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Spacer(Modifier.width(11.dp))
                            }
                            Text(if (entry.isDir) "📁" else "📄", fontSize = 16.sp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(entry.name, color = GlassText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (entry.isDir) "文件夹" else humanSize(entry.size),
                                    color = TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                            if (!selectMode && !config.readOnly) {
                                Text(
                                    "删除",
                                    color = WarnRed,
                                    fontSize = 11.sp,
                                    modifier = Modifier
                                        .clickable { deleteTarget = entry }
                                        .padding(8.dp)
                                )
                            }
                        }
                    }
                }
                if (entries.isEmpty() && !busy && client != null) {
                    item {
                        Text("这个目录是空的", color = TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            if (selectMode) {
                val n = selected.size
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        text = if (n > 0) "⬇ 下载所选 ($n)" else "⬇ 下载所选",
                        modifier = Modifier.weight(1f),
                        primary = true,
                        enabled = n > 0
                    ) { downloadSelected() }
                    if (!config.readOnly) {
                        GlassButton(
                            text = if (n > 0) "删除所选 ($n)" else "删除所选",
                            modifier = Modifier.weight(1f),
                            enabled = n > 0
                        ) { deleteManyTarget = entries.filter { it.name in selected } }
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        text = "⬆ 上传文件",
                        modifier = Modifier.weight(1f),
                        primary = true,
                        enabled = !busy && client != null
                    ) { uploadLauncher.launch(arrayOf("*/*")) }
                    GlassButton(
                        text = "＋ 新建目录",
                        modifier = Modifier.weight(1f),
                        enabled = !busy && client != null
                    ) { showMkdir = true }
                }
            }
                    Spacer(Modifier.height(14.dp))
                }
            }
        }

        // ---------- 浮层：液态玻璃顶栏（返回 / 标题 / 操作） ----------
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            GlassTopBar(
                backdrop = backdrop,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                // 返回：胶囊按钮
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .clickable { onBack() }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text("‹ 返回", color = AccentCyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    config.name,
                    color = GlassText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                )
                if (selectMode) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .clickable { exitSelectMode() }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text("完成", color = AccentCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    if (entries.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(percent = 50))
                                .clickable(enabled = !busy && client != null) { selectMode = true }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Text("多选", color = AccentCyan, fontSize = 13.sp)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .clickable(enabled = !busy) { scope.launch { refresh(path) } }
                            .padding(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        Text(
                            if (busy) "处理中…" else "刷新",
                            color = if (busy) TextSecondary else AccentCyan,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }

    if (showMkdir) {
        var folderName by remember { mutableStateOf("新建文件夹") }
        Dialog(onDismissRequest = { showMkdir = false }) {
            DialogBlur()
            GlassDialogCard(modifier = Modifier.widthIn(max = 460.dp)) {
                Text("新建目录", color = GlassText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                GlassTextField(folderName, { folderName = it }, label = "目录名")
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton("取消", Modifier.weight(1f)) { showMkdir = false }
                    GlassButton("创建", Modifier.weight(1f), primary = true, enabled = folderName.isNotBlank()) {
                        showMkdir = false
                        val target = if (path.isEmpty()) folderName else "$path/$folderName"
                        doAction("新建目录") { c ->
                            c.mkdir(target)
                            "已创建 $folderName"
                        }
                    }
                }
            }
        }
    }

    deleteTarget?.let { entry ->
        Dialog(onDismissRequest = { deleteTarget = null }) {
            DialogBlur()
            GlassDialogCard(modifier = Modifier.widthIn(max = 460.dp)) {
                Text("删除${if (entry.isDir) "文件夹" else "文件"}？", color = GlassText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(entry.name, color = TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton("取消", Modifier.weight(1f)) { deleteTarget = null }
                    GlassButton("删除", Modifier.weight(1f), primary = true) {
                        val target = entry
                        deleteTarget = null
                        doAction("删除") { c ->
                            c.delete(if (path.isEmpty()) target.name else "$path/${target.name}", target.isDir)
                            "已删除 ${target.name}"
                        }
                    }
                }
            }
        }
    }

    // 批量删除确认
    deleteManyTarget?.let { list ->
        Dialog(onDismissRequest = { deleteManyTarget = null }) {
            DialogBlur()
            GlassDialogCard(modifier = Modifier.widthIn(max = 460.dp)) {
                Text("删除选中的 ${list.size} 项？", color = GlassText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                val preview = list.take(6).joinToString("、") { it.name } + if (list.size > 6) " 等" else ""
                Text(preview, color = TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Text("文件夹会连同里面的内容一起删除，无法恢复。", color = WarnRed.copy(alpha = 0.9f), fontSize = 10.5.sp)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton("取消", Modifier.weight(1f)) { deleteManyTarget = null }
                    GlassButton("删除", Modifier.weight(1f), primary = true) {
                        val targetList = list
                        deleteManyTarget = null
                        deleteSelected(targetList)
                    }
                }
            }
        }
    }
}

private fun humanSize(bytes: Long): String {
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

private fun queryName(context: Context, uri: Uri): String {
    var name = "upload.bin"
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) name = cursor.getString(idx)
        }
    }
    return name
}
