package com.lanbox.win.ui

import com.lanbox.win.net.Channel
import com.lanbox.win.net.DlRecord
import com.lanbox.win.net.deviceOf
import com.lanbox.win.net.LinkItem
import com.lanbox.win.net.LinkShareServer
import com.lanbox.win.net.LinkStore
import com.lanbox.win.net.PublicNet
import com.lanbox.win.net.Reach
import com.lanbox.win.net.sizeText
import com.lanbox.win.net.timeText
import com.lanbox.win.util.Qr
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dialog
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.GridLayout
import java.awt.datatransfer.StringSelection
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.ImageIcon
import javax.swing.JDialog
import javax.swing.JFileChooser
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.SwingUtilities
import javax.swing.Timer

/**
 * 公网直链面板：挑一个文件或文件夹 → 生成带令牌 + 4 位提取码 + 有效期的网址，
 * 分别给出 IPv6 / IPv4 两种公网地址；生成之后有效期随时能改，也能一键关闭或删除。
 */
class PublicLinkDialog(
    private val host: Component,
    private val portProvider: () -> Int,
    private val serverRef: () -> LinkShareServer?,
    private val rememberServer: (LinkShareServer) -> Unit
) : JDialog(SwingUtilities.getWindowAncestor(host), "公网直链", Dialog.ModalityType.MODELESS) {

    private var target: File? = null
    private var ttlMs: Long = 24L * 3600_000L
    private var sig = ""

    private val targetLabel = label("还没选内容：点下面「选文件」或「选文件夹」", 12f, TEXT_SUB)
    private val codeField = GlassField(placeholder = "4 位提取码", width = 96)
    private val info = label("", 11.5f, MINT)
    private val listBox = JPanel()
    private val status = JPanel()

    // ---- 可达性探测（每 5 秒一轮，从本机经每条地址真发一次 /ping） ----
    private class ProbeUi(val ok: Boolean?, val note: String)
    private val probes = ConcurrentHashMap<String, ProbeUi>()
    private val probeInFlight = AtomicBoolean(false)
    private val probePool = Executors.newFixedThreadPool(6) { r ->
        Thread(r, "link-probe").apply { isDaemon = true }
    }
    private var lastProbeAt = 0L
    @Volatile private var egressV6: String? = null
    @Volatile private var egressTriedAt = 0L
    private val tickTimer: Timer

    private val ttlChips = LinkedHashMap<Long, GlassButton>()
    private val ttlNames = listOf(
        3600_000L to "1 小时",
        24L * 3600_000L to "1 天",
        7 * 24L * 3600_000L to "7 天",
        30 * 24L * 3600_000L to "30 天",
        0L to "永久"
    )

    init {
        isUndecorated = true
        background = INK
        defaultCloseOperation = DISPOSE_ON_CLOSE

        ttlNames.forEach { (ms, name) ->
            val chip = GlassButton(name, small = true).apply {
                addActionListener { ttlMs = ms; syncChips() }
            }
            ttlChips[ms] = chip
        }
        codeField.setText(randomCode())

        targetLabel.alignmentX = LEFT_ALIGN
        codeField.alignmentX = LEFT_ALIGN
        info.alignmentX = LEFT_ALIGN

        status.isOpaque = false
        status.layout = BoxLayout(status, BoxLayout.Y_AXIS)
        status.alignmentX = LEFT_ALIGN

        listBox.isOpaque = false
        listBox.layout = BoxLayout(listBox, BoxLayout.Y_AXIS)
        listBox.alignmentX = LEFT_ALIGN

        val pickRow = JPanel(FlowLayout(FlowLayout.LEFT, 8, 0)).apply {
            isOpaque = false
            alignmentX = LEFT_ALIGN
            add(GlassButton("选文件", small = true).apply { addActionListener { pickFile() } })
            add(GlassButton("选文件夹", small = true).apply { addActionListener { pickDir() } })
        }
        val chipsRow = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
            isOpaque = false
            alignmentX = LEFT_ALIGN
            add(label("有效期", 11.5f, TEXT_SUB))
            ttlChips.values.forEach { add(it) }
        }
        val codeRow = JPanel(FlowLayout(FlowLayout.LEFT, 8, 0)).apply {
            isOpaque = false
            alignmentX = LEFT_ALIGN
            add(label("提取码", 11.5f, TEXT_SUB))
            add(codeField)
            add(GlassButton("换一个", small = true).apply {
                addActionListener { codeField.setText(randomCode()) }
            })
            add(label("留空 = 不要提取码", 10.5f, TEXT_SUB))
        }
        val makeBtn = GlassButton("生成直链", primary = true).apply {
            alignmentX = LEFT_ALIGN
            addActionListener { create() }
        }

        val newBox = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            alignmentX = LEFT_ALIGN
            add(label("新建直链", 15f, TEXT_MAIN, true))
            add(Box.createVerticalStrut(8))
            add(targetLabel)
            add(Box.createVerticalStrut(6))
            add(pickRow)
            add(Box.createVerticalStrut(10))
            add(chipsRow)
            add(Box.createVerticalStrut(8))
            add(codeRow)
            add(Box.createVerticalStrut(10))
            add(makeBtn)
            add(Box.createVerticalStrut(6))
            add(info)
        }

        listBox.preferredSize = Dimension(620, 340)
        val scroll = com.lanbox.win.ui.GlassScrollPane(listBox).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder()
            viewport.isOpaque = false
            horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
            verticalScrollBar.unitIncrement = 18
            alignmentX = LEFT_ALIGN
            preferredSize = Dimension(650, 350)
            maximumSize = Dimension(Int.MAX_VALUE, 350)
        }

        val listTitle = label("已生成的直链", 15f, TEXT_MAIN, true)

        val body = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
        }
        body.add(glassDialogHeader("公网直链", this, "单个文件或文件夹 · 令牌 + 提取码 + 有效期 · 自动测可达性"))
        body.add(Box.createVerticalStrut(4))
        val statusWrap = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            alignmentX = LEFT_ALIGN
            add(status)
        }
        body.add(statusWrap)
        body.add(Box.createVerticalStrut(10))
        body.add(newBox)
        body.add(Box.createVerticalStrut(14))
        body.add(listTitle)
        body.add(Box.createVerticalStrut(8))
        body.add(scroll)
        body.add(Box.createVerticalStrut(8))
        body.add(label(
            "IPv4 要在路由器里把端口映射 / DMZ 指向本机；IPv6 只要宽带给了公网地址就是直连。" +
                "第一次用记得在 Windows 防火墙弹窗里点「允许访问」。",
            10.5f, TEXT_SUB
        ))

        val card = GlassPanel(corner = 24, padding = 22, solid = true).apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(body)
        }
        val pad = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(14, 14, 14, 14)
            add(card, BorderLayout.CENTER)
        }
        contentPane = GlassRoot(BorderLayout()).apply { add(pad, BorderLayout.CENTER) }

        syncChips()
        // 存档里上次没删的直链：直接把服务和任务都接回来，别人手里的链接继续有效
        if (serverRef() == null) {
            val saved = LinkStore.load()
            val srv = LinkShareServer(portProvider().coerceIn(1, 65535))
            saved.forEach { srv.restore(it) }
            if (saved.any { it.alive }) srv.start()
            rememberServer(srv)
        }
        rebuildStatus()
        rebuildList()

        pack()
        setSize(maxOf(width, 700), height.coerceAtMost(820))
        setLocationRelativeTo(SwingUtilities.getWindowAncestor(host))

        // 剩余时间每 2 秒走一格；只有状态真的变了才重建，避免点按钮时列表被刷掉
        tickTimer = Timer(2000) {
            rebuildStatus()
            probeTick()
            val now = signature()
            if (now != sig) rebuildList()
        }
        tickTimer.start()
        // 面板关掉就收摊：停定时器、停探测线程池
        addWindowListener(object : WindowAdapter() {
            override fun windowClosed(e: WindowEvent?) {
                runCatching { tickTimer.stop() }
                runCatching { probePool.shutdownNow() }
            }
        })
    }

    /**
     * 发起一轮可达性探测（约每 5 秒一次，不占界面线程）：
     * 把当前所有直链的每条地址网址、外加每条直链的「局域网自测」行，并行 ping 一遍，结果存进 probes。
     * 出口 IPv6 每分钟向回显服务问一次：能应答但不是出口那条 → 外面照样连不上，标红。
     */
    private fun probeTick() {
        val server = serverRef() ?: return
        if (!server.running) return
        val now = System.currentTimeMillis()
        if (now - lastProbeAt < 4000L) return
        if (!probeInFlight.compareAndSet(false, true)) return
        lastProbeAt = now
        val urls = LinkedHashSet<String>()
        val port = portProvider()
        val lan = PublicNet.localIpv4()
        server.list().forEach { item ->
            server.linksOf(item).forEach { urls.add(it.url) }
            urls.add("http://$lan:$port/s/${item.token}")
        }
        if (urls.isEmpty()) {
            probeInFlight.set(false)
            return
        }
        urls.forEach { u -> if (probes[u] == null) probes[u] = ProbeUi(null, "检测中…") }
        Thread {
            try {
                if (now - egressTriedAt > 60_000L) {
                    egressTriedAt = now
                    PublicNet.publicIpv6()?.let { egressV6 = it }
                }
                val eg = egressV6
                val results = ConcurrentHashMap<String, ProbeUi>()
                val latch = CountDownLatch(urls.size)
                urls.forEach { u ->
                    probePool.execute {
                        try {
                            val r = Reach.ping(u)
                            val host = Reach.hostOf(u)
                            val isV6 = u.substringAfter("://").startsWith("[")
                            results[u] = when {
                                !r.ok -> ProbeUi(false, "不可达 · " + r.note)
                                isV6 && eg != null && !host.equals(eg, true) -> ProbeUi(false, "不可达 · 不是出口地址")
                                isV6 && eg != null -> ProbeUi(true, "可达 · ${r.ms} ms · 出口地址")
                                isV6 -> ProbeUi(true, "可达 · ${r.ms} ms · 出口未确认")
                                else -> ProbeUi(true, "可达 · ${r.ms} ms")
                            }
                        } catch (e: Exception) {
                            results[u] = ProbeUi(false, "不可达 · 连不上")
                        } finally {
                            latch.countDown()
                        }
                    }
                }
                latch.await(6, TimeUnit.SECONDS)
                probes.putAll(results)
            } catch (e: Exception) {
                // 面板关闭时线程池被关：忽略，下一轮（如果还在）重来
            } finally {
                probeInFlight.set(false)
                SwingUtilities.invokeLater {
                    if (isDisplayable) {
                        val s = signature()
                        if (s != sig) rebuildList()
                    }
                }
            }
        }.apply { isDaemon = true; name = "link-probe-round" }.start()
    }

    // ---------------- 交互 ----------------

    private fun pickFile() {
        val chooser = JFileChooser(lastDir()).apply {
            fileSelectionMode = JFileChooser.FILES_ONLY
            dialogTitle = "选择要分享的文件"
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return
        val f = chooser.selectedFile ?: return
        target = f
        targetLabel.text = "已选文件：${f.name}　${sizeText(f.length())}"
        targetLabel.foreground = TEXT_MAIN
        info.text = ""
    }

    private fun pickDir() {
        val chooser = JFileChooser(lastDir()).apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            dialogTitle = "选择要分享的文件夹"
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return
        val d = chooser.selectedFile ?: return
        target = d
        targetLabel.text = "已选文件夹：${d.name}"
        targetLabel.foreground = TEXT_MAIN
        info.text = ""
    }

    private fun lastDir(): File = target?.let { if (it.isDirectory) it else it.parentFile } ?: File(System.getProperty("user.home"))

    private fun create() {
        val t = target
        if (t == null) {
            info.foreground = WARN
            info.text = "先选一个文件或文件夹"
            return
        }
        if (!t.exists()) {
            info.foreground = WARN
            info.text = "选中的内容不存在了"
            return
        }
        val port = portProvider().coerceIn(1, 65535)
        var server = serverRef()
        if (server != null && server.running && server.port != port) {
            server.stop()
            server = null
        }
        if (server == null) {
            server = LinkShareServer(port)
            rememberServer(server)
        }
        if (!server.running) {
            val ok = server.start()
            if (!ok) {
                info.foreground = WARN
                info.text = "端口 $port 起不来：${server.lastError ?: "可能被别的程序占用"}"
                rebuildStatus()
                return
            }
        }
        val code = codeField.text().trim()
        if (code.isNotEmpty() && code.length !in 4..8) {
            info.foreground = WARN
            info.text = "提取码请填 4–8 位，或留空不要提取码"
            return
        }
        val item = server.create(t, code, ttlMs)
        persist()
        info.foreground = if (PublicNet.globalIpv6().isEmpty() && PublicNet.publicIpv4() == null) WARN else MINT
        info.text = if (info.foreground == WARN) "已生成，但没探测到公网地址（IPv6 未启用 / 出口查询失败）"
        else "已生成，链接见下方"
        if (item.code.isEmpty()) info.text = info.text + "；这条没设提取码，谁拿到链接谁能下"
        rebuildStatus()
        rebuildList()
        lastProbeAt = 0L
        probeTick()
    }

    private fun syncChips() {
        ttlChips.forEach { (ms, chip) -> chip.setPrimary(ms == ttlMs) }
    }

    private fun randomCode(): String = (1000 + java.security.SecureRandom().nextInt(9000)).toString()

    /** 任务一变就落盘，重启后按原令牌恢复 */
    private fun persist() {
        LinkStore.save(serverRef()?.list() ?: emptyList())
    }

    // ---------------- 状态区 ----------------

    private fun rebuildStatus() {
        status.removeAll()
        val server = serverRef()
        val port = portProvider()
        val v6 = PublicNet.globalIpv6()
        val pip = PublicNet.publicIpv4()
        val lan = PublicNet.localIpv4()

        status.add(label("服务", 12f, TEXT_SUB, true))
        status.add(Box.createVerticalStrut(4))
        val runText = when {
            server == null || !server.running -> "未启动（生成第一条直链时自动启动）"
            else -> "监听端口 $port · " +
                (if (server.boundV4) "IPv4 已监听" else "IPv4 未监听") + "　" +
                (if (server.boundV6) "IPv6 已监听" else "IPv6 未监听")
        }
        status.add(label(runText, 11.5f, if (server?.running == true) MINT else TEXT_SUB))
        status.add(Box.createVerticalStrut(2))
        status.add(label(
            "本机内网 IPv4 $lan　｜　公网 IPv4 ${pip ?: "未探测到"}　｜　公网 IPv6 " +
                if (v6.isEmpty()) "无（宽带或路由器没开 IPv6）" else "${v6.size} 个（${v6.first().address}）",
            10.5f, TEXT_SUB
        ))
        if (pip != null && pip != lan) {
            status.add(Box.createVerticalStrut(2))
            status.add(label(
                "IPv4 出口是 $pip，和本机 $lan 不同 → 路由器要把 $port 端口映射或 DMZ 指到 $lan 才能打通",
                10.5f, WARN
            ))
        }
        refreshDeep(status)
    }

    // ---------------- 列表 ----------------

    private fun signature(): String {
        val items = serverRef()?.list() ?: emptyList()
        val srv = serverRef()
        val probeSig = probes.entries.sortedBy { it.key }
            .joinToString(",") { "${it.key}=${it.value.ok}:${it.value.note}" }
        return items.joinToString("|") {
            "${it.token}:${it.stateText}:${it.code}:${it.enabled}:${it.expireAt}:${srv?.downloads(it)?.size ?: 0}"
        } + "#" + (srv?.running == true) + "#" + probeSig
    }

    private fun rebuildList() {
        sig = signature()
        listBox.removeAll()
        val items = serverRef()?.list() ?: emptyList()
        if (items.isEmpty()) {
            listBox.add(label("还没有直链。上面选好内容、定好有效期，点「生成直链」。", 11.5f, TEXT_SUB))
            refreshDeep(listBox)
            refreshDeep(this)
            return
        }
        items.sortedByDescending { it.createdAt }.forEach { item ->
            listBox.add(cardOf(item))
            listBox.add(Box.createVerticalStrut(8))
        }
        refreshDeep(listBox)
        refreshDeep(this)
    }

    private fun cardOf(item: LinkItem): JPanel {
        val server = serverRef()
        val head = JPanel(BorderLayout(8, 0)).apply {
            isOpaque = false
            alignmentX = LEFT_ALIGN
            maximumSize = Dimension(Int.MAX_VALUE, 26)
            add(label(
                (if (item.isDir) "📁 " else "📄 ") + item.name,
                13f, TEXT_MAIN, true
            ), BorderLayout.CENTER)
            add(label(item.stateText, 11f, if (item.alive) MINT else WARN), BorderLayout.EAST)
        }
        val typeText = if (item.isDir) "文件夹" else "文件 · ${sizeText(item.target.length())}"
        val meta = label(
            "$typeText　｜　提取码 ${if (item.code.isEmpty()) "无" else item.code}　｜　" +
                if (item.expireAt == 0L) "永久有效" else "到 ${timeText(item.expireAt)}",
            10.5f, TEXT_SUB
        )

        val links = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            alignmentX = LEFT_ALIGN
        }
        val pairs = if (server == null) emptyList() else server.linksOf(item)
        if (pairs.isEmpty()) {
            links.add(label("还没探测到可用地址，稍后自动重试", 11f, WARN))
        }
        pairs.forEach { lu -> links.add(channelRow(item, lu.tag, lu.url, lu.channel)) }
        // 局域网自测单独一行（服务其实还没起时也能先给自己点一下试试）
        val lanUrl = "http://${PublicNet.localIpv4()}:${server?.port ?: portProvider()}/s/${item.token}"
        links.add(channelRow(item, "局域网自测", lanUrl, Channel.LAN))

        val ops = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
            isOpaque = false
            alignmentX = LEFT_ALIGN
            add(GlassButton("改有效期", small = true).apply { addActionListener { changeTtl(item) } })
            add(GlassButton(if (item.enabled) "关闭" else "重新开启", small = true).apply {
                addActionListener {
                    if (item.enabled) {
                        item.enabled = false
                    } else {
                        if (item.expired) item.expireAt = System.currentTimeMillis() + 24L * 3600_000L
                        item.enabled = true
                    }
                    persist()
                    rebuildList(); rebuildStatus()
                }
            })
            add(GlassButton("改提取码", small = true).apply { addActionListener { changeCode(item) } })
            add(GlassButton("二维码", small = true).apply { addActionListener { showQr(item) } })
            add(GlassButton("复制分享信息", small = true).apply {
                addActionListener { copyShareText(item) }
            })
            add(GlassButton("删除", small = true).apply {
                addActionListener {
                    if (com.lanbox.win.ui.Dialogs.confirm(this@PublicLinkDialog, "删除直链", "删除后这条链接立即失效，确定？", "删除", "取消")) {
                        serverRef()?.remove(item)
                        persist()
                        rebuildList(); rebuildStatus()
                    }
                }
            })
        }

        return GlassPanel(corner = 16, padding = 12).apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            alignmentX = LEFT_ALIGN
            maximumSize = Dimension(Int.MAX_VALUE, 460)
            add(head)
            add(Box.createVerticalStrut(4))
            add(meta)
            add(Box.createVerticalStrut(8))
            add(links)
            add(Box.createVerticalStrut(8))
            add(dlPanel(item))
            add(Box.createVerticalStrut(8))
            add(ops)
        }
    }

    /**
     * 一行地址：标签 + 单独开关 + 网址 + 复制。
     * 开关只管这一条通道（公网 IPv4 / 公网 IPv6 / 局域网），关掉后服务端对该来源直接 403。
     */
    private fun channelRow(item: LinkItem, tag: String, url: String, ch: Channel): JPanel {
        val on = item.open(ch)
        return JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
            isOpaque = false
            alignmentX = LEFT_ALIGN
            maximumSize = Dimension(Int.MAX_VALUE, 30)
            add(label(tag, 10.5f, if (on) MUTED else WARN))
            add(GlassButton(if (on) "开" else "关", small = true).apply {
                setPrimary(on)
                toolTipText = if (on) "点一下只关掉「$tag」这一路，其它地址照旧" else "点一下重新放行「$tag」"
                addActionListener {
                    item.setOpen(ch, !item.open(ch))
                    persist()
                    info.foreground = MINT
                    info.text = "「${item.name}」${ch.tag}已" + if (item.open(ch)) "开启" else "关闭"
                    rebuildList(); rebuildStatus()
                }
            })
            add(label(shortUrl(url), 10.5f, if (on) CYAN else MUTED, on).also {
                it.toolTipText = if (on) url else "$url（这一路已关）"
            })
            add(copyBtn(url).also { it.isEnabled = on })
            // 可达性：从本机经这条地址真发一次 /ping，200 标绿、不通标红
            val pr = probes[url]
            var pText = "● 检测中…"
            var pColor = MUTED
            if (!on) {
                pText = "这一路已关"
            } else if (pr != null && pr.ok == true) {
                pText = "● " + pr.note
                pColor = MINT
            } else if (pr != null && pr.ok == false) {
                pText = "● " + pr.note
                pColor = WARN
            }
            add(label(pText, 10.5f, pColor).also {
                it.toolTipText = "从本机经这条地址真发一次 /ping 请求：能应答标绿，不通标红；约每 5 秒复测"
            })
        }
    }

    /** 每条直链下面的下载记录：最近 3 条直接摆出来，多的点「全部」看 */
    private fun dlPanel(item: LinkItem): JPanel {
        val recs = serverRef()?.downloads(item) ?: emptyList()
        val box = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            alignmentX = LEFT_ALIGN
        }
        val head = JPanel(BorderLayout(6, 0)).apply {
            isOpaque = false
            alignmentX = LEFT_ALIGN
            maximumSize = Dimension(Int.MAX_VALUE, 26)
            add(
                label("下载记录" + if (recs.isEmpty()) " · 还没人下载" else " · ${recs.size} 次",
                    11f, if (recs.isEmpty()) TEXT_SUB else MINT, true),
                BorderLayout.WEST
            )
            if (recs.isNotEmpty()) {
                val right = JPanel(FlowLayout(FlowLayout.RIGHT, 6, 0)).apply {
                    isOpaque = false
                    add(GlassButton("全部", small = true).apply { addActionListener { showAllDl(item) } })
                    add(GlassButton("清空", small = true).apply {
                        addActionListener {
                            serverRef()?.clearDownloads(item)
                            rebuildList(); rebuildStatus()
                        }
                    })
                }
                add(right, BorderLayout.EAST)
            }
        }
        box.add(head)
        if (recs.isNotEmpty()) {
            recs.take(3).forEach { r -> box.add(label(oneLine(r), 10.5f, TEXT_SUB)) }
            if (recs.size > 3) box.add(label("还有 ${recs.size - 3} 条更早的，点「全部」看", 10.5f, MUTED))
        }
        return box
    }

    private fun oneLine(r: DlRecord): String =
        timeText(r.at) + "　" + deviceOf(r.ua) + (if (r.kind == "打包") " · 打包" else "") +
            "　" + r.ip + "　" + sizeText(r.bytes) + (if (r.partial) "　分片" else "")

    private fun showAllDl(item: LinkItem) {
        val recs = serverRef()?.downloads(item) ?: return
        val text = if (recs.isEmpty()) "还没人下载过这条直链。" else recs.joinToString("\n") { r ->
            timeText(r.at) + "  " + deviceOf(r.ua) + "  " + r.ip + "  " + sizeText(r.bytes) +
                (if (r.partial) "  分片" else "") + (if (r.kind == "打包") "  打包" else "") +
                "\n    UA: " + r.ua.ifBlank { "（没有 UA）" } + "\n    文件: " + r.name
        }
        val area = javax.swing.JTextArea(text)
        area.isEditable = false
        area.lineWrap = true
        area.wrapStyleWord = true
        area.background = INK
        area.foreground = TEXT_MAIN
        area.font = java.awt.Font("Microsoft YaHei UI", java.awt.Font.PLAIN, 12)
        area.border = BorderFactory.createEmptyBorder(10, 10, 10, 10)
        val sp = com.lanbox.win.ui.GlassScrollPane(area).apply {
            border = BorderFactory.createEmptyBorder()
            viewport.background = INK
            preferredSize = Dimension(560, 300)
        }
        val wrap = JPanel(BorderLayout()).apply {
            isOpaque = false
            add(sp, BorderLayout.CENTER)
        }
        Dialogs.panel(host, "下载记录 · ${item.name}", wrap, "关闭", 600)
    }

    /** 行内显示的网址做截断（完整网址在悬停提示和「复制」里）；留出位置给后面的可达状态 */
    private fun shortUrl(url: String): String =
        if (url.length <= 58) url else url.substring(0, 36) + "…" + url.substring(url.length - 16)

    private fun changeTtl(item: LinkItem) {
        val names = ttlNames.map { it.second }
        val idx = Dialogs.choice(host, "改有效期", "从此刻开始重新计算（改完立即生效）", names) ?: return
        val ms = ttlNames[idx].first
        item.expireAt = if (ms <= 0L) 0L else System.currentTimeMillis() + ms
        if (!item.enabled) item.enabled = true
        persist()
        info.foreground = MINT
        info.text = "「${item.name}」有效期已改为 ${names[idx]}"
        rebuildList()
    }

    private fun changeCode(item: LinkItem) {
        val v = Dialogs.text(host, "改提取码", "新的提取码（4–8 位，留空表示不需要）", item.code) ?: return
        val c = v.trim()
        if (c.isNotEmpty() && c.length !in 4..8) {
            info.foreground = WARN
            info.text = "提取码请填 4–8 位"
            return
        }
        item.code = c
        persist()
        info.foreground = MINT
        info.text = if (c.isEmpty()) "已取消提取码（旧链接的 cookie 会失效，重新打开即可）" else "提取码已改为 $c"
        rebuildList()
    }

    private fun copyShareText(item: LinkItem) {
        val server = serverRef() ?: return
        val on = server.linksOf(item).filter { item.open(it.channel) }
        // 只发当前探测「可达」的地址；一条都没测通就照旧把开着的都发出去
        val good = on.filter { probes[it.url]?.ok == true }
        val pairs = if (good.isNotEmpty()) good else on
        val sb = StringBuilder()
        sb.append("文件盒子分享：").append(item.name).append('\n')
        if (item.code.isNotEmpty()) sb.append("提取码：").append(item.code).append('\n')
        if (item.expireAt > 0L) sb.append("有效期至：").append(timeText(item.expireAt)).append('\n')
        if (pairs.isEmpty()) {
            sb.append("（暂未探测到公网地址，或公网那两路都关着）")
        } else {
            pairs.forEach { lu -> sb.append(lu.tag).append("：").append(lu.url).append('\n') }
        }
        runCatching {
            java.awt.Toolkit.getDefaultToolkit().systemClipboard
                .setContents(StringSelection(sb.toString().trim()), null)
        }
        info.foreground = MINT
        info.text = "分享信息已复制"
    }

    private fun copyBtn(value: String): GlassButton = GlassButton("复制", small = true).apply {
        addActionListener {
            runCatching {
                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(value), null)
            }
            text = "已复制"
            val t = Timer(1200) { text = "复制" }
            t.isRepeats = false
            t.start()
        }
    }

    private fun showQr(item: LinkItem) {
        val server = serverRef() ?: return
        val rows = server.linksOf(item).filter { item.open(it.channel) }
        val url = (rows.firstOrNull { probes[it.url]?.ok == true } ?: rows.firstOrNull())?.url ?: return
        val img = runCatching { Qr.image(url, 240) }.getOrNull()
        val panel = JPanel(GridLayout(1, 1)).apply {
            isOpaque = false
            add(JLabel(ImageIcon(img), JLabel.CENTER))
        }
        Dialogs.panel(host, "扫码下载 · ${item.name}", panel, "关闭", 340)
    }

    private companion object {
        val LEFT_ALIGN: Float = Component.LEFT_ALIGNMENT
        val MUTED = TEXT_SUB
    }
}
