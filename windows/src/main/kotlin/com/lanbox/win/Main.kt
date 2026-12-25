package com.lanbox.win

import com.lanbox.win.data.DirPerm
import com.lanbox.win.data.Perms
import com.lanbox.win.data.ServerConfig
import com.lanbox.win.data.ServerStore
import com.lanbox.win.data.ShareConfig
import com.lanbox.win.data.ShareStore
import com.lanbox.win.data.ShareUser
import com.lanbox.win.data.UserPerm
import com.lanbox.win.data.AutoStart
import com.lanbox.win.fsserver.FtpServer
import com.lanbox.win.net.Discovery
import com.lanbox.win.net.FtpRemote
import com.lanbox.win.net.LinkShareServer
import com.lanbox.win.net.RemoteClient
import com.lanbox.win.net.RemoteEntry
import com.lanbox.win.net.SmbRemote
import com.lanbox.win.net.WebServer
import com.lanbox.win.net.TransferManager
import com.lanbox.win.net.TransferStatus
import com.lanbox.win.net.TransferTask
import com.lanbox.win.ui.BrandBadge
import com.lanbox.win.ui.CYAN
import com.lanbox.win.ui.FieldRow
import com.lanbox.win.ui.GlassBar
import com.lanbox.win.ui.GlassButton
import com.lanbox.win.ui.GlassPanel
import com.lanbox.win.ui.GlassRoot
import com.lanbox.win.ui.LanTheme
import com.lanbox.win.ui.MINT
import com.lanbox.win.ui.NearbyDevices
import com.lanbox.win.ui.PermissionSection
import com.lanbox.win.ui.PublicLinkDialog
import com.lanbox.win.ui.QrCard
import com.lanbox.win.ui.TEXT_MAIN
import com.lanbox.win.ui.TEXT_SUB
import com.lanbox.win.ui.TRACK_BG
import com.lanbox.win.ui.WARN
import com.lanbox.win.ui.label
import com.lanbox.win.ui.onPrimary
import com.lanbox.win.ui.link
import com.lanbox.win.ui.styledCheck
import com.lanbox.win.ui.uiFont
import com.lanbox.win.util.ShareLink
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Color
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.BasicStroke
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.Insets
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.GridLayout
import java.awt.datatransfer.StringSelection
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.File
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JCheckBox
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JPasswordField
import javax.swing.JProgressBar
import javax.swing.JScrollPane
import javax.swing.JTextField
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.UIManager
import javax.imageio.ImageIO
import kotlin.concurrent.thread
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    // --shot-link <输出png>：内部自检用，把公网直链弹窗离屏画成一张图
    if (args.firstOrNull() == "--shot-link") {
        val outPng = args.getOrNull(1) ?: "D:\\文件盒子\\link-shot.png"
        System.setProperty("sun.java2d.uiScale", "1")
        val shotPort = args.getOrNull(3)?.toIntOrNull() ?: 9334
        val srv = LinkShareServer(shotPort)
        srv.start()
        val file = File("D:\\文件盒子\\linktest\\hello.txt")
        val dir = File("D:\\文件盒子\\linktest")
        srv.create(file, "1234", 3600_000L)
        srv.create(dir, "5678", 0L).also { it.openV6 = false }
        SwingUtilities.invokeAndWait {
            val dlg = com.lanbox.win.ui.PublicLinkDialog(
                javax.swing.JPanel(), { shotPort }, { srv }, { }
            )
            dlg.setLocation(40, 40)
            dlg.isVisible = true
        }
        val waitMs = args.getOrNull(2)?.toLongOrNull() ?: 1200L
        Thread.sleep(waitMs)
        SwingUtilities.invokeAndWait {
            val dlg = java.awt.Window.getWindows().filterIsInstance<java.awt.Dialog>()
                .firstOrNull { it.title == "公网直链" }
            if (dlg != null) {
                val img = BufferedImage(dlg.width, dlg.height, BufferedImage.TYPE_INT_ARGB)
                val g = img.createGraphics()
                dlg.printAll(g)
                g.dispose()
                javax.imageio.ImageIO.write(img, "png", File(outPng))
                println("SHOT=$outPng ${dlg.width}x${dlg.height}")
                dlg.dispose()
            }
        }
        srv.stop()
        kotlin.system.exitProcess(0)
        return
    }
    // --probe-urls <url>...：命令行测各地址可达性（自检用，不开界面）
    val pu = args.indexOfFirst { it.equals("--probe-urls", true) }
    if (pu >= 0) {
        println("PUB6=" + com.lanbox.win.net.PublicNet.publicIpv6())
        println("PUB4=" + com.lanbox.win.net.PublicNet.publicIpv4())
        println("IPS=" + com.lanbox.win.net.PublicNet.globalIpv6().joinToString(",") { it.address })
        args.drop(pu + 1).filter { it.startsWith("http") }.forEach { u ->
            val r = com.lanbox.win.net.Reach.ping(u)
            println("PROBE ok=${r.ok} ms=${r.ms} note=${r.note} host=${com.lanbox.win.net.Reach.hostOf(u)} ping=${com.lanbox.win.net.Reach.pingUrl(u)}")
        }
        kotlin.system.exitProcess(0)
    }
    // --selftest-link <路径> [端口]：内部自检（不开界面，起直链服务后把各场景的令牌打出来）
    val st = args.indexOfFirst { it.equals("--selftest-link", true) }
    if (st >= 0) {
        val target = File(args.getOrElse(st + 1) { "." })
        val port = args.getOrNull(st + 2)?.toIntOrNull() ?: 9334
        val fileTarget = if (target.isDirectory)
            target.listFiles()?.firstOrNull { it.isFile } ?: target else target
        val srv = LinkShareServer(port)
        println("V6LIST=" + com.lanbox.win.net.PublicNet.globalIpv6().joinToString(",") { it.address })
        val ok = srv.start()
        println("start=$ok v4=${srv.boundV4} v6=${srv.boundV6} err=${srv.lastError}")
        val withCode = srv.create(fileTarget, "1234", 3600_000L)
        val noCode = srv.create(fileTarget, "", 3600_000L)
        val expired = srv.create(fileTarget, "5678", 1L)
        val dir = if (target.isDirectory) srv.create(target, "1234", 3600_000L) else null
        val off = srv.create(fileTarget, "", 3600_000L).also { it.enabled = false }
        // 逐路开关自检用的三条：只关局域网 / 只关 IPv6 / 只关公网 IPv4
        val lanOff = srv.create(fileTarget, "", 3600_000L).also { it.openLan = false }
        val v6Off = srv.create(fileTarget, "", 3600_000L).also { it.openV6 = false }
        val v4Off = srv.create(fileTarget, "", 3600_000L).also { it.openV4 = false }
        println("FILE=${withCode.token}")
        println("NOCODE=${noCode.token}")
        println("EXPIRED=${expired.token}")
        println("DIR=${dir?.token ?: "-"}")
        println("OFF=${off.token}")
        println("LANOFF=${lanOff.token}")
        println("V6OFF=${v6Off.token}")
        println("V4OFF=${v4Off.token}")
        // 存档往返自检：存进去再读出来，条数与令牌要对得上（测完把原有数据写回）
        runCatching {
            val prev = com.lanbox.win.net.LinkStore.load()
            com.lanbox.win.net.LinkStore.save(srv.list())
            val back = com.lanbox.win.net.LinkStore.load()
            println("STORE=${back.size}/${srv.list().size} tokenOk=${back.any { it.token == withCode.token }} codeOk=${back.any { it.code == "1234" }} lanOffOk=${back.any { it.token == lanOff.token && !it.openLan && it.openV4 && it.openV6 }}")
            com.lanbox.win.net.LinkStore.save(prev)
        }
        Thread.sleep(300_000L)
        return
    }
    // 高清屏适配：声明进程 DPI 感知 + 打开 Swing 的 UI 缩放，字体按矢量放大不发虚
    System.setProperty("sun.java2d.dpiaware", "true")
    System.setProperty("sun.java2d.uiScale.enabled", "true")
    System.setProperty("awt.useSystemAAFontSettings", "on")
    System.setProperty("swing.aatext", "true")
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
    // 弹窗、输入框等系统组件也用统一字体，避免忽大忽小
    runCatching {
        UIManager.put("OptionPane.messageFont", uiFont(13f))
        UIManager.put("OptionPane.buttonFont", uiFont(12.5f))
        UIManager.put("TextField.font", uiFont(13f))
        UIManager.put("PasswordField.font", uiFont(13f))
        UIManager.put("ComboBox.font", uiFont(13f))
        UIManager.put("CheckBox.font", uiFont(12.5f))
        UIManager.put("Label.font", uiFont(13f))
        UIManager.put("Button.font", uiFont(12.5f))
        UIManager.put("List.font", uiFont(13f))
    }
    // --tray：开机自启走这条路，窗口不弹出来，直接缩到托盘并提示一句
    val silent = args.any { it.equals("--tray", true) || it.equals("--minimized", true) }
    SwingUtilities.invokeLater {
        val frame = MainFrame()
        frame.startInTray = silent
        frame.isVisible = !silent
        frame.installTray()
        if (silent) frame.notifyBackground()
    }
}

/** 递归刷新，解决「操作后界面不更新、来回切页面才刷新」的问题 */
fun refreshDeep(c: Component?) {
    if (c == null) return
    if (c is Container) {
        c.revalidate()
        c.repaint()
        c.components.forEach { refreshDeep(it) }
    }
    c.revalidate()
    c.repaint()
}

class MainFrame : JFrame("文件盒子 — 局域网文件共享") {

    private val cards = JPanel(CardLayout())
    private val serversBox = JPanel()
    private var serverList = ServerStore.load()

    private val tabServers = GlassButton("服务器", primary = true)
    private val tabShare = GlassButton("我的共享", primary = false)
    private val tabTransfers = GlassButton("传输 0", primary = false)

    /** 由 --tray 决定：启动后不弹窗，只留托盘图标 */
    var startInTray = false
    private var tray: TrayIcon? = null

    val shareInfo = label("未启动", 12f, TEXT_SUB)
    var ftpServerRef: FtpServer? = null
    var webServerRef: WebServer? = null
    /** 公网直链服务（单文件 / 单文件夹），第一次生成链接时才启动 */
    var linkServer: LinkShareServer? = null
    private var browsePanel: BrowsePanel? = null
    private var sharePanel: SharePanel? = null
    private var transfersPanel: TransfersPanel? = null

    val transfers = TransferManager { refreshTransferTab() }

    init {
        defaultCloseOperation = EXIT_ON_CLOSE
        // 窗口图标（任务栏 / Alt+Tab / 标题栏）与托盘图标统一用品牌图标
        runCatching {
            setIconImages(listOf(brandIcon(256), brandIcon(64), brandIcon(48), brandIcon(32), brandIcon(16)))
        }
        // 窗口大小按屏幕可用区域自适应，小屏不溢出、大屏不显得太小
        val screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        val winW = (screen.width * 0.90).toInt().coerceIn(1080, 1720)
        val winH = (screen.height * 0.92).toInt().coerceIn(700, 1120)
        minimumSize = Dimension(Math.min(980, winW), Math.min(660, winH))
        setSize(winW, winH)
        setLocationRelativeTo(null)
        contentPane = GlassRoot(BorderLayout())

        contentPane.add(buildHeader(), BorderLayout.NORTH)
        cards.isOpaque = false
        cards.add(buildServersPanel(), "servers")
        sharePanel = SharePanel(this)
        cards.add(sharePanel!!, "share")
        transfersPanel = TransfersPanel(this)
        cards.add(transfersPanel!!, "transfers")
        contentPane.add(cards, BorderLayout.CENTER)
        switchTab(0)

        // 传输进度每 300ms 刷新一次
        Timer(300) { transfersPanel?.tick(); refreshTransferTab() }.start()

        // 勾了开机自启就直接把共享服务拉起来
        SwingUtilities.invokeLater { sharePanel?.autoStartIfNeeded() }
    }

    /** 托盘图标：右击有菜单，左键双击回到窗口；没桌面环境时静默跳过 */
    fun installTray() {
        if (!SystemTray.isSupported() || tray != null) return
        val img = runCatching { brandIcon(32) }.getOrNull() ?: return
        val popup = PopupMenu()
        val open = MenuItem("打开面板")
        open.addActionListener { showFromTray() }
        val startItem = MenuItem("启动共享")
        startItem.addActionListener {
            SwingUtilities.invokeLater {
                switchTab(1)
                showFromTray()
                sharePanel?.autoStartIfNeeded()
            }
        }
        val quit = MenuItem("退出")
        quit.addActionListener {
            val current: TrayIcon? = tray
            if (current != null) {
                runCatching { SystemTray.getSystemTray().remove(current) }
                tray = null
            }
            exitProcess(0)
        }
        popup.add(open)
        popup.add(startItem)
        popup.addSeparator()
        popup.add(quit)
        val icon = TrayIcon(img, "文件盒子 · 局域网文件共享", popup).apply {
            isImageAutoSize = true
            addActionListener {
                if (it.actionCommand == "双击" || true) showFromTray()
            }
        }
        runCatching { SystemTray.getSystemTray().add(icon) }.onSuccess { tray = icon }
    }

    private fun showFromTray() {
        SwingUtilities.invokeLater {
            isVisible = true
            extendedState = JFrame.NORMAL
            toFront()
            requestFocus()
        }
    }

    /** 静默托盘提示：MessageType.NONE 不带系统提示音 */
    fun notifyBackground() {
        val icon = tray ?: return
        runCatching {
            icon.displayMessage(
                "文件盒子已后台启动",
                "共享服务已在后台运行，双击托盘图标可打开面板。",
                TrayIcon.MessageType.NONE
            )
        }
    }

    /** 托盘图标 / 窗口图标：优先用打包进 jar 的 icon.png（品牌图标），缺失时退回代码绘制 */
    private fun brandIcon(dim: Int): BufferedImage {
        runCatching {
            javaClass.getResourceAsStream("/icon.png")?.use { ins ->
                ImageIO.read(ins)?.let { src ->
                    val img = BufferedImage(dim, dim, BufferedImage.TYPE_INT_ARGB)
                    val g2 = img.createGraphics()
                    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                    g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                    g2.drawImage(src, 0, 0, dim, dim, null)
                    g2.dispose()
                    return img
                }
            }
        }
        return trayImage(dim)
    }

    /** 兜底托盘图标：深色圆角底 + 青色盒盖，靠代码画，不依赖外部图片 */
    private fun trayImage(size: Int = 32): BufferedImage {
        val k = size / 32.0
        fun s(v: Int) = Math.round(v * k).toInt()
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.color = Color(0x0B, 0x1A, 0x2E)
        g.fillRoundRect(0, 0, size, size, s(10), s(10))
        g.color = Color(0x35, 0xD6, 0xE8)
        g.fillRoundRect(s(6), s(12), s(20), s(13), s(4), s(4))
        g.color = Color(0x0B, 0x1A, 0x2E)
        g.fillRect(s(6), s(17), s(20), Math.max(1, s(3)))
        g.color = Color(0x8A, 0xE6, 0xF2)
        g.fillRoundRect(s(10), s(6), s(12), s(5), s(3), s(3))
        g.dispose()
        return img
    }

    private fun buildHeader(): JPanel {
        // 外层留边距：让玻璃顶栏像一块浮岛浮在壁纸上
        val outer = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(18, 30, 6, 30)
        }
        val bar = GlassBar(corner = 32).apply {
            border = BorderFactory.createEmptyBorder(12, 16, 12, 16)
        }
        val titles = JPanel(BorderLayout(12, 0)).apply {
            isOpaque = false
            add(BrandBadge(40), BorderLayout.WEST)
            add(JPanel().apply {
                isOpaque = false
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                add(label("文件盒子", 27f, TEXT_MAIN, true))
                add(Box.createVerticalStrut(3))
                add(label("FTP · FTPS · SMB 一体客户端 + 本机共享（Windows 版）", 12.5f, TEXT_SUB))
            }, BorderLayout.CENTER)
        }
        val tabs = JPanel(FlowLayout(FlowLayout.RIGHT, 10, 4)).apply {
            isOpaque = false
            add(tabServers)
            add(tabShare)
            add(tabTransfers)
        }
        tabServers.addActionListener { switchTab(0) }
        tabShare.addActionListener { switchTab(1) }
        tabTransfers.addActionListener { switchTab(2) }

        bar.add(titles, BorderLayout.WEST)
        bar.add(tabs, BorderLayout.EAST)
        outer.add(bar, BorderLayout.CENTER)
        return outer
    }

    private var currentTab = 0

    private fun switchTab(index: Int) {
        currentTab = index
        (cards.layout as CardLayout).show(
            cards,
            when (index) {
                0 -> "servers"
                1 -> "share"
                else -> "transfers"
            }
        )
        listOf(tabServers, tabShare, tabTransfers).forEachIndexed { i, b ->
            // 分段控件：选中的那一段走青紫渐变主按钮样式
            b.setPrimary(i == index)
            b.foreground = if (i == index) onPrimary() else TEXT_MAIN
            b.repaint()
        }
        if (index == 1) sharePanel?.refreshStatus()
        if (index == 2) transfersPanel?.rebuild()
        refreshDeep(cards)
    }

    private fun refreshTransferTab() {
        val n = transfers.activeCount
        tabTransfers.text = "传输 $n"
        tabTransfers.repaint()
        if (currentTab == 2) transfersPanel?.tick()
    }

    // ---------------- 服务器列表 ----------------

    private fun buildServersPanel(): JPanel {
        val outer = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(8, 34, 30, 34)
        }

        serversBox.apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
        }
        val scroll = com.lanbox.win.ui.GlassScrollPane(serversBox).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder()
            viewport.isOpaque = false
            verticalScrollBar.unitIncrement = 18
            horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
        }

        val bottom = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(14, 0, 0, 0)
        }
        val addBtn = GlassButton("手动输入", primary = true).apply {
            addActionListener { AddServerDialog(this@MainFrame).isVisible = true }
        }
        val pasteBtn = GlassButton("粘贴连接串", small = true).apply {
            toolTipText = "手机上「App 连接」二维码里那串 lanbox:// 开头的文字，贴进来就能建档"
            addActionListener { pasteLink() }
        }
        val nearby = NearbyDevices { peer ->
            AddServerDialog(
                this@MainFrame,
                prefill = ServerConfig(
                    id = java.util.UUID.randomUUID().toString(),
                    name = peer.name,
                    type = if (peer.tls) "ftps" else "ftp",
                    host = peer.host,
                    port = peer.port,
                    user = "",
                    password = "",
                    path = ""
                )
            ).isVisible = true
        }
        nearby.alignmentX = LEFT_ALIGNMENT
        bottom.add(JPanel(FlowLayout(FlowLayout.LEFT, 10, 0)).apply {
            isOpaque = false
            add(addBtn)
            add(pasteBtn)
        }, BorderLayout.WEST)
        bottom.add(nearby, BorderLayout.CENTER)

        outer.add(scroll, BorderLayout.CENTER)
        outer.add(bottom, BorderLayout.SOUTH)

        refreshServerList()
        return outer
    }

    /** 粘贴手机端的 lanbox:// 连接串，解析后直接弹窗确认 */
    private fun pasteLink() {
        val text = com.lanbox.win.ui.Dialogs.text(
            this, "粘贴连接串", "把手机「App 连接」二维码里那串文字粘到这里",
            hint = "形如 lanbox://ftps@192.168.1.5:9333?u=123"
        )
        if (text.isNullOrBlank()) return
        val parsed = ShareLink.parse(text)
        if (parsed == null) {
            com.lanbox.win.ui.Dialogs.info(this, "解析失败", "这不是有效的连接串，需要以 lanbox:// 开头")
            return
        }
        AddServerDialog(
            this,
            prefill = ServerConfig(
                id = java.util.UUID.randomUUID().toString(),
                name = parsed.name,
                type = if (parsed.type == "ftps") "ftps" else "ftp",
                host = parsed.host,
                port = parsed.port,
                user = parsed.user,
                password = parsed.password,
                path = ""
            )
        ).isVisible = true
    }

    fun refreshServerList() {
        serverList = ServerStore.load()
        serversBox.removeAll()
        if (serverList.isEmpty()) {
            val empty = GlassPanel(corner = 22, padding = 26).apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                alignmentX = LEFT_ALIGNMENT
                add(label("还没有服务器", 22f, TEXT_MAIN, true))
                add(Box.createVerticalStrut(8))
                add(label("点左下角「手动输入」填地址，或从左侧「附近设备」直接点一台", 13f, TEXT_SUB))
                add(Box.createVerticalStrut(16))
                listOf(
                    "FTP · FTPS　　端口默认 21，FTPS 会自动升级加密（自签证书也支持）",
                    "SMB　　　　 端口默认 445，路径填共享文件夹名，例如 share",
                    "本机共享　　 切到「我的共享」，一键把这台电脑的文件夹共享给手机"
                ).forEach { line ->
                    add(label(line, 13f, TEXT_SUB))
                    add(Box.createVerticalStrut(9))
                }
                maximumSize = Dimension(Int.MAX_VALUE, 210)
            }
            serversBox.add(Box.createVerticalGlue())
            serversBox.add(empty)
            serversBox.add(Box.createVerticalGlue())
        }
        serverList.forEach { cfg ->
            serversBox.add(ServerCard(cfg, this).also { it.alignmentX = LEFT_ALIGNMENT })
            serversBox.add(Box.createVerticalStrut(10))
        }
        refreshDeep(serversBox)
        refreshDeep(serversBox.parent)
    }

    fun openServer(cfg: ServerConfig) {
        browsePanel?.let { cards.remove(it) }
        val panel = BrowsePanel(cfg, this)
        browsePanel = panel
        cards.add(panel, "browse")
        (cards.layout as CardLayout).show(cards, "browse")
        refreshDeep(cards)
    }

    fun backToServers() {
        browsePanel?.closeClient()
        browsePanel?.let { cards.remove(it) }
        browsePanel = null
        switchTab(0)
    }
}

/** 服务器一行卡片 */
private class ServerCard(private val cfg: ServerConfig, private val frame: MainFrame) : GlassPanel(corner = 20, padding = 16) {

    init {
        layout = BorderLayout()
        maximumSize = Dimension(Int.MAX_VALUE, 100)
        preferredSize = Dimension(800, 86)

        val texts = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(label(cfg.name, 15f, TEXT_MAIN, true))
            add(Box.createVerticalStrut(3))
            val addrRow = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                isOpaque = false
                alignmentX = LEFT_ALIGNMENT
                add(label("${cfg.typeLabel} · ${cfg.address}" + if (cfg.path.isNotBlank()) " · ${cfg.path}" else "", 11f, TEXT_SUB))
                add(copyLink(cfg.address))
            }
            add(addrRow)
            if (cfg.user.isNotBlank()) add(label("账号 ${cfg.user} · 密码已加密保存", 10f, TEXT_SUB))
        }

        val open = GlassButton("连接", small = true).apply {
            addActionListener { frame.openServer(cfg) }
        }
        val edit = GlassButton("修改", small = true).apply {
            addActionListener { AddServerDialog(frame, cfg).isVisible = true }
        }
        val del = GlassButton("删除", small = true).apply {
            foreground = WARN
            addActionListener {
                ServerStore.remove(cfg.id)
                frame.refreshServerList()
            }
        }
        val actions = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0)).apply {
            isOpaque = false
            add(open)
            add(edit)
            add(del)
        }

        add(texts, BorderLayout.CENTER)
        add(actions, BorderLayout.EAST)
    }
}

/** 添加 / 修改服务器对话框：传入 existing 即为修改模式（预填原值、保留 id） */
class AddServerDialog(
    private val frame: MainFrame,
    private val existing: ServerConfig? = null,
    /** 从二维码 / 附近设备带过来的预填值，不算「修改」，保存时新建一条 */
    private val prefill: ServerConfig? = null
) :
    javax.swing.JDialog(frame, if (existing == null) "添加服务器" else "修改服务器", true) {

    private val nameField = FieldRow("名称", "家里的 NAS")
    private val hostField = FieldRow("地址", "192.168.1.10")
    private val portField = FieldRow("端口", "21")
    private val userField = FieldRow("用户名", "可留空")
    private val passField = FieldRow("密码", "可选", secret = true)
    private val pathField = FieldRow("起始目录 / SMB 共享名", "如 /backup 或 share")
    private var type = "ftp"
    private val typeButtons = LinkedHashMap<String, GlassButton>()

    /** 切换协议：同步端口默认值，并把选中项点亮 */
    private fun selectType(value: String) {
        type = value
        if (value == "smb" && portField.value() == "21") portField.setValue("445")
        if (value != "smb" && portField.value() == "445") portField.setValue("21")
        typeButtons.forEach { (k, b) -> b.setPrimary(k == value) }
    }

    init {
        // 高度交给内容：字段改紧凑后固定 730 会剩一大片空底
        setLocationRelativeTo(frame)
        portField.setValue("21")
        // 修改模式：把原配置填回各输入框
        (existing ?: prefill)?.let { e ->
            nameField.setValue(e.name); hostField.setValue(e.host); portField.setValue(e.port.toString())
            userField.setValue(e.user); passField.setValue(e.password); pathField.setValue(e.path)
        }

        val panel = GlassRoot(BorderLayout())
        val box = GlassPanel(corner = 22, padding = 20, solid = true).apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
        }

        // 这一行以前没设 alignmentX，BoxLayout 按居中摆，跟上下左对齐的输入框错开半截
        val typeRow = JPanel(FlowLayout(FlowLayout.LEFT, 8, 0)).apply {
            isOpaque = false
            alignmentX = LEFT_ALIGNMENT
            maximumSize = Dimension(Int.MAX_VALUE, 34)
            listOf("ftp" to "FTP", "ftps" to "FTPS", "smb" to "SMB").forEach { (value, text) ->
                val b = GlassButton(text, small = true).apply {
                    addActionListener { selectType(value) }
                }
                typeButtons[value] = b
                add(b)
            }
        }

        val save = GlassButton("保存", primary = true).apply {
            addActionListener {
                if (nameField.value().isBlank() || hostField.value().isBlank()) return@addActionListener
                val cfg = ServerConfig(
                    id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                    name = nameField.value().trim(),
                    type = type,
                    host = hostField.value().trim(),
                    port = portField.value().toIntOrNull() ?: if (type == "smb") 445 else 21,
                    user = userField.value(),
                    password = passField.value(),
                    path = pathField.value().trim()
                )
                if (existing == null) ServerStore.add(cfg) else ServerStore.update(cfg)
                frame.refreshServerList()
                isVisible = false
            }
        }

        box.add(com.lanbox.win.ui.glassDialogHeader(if (existing == null) "添加服务器" else "修改服务器", this))
        box.add(Box.createVerticalStrut(4))
        box.add(nameField)
        box.add(Box.createVerticalStrut(8))
        box.add(label("协议", 11.5f, TEXT_SUB))
        box.add(Box.createVerticalStrut(3))
        box.add(typeRow)
        box.add(Box.createVerticalStrut(8))
        box.add(hostField)
        box.add(Box.createVerticalStrut(8))
        box.add(portField)
        box.add(Box.createVerticalStrut(8))
        box.add(userField)
        box.add(Box.createVerticalStrut(8))
        box.add(passField)
        box.add(Box.createVerticalStrut(8))
        box.add(pathField)
        box.add(Box.createVerticalStrut(16))
        box.add(save)

        val pad = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(16, 16, 16, 16)
            add(box, BorderLayout.CENTER)
        }
        panel.add(pad, BorderLayout.CENTER)
        contentPane = panel
        runCatching { isUndecorated = true }
        pack()
        setSize(470, height.coerceAtLeast(520))
        minimumSize = Dimension(470, 500)
        setLocationRelativeTo(frame)
        selectType(existing?.type ?: prefill?.type ?: "ftp")
    }
}

/** 远程目录浏览（支持勾选 / 全选后批量下载、批量删除） */
class BrowsePanel(private val cfg: ServerConfig, private val frame: MainFrame) : JPanel(BorderLayout()) {

    private val pathLabel = label("/", 11f, TEXT_SUB)
    private val statusLabel = label("连接中…", 11.5f, MINT)
    private val listBox = JPanel()
    private val scroll: JScrollPane
    private var client: RemoteClient? = null
    private var path: String = cfg.path.trim().trim('/')
    private val rows = ArrayList<RemoteEntry>()

    // ---- 多选状态 ----
    private val selected = LinkedHashSet<String>()
    private val rowChecks = HashMap<String, JCheckBox>()
    private var bulkSelect = false
    private val selectAllBox = JCheckBox("全选")
    private val selSummary = label("", 11f, TEXT_SUB)
    private val downloadSelBtn = GlassButton("下载选中", primary = true, small = true)
    private val deleteSelBtn = GlassButton("删除选中", small = true)

    init {
        isOpaque = false
        border = BorderFactory.createEmptyBorder(8, 34, 30, 34)

        val top = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(0, 0, 10, 0)
        }
        val left = JPanel(FlowLayout(FlowLayout.LEFT, 10, 0)).apply {
            isOpaque = false
            add(GlassButton("← 返回", small = true).apply { addActionListener { frame.backToServers() } })
            add(label(cfg.name, 14f, TEXT_MAIN, true))
        }
        val right = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0)).apply {
            isOpaque = false
            add(GlassButton("刷新", small = true).apply { addActionListener { load(path) } })
            add(GlassButton("新建目录", small = true).apply { addActionListener { createFolder() } })
            add(GlassButton("上传文件", small = true, primary = true).apply { addActionListener { upload() } })
        }
        top.add(left, BorderLayout.WEST)
        top.add(right, BorderLayout.EAST)

        // BoxLayout 的 target 必须是它自己要管的那只容器；写成 BoxLayout(this…) 会绑到 BrowsePanel 上，
        // 容器一布局就抛 AWTError(BoxLayout can't be shared)，面板构造到一半就崩 —— 表现就是「点连接没反应」
        val info = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            alignmentX = LEFT_ALIGNMENT
            add(pathLabel)
            add(Box.createVerticalStrut(2))
            add(statusLabel)
        }
        pathLabel.alignmentX = LEFT_ALIGNMENT
        statusLabel.alignmentX = LEFT_ALIGNMENT

        selectAllBox.apply {
            isOpaque = false
            font = uiFont(11.5f)
            foreground = TEXT_MAIN
            cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
            addActionListener { toggleSelectAll(selectAllBox.isSelected) }
        }
        downloadSelBtn.addActionListener { downloadSelected() }
        deleteSelBtn.addActionListener { deleteSelected() }
        val selBar = JPanel(FlowLayout(FlowLayout.LEFT, 10, 2)).apply {
            isOpaque = false
            alignmentX = LEFT_ALIGNMENT
            add(selectAllBox)
            add(downloadSelBtn)
            add(deleteSelBtn)
            add(selSummary)
        }
        info.add(Box.createVerticalStrut(6))
        info.add(selBar)
        info.border = BorderFactory.createEmptyBorder(0, 0, 10, 0)

        listBox.apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
        }
        scroll = com.lanbox.win.ui.GlassScrollPane(listBox).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder()
            viewport.isOpaque = false
            verticalScrollBar.unitIncrement = 18
            horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
        }

        // 顶栏（返回 / 刷新 / 上传…）与路径状态分上下两层，不能都塞进 NORTH（后加的会把先加的顶掉）
        val north = JPanel(BorderLayout()).apply {
            isOpaque = false
            add(top, BorderLayout.NORTH)
            add(info, BorderLayout.SOUTH)
        }
        info.border = BorderFactory.createEmptyBorder(0, 0, 8, 0)
        add(north, BorderLayout.NORTH)
        add(scroll, BorderLayout.CENTER)

        updateSelectionUi()
        connect()
    }

    fun closeClient() {
        runCatching { client?.close() }
        client = null
    }

    private fun connect() {
        statusLabel.text = "连接中…"
        statusLabel.foreground = TEXT_SUB
        thread(isDaemon = true) {
            val result = runCatching {
                val c: RemoteClient = if (cfg.type == "smb") SmbRemote(cfg) else FtpRemote(cfg)
                c.connect()
                c
            }
            SwingUtilities.invokeLater {
                result.onSuccess {
                    client = it
                    load(path)
                }.onFailure {
                    statusLabel.foreground = WARN
                    statusLabel.text = "连接失败：${it.message}"
                }
            }
        }
    }

    private fun load(target: String) {
        val c = client ?: return
        statusLabel.foreground = TEXT_SUB
        statusLabel.text = "读取目录 ${if (target.isEmpty()) "/" else target} …"
        thread(isDaemon = true) {
            val res = runCatching { c.list(target) }
            SwingUtilities.invokeLater {
                res.onSuccess {
                    path = target
                    rows.clear()
                    rows.addAll(it)
                    renderRows()
                    pathLabel.text = "/" + path
                    statusLabel.foreground = MINT
                    statusLabel.text = "共 ${it.size} 项"
                }.onFailure {
                    statusLabel.foreground = WARN
                    statusLabel.text = "读取失败：${it.message}"
                }
                refreshDeep(this)
            }
        }
    }

    private fun renderRows() {
        listBox.removeAll()
        selected.clear()
        rowChecks.clear()
        bulkSelect = true
        selectAllBox.isSelected = false
        bulkSelect = false

        if (path.isNotEmpty()) {
            val upRow = SimpleRow("↑  上级目录", "", CYAN) {
                val parent = if (path.contains('/')) path.substringBeforeLast('/') else ""
                load(parent)
            }
            listBox.add(upRow)
            listBox.add(Box.createVerticalStrut(8))
        }

        rows.forEach { entry ->
            val title = entry.name
            val sub = if (entry.isDir) "文件夹" else humanSize(entry.size)
            val row = SimpleRow(title, sub, if (entry.isDir) CYAN else TEXT_MAIN, checkable = true) {
                if (entry.isDir) {
                    load(if (path.isEmpty()) entry.name else "$path/${entry.name}")
                } else {
                    download(entry)
                }
            }
            row.setDelete { confirmDelete(entry) }
            val cb = row.checkBox
            if (cb != null) {
                cb.addItemListener {
                    if (bulkSelect) return@addItemListener
                    if (cb.isSelected) selected.add(entry.name) else selected.remove(entry.name)
                    updateSelectionUi()
                }
                rowChecks[entry.name] = cb
            }
            listBox.add(row)
            listBox.add(Box.createVerticalStrut(8))
        }
        if (rows.isEmpty()) listBox.add(label("这个目录是空的", 12f, TEXT_SUB))
        refreshDeep(listBox)
        refreshDeep(scroll)
        updateSelectionUi()
    }

    /** 同步「全选」框和两个批量按钮的文字/状态 */
    private fun updateSelectionUi() {
        val files = rows.count { !it.isDir && it.name in selected }
        val dirs = rows.count { it.isDir && it.name in selected }
        val n = files + dirs
        selSummary.text = when {
            rows.isEmpty() -> ""
            n == 0 -> "勾选右侧方框可多选，再批量下载或删除"
            else -> "已选 $n 项" + if (dirs > 0) "（其中 $dirs 个文件夹）" else ""
        }
        downloadSelBtn.text = if (files > 0) "下载选中 ($files)" else "下载选中"
        deleteSelBtn.text = if (n > 0) "删除选中 ($n)" else "删除选中"
        if (!bulkSelect) selectAllBox.isSelected = rows.isNotEmpty() && rows.all { it.name in selected }
        selSummary.repaint()
        selectAllBox.repaint()
    }

    private fun toggleSelectAll(on: Boolean) {
        bulkSelect = true
        if (on) rows.forEach { selected.add(it.name) } else selected.clear()
        rowChecks.values.forEach { it.isSelected = on }
        bulkSelect = false
        updateSelectionUi()
    }

    private fun upload() {
        val chooser = JFileChooser().apply { isMultiSelectionEnabled = true }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return
        val files = chooser.selectedFiles ?: return
        val remoteDir = path
        val submitted = files.map { f ->
            val remote = if (remoteDir.isEmpty()) f.name else "$remoteDir/${f.name}"
            val t = frame.transfers.submit(cfg, "UP", remote, f, f.length(), f.name)
            registerAutoRefresh(t)
            t
        }
        statusLabel.foreground = MINT
        statusLabel.text = "已加入传输队列 ${submitted.size} 项，进度见「传输」页"
    }

    private fun registerAutoRefresh(t: TransferTask) {
        if (t.direction != "UP") return
        thread(isDaemon = true) {
            while (t.status != TransferStatus.DONE && t.status != TransferStatus.FAILED &&
                t.status != TransferStatus.CANCELLED
            ) {
                Thread.sleep(500)
            }
            if (t.status == TransferStatus.DONE) {
                SwingUtilities.invokeLater { load(path) }
            }
        }
    }

    private fun download(entry: RemoteEntry) {
        val home = File(System.getProperty("user.home"), "Downloads").let { if (it.isDirectory) it else File(System.getProperty("user.home")) }
        val chooser = JFileChooser(home).apply {
            selectedFile = File(entry.name)
            dialogTitle = "保存到"
        }
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return
        val target = chooser.selectedFile ?: return
        val remote = if (path.isEmpty()) entry.name else "$path/${entry.name}"
        frame.transfers.submit(cfg, "DOWN", remote, target, entry.size, entry.name)
        statusLabel.foreground = MINT
        statusLabel.text = "已加入传输队列，进度见「传输」页"
    }

    /** 批量下载：选一个文件夹，把勾选的文件全存进去 */
    private fun downloadSelected() {
        val files = rows.filter { !it.isDir && it.name in selected }
        if (files.isEmpty()) {
            statusLabel.foreground = WARN
            statusLabel.text = if (selected.isEmpty()) "先在右侧方框勾选要下载的文件"
            else "选中的都是文件夹：批量下载只支持文件，文件夹请点进去单独下"
            return
        }
        val home = File(System.getProperty("user.home"), "Downloads").let { if (it.isDirectory) it else File(System.getProperty("user.home")) }
        val chooser = JFileChooser(home).apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            dialogTitle = "把选中的 ${files.size} 个文件保存到…"
        }
        if (chooser.showDialog(this, "保存到此处") != JFileChooser.APPROVE_OPTION) return
        val dir = chooser.selectedFile ?: return
        if (!dir.isDirectory) return
        files.forEach { entry ->
            val remote = if (path.isEmpty()) entry.name else "$path/${entry.name}"
            frame.transfers.submit(cfg, "DOWN", remote, File(dir, entry.name), entry.size, entry.name)
        }
        statusLabel.foreground = MINT
        statusLabel.text = "已加入下载队列 ${files.size} 项 → ${dir.absolutePath}（进度见「传输」页）"
    }

    /** 批量删除：确认后逐个删，失败的列出来但不打断其它项 */
    private fun deleteSelected() {
        val list = rows.filter { it.name in selected }
        if (list.isEmpty()) {
            statusLabel.foreground = WARN
            statusLabel.text = "先在右侧方框勾选要删除的条目"
            return
        }
        val preview = list.take(6).joinToString("、") { it.name } + if (list.size > 6) " 等" else ""
        val ok = com.lanbox.win.ui.Dialogs.confirm(this, "确认批量删除", "删除选中的 ${list.size} 项？\n$preview", "删除")
        if (!ok) return
        val c = client ?: return
        statusLabel.foreground = TEXT_SUB
        statusLabel.text = "正在删除 ${list.size} 项…"
        thread(isDaemon = true) {
            var okCount = 0
            val errors = ArrayList<String>()
            list.forEach { entry ->
                val remote = if (path.isEmpty()) entry.name else "$path/${entry.name}"
                runCatching { c.delete(remote, entry.isDir) }
                    .onSuccess { okCount++ }
                    .onFailure { errors.add("${entry.name}（${it.message ?: "失败"}）") }
            }
            SwingUtilities.invokeLater {
                statusLabel.foreground = if (errors.isEmpty()) MINT else WARN
                statusLabel.text = if (errors.isEmpty()) "已删除 $okCount 项"
                else "已删除 $okCount 项，失败 ${errors.size} 项：${errors.first()}"
                load(path)
                refreshDeep(this)
            }
        }
    }

    private fun createFolder() {
        val name = com.lanbox.win.ui.Dialogs.text(this, "新建目录", "目录名称", "新建文件夹")
        if (name.isNullOrBlank()) return
        val c = client ?: return
        val remote = if (path.isEmpty()) name else "$path/$name"
        thread(isDaemon = true) {
            val res = runCatching { c.mkdir(remote) }
            SwingUtilities.invokeLater {
                res.onSuccess {
                    statusLabel.foreground = MINT
                    statusLabel.text = "已创建 $name"
                    load(path)
                }.onFailure {
                    statusLabel.foreground = WARN
                    statusLabel.text = "新建失败：${it.message}"
                }
                refreshDeep(this)
            }
        }
    }

    private fun confirmDelete(entry: RemoteEntry) {
        val ok = com.lanbox.win.ui.Dialogs.confirm(this, "确认删除", "删除「${entry.name}」？删掉就找不回来了。", "删除")
        if (!ok) return
        val c = client ?: return
        val remote = if (path.isEmpty()) entry.name else "$path/${entry.name}"
        thread(isDaemon = true) {
            val res = runCatching { c.delete(remote, entry.isDir) }
            SwingUtilities.invokeLater {
                res.onSuccess { load(path) }.onFailure {
                    statusLabel.foreground = WARN
                    statusLabel.text = "删除失败：${it.message}"
                }
                refreshDeep(this)
            }
        }
    }
}

/** 一行可点击条目（可带勾选框） */
private class SimpleRow(
    title: String,
    subtitle: String,
    textColor: Color,
    checkable: Boolean = false,
    onClick: () -> Unit
) : GlassPanel(corner = 16, padding = 12) {

    private var deleteAction: (() -> Unit)? = null
    val checkBox: JCheckBox? = if (checkable) JCheckBox().apply {
        isOpaque = false
        border = BorderFactory.createEmptyBorder(0, 0, 0, 10)
        cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
    } else null

    init {
        layout = BorderLayout()
        maximumSize = Dimension(Int.MAX_VALUE, 62)
        preferredSize = Dimension(700, 62)
        cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)

        val texts = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(label(title, 13.5f, textColor, true))
            if (subtitle.isNotEmpty()) {
                add(Box.createVerticalStrut(2))
                add(label(subtitle, 10.5f, TEXT_SUB))
            }
        }
        val delLabel = JLabel("删除").apply {
            font = uiFont(10.5f)
            foreground = WARN
            cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    deleteAction?.invoke()
                }
            })
        }
        if (checkBox != null) add(checkBox, BorderLayout.WEST)
        add(texts, BorderLayout.CENTER)
        add(delLabel, BorderLayout.EAST)

        addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.source === delLabel || e.source === checkBox) return
                onClick()
            }
        })
    }

    fun setDelete(action: () -> Unit) {
        deleteAction = action
    }
}

// ---------------- 我的共享 ----------------

/** 本机共享设置：端口、TLS、共享目录、多账号 */
private class TipBox(lines: List<String>) : JPanel() {
    init {
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        border = BorderFactory.createEmptyBorder(14, 16, 14, 16)
        add(label("小贴士", 12.5f, CYAN, true))
        add(Box.createVerticalStrut(6))
        lines.forEach { l ->
            add(label("· " + l, 12f, TEXT_SUB))
            add(Box.createVerticalStrut(5))
        }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val w = width.toFloat(); val h = height.toFloat()
        val shape = RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, 16f, 16f)
        g2.color = Color(CYAN.red, CYAN.green, CYAN.blue, if (LanTheme.dark) 22 else 18)
        g2.fill(shape)
        g2.color = Color(CYAN.red, CYAN.green, CYAN.blue, if (LanTheme.dark) 60 else 96)
        g2.stroke = BasicStroke(1f)
        g2.draw(shape)
        g2.dispose()
        super.paintComponent(g)
    }
}

class SharePanel(private val frame: MainFrame) : JPanel(BorderLayout()) {

    private var cfg: ShareConfig = ShareStore.load()
    private val portField = FieldRow("端口", "2121")
    private val webPortField = FieldRow("网页端口（浏览器直连）", "8080")
    private val linkPortField = FieldRow("公网直链端口（单文件 / 文件夹）", "9334")
    private val speedField = FieldRow("限速 KB/s（0 = 不限）", "0")
    private val userField = FieldRow("默认账号", "lanbox")
    private val passField = FieldRow("密码", "至少 4 位", secret = true)
    private val tlsBox = JCheckBox("加密传输（FTPS，自签证书）")
    private val autoStartBox = JCheckBox("开机自动启动（并同时开启共享服务）")
    private val publicBox = JCheckBox("允许公网访问（开了 DMZ / 端口映射才需要）")
    private val rootLabel = label("", 10.5f, TEXT_SUB)
    private val info = label("", 12f, MINT)
    private val usersBox = JPanel()
    private val permSection = PermissionSection { list -> cfg = cfg.copy(perms = list) }
    private lateinit var qrCard: QrCard
    private val actionBtn = GlassButton("启动共享", primary = true)
    private val statusArea = JPanel()
    private var users: MutableList<ShareUser> = ArrayList()
    // 公网 IP：只有勾了「允许公网访问」才去查；查不到就明说，不猜
    private var publicIp: String? = null
    private var publicIpBusy = false
    private var publicIpTriedAt = 0L

    init {
        isOpaque = false
        border = BorderFactory.createEmptyBorder(8, 34, 30, 34)

        if (cfg.root.isBlank()) cfg = cfg.copy(root = defaultShareDir().absolutePath)
        users = cfg.users.toMutableList()
        if (users.isEmpty()) users.add(ShareUser("lanbox", randomPass()))
        users = users.map { if (it.password.isBlank()) it.copy(password = randomPass()) else it }.toMutableList()

        portField.setValue(cfg.port.toString())
        webPortField.setValue(cfg.webPort.toString())
        linkPortField.setValue(cfg.linkPort.toString())
        speedField.setValue(cfg.speedKBps.toString())
        permSection.setPerms(cfg.perms)
        userField.setValue(users.first().user)
        passField.setValue(users.first().password.ifBlank { randomPass() })
        tlsBox.isOpaque = false
        tlsBox.alignmentX = LEFT_ALIGNMENT
        tlsBox.font = uiFont(12.5f)
        tlsBox.foreground = TEXT_MAIN
        tlsBox.isSelected = cfg.tls
        autoStartBox.isOpaque = false
        autoStartBox.alignmentX = LEFT_ALIGNMENT
        autoStartBox.font = uiFont(12.5f)
        autoStartBox.foreground = TEXT_MAIN
        autoStartBox.isSelected = cfg.autoStart
        autoStartBox.isEnabled = AutoStart.supported
        autoStartBox.toolTipText = if (AutoStart.supported) "下次开机自动打开文件盒子并开启共享" else "只有安装版 exe 支持开机自启"
        publicBox.isOpaque = false
        publicBox.alignmentX = LEFT_ALIGNMENT
        publicBox.font = uiFont(12.5f)
        publicBox.foreground = TEXT_MAIN
        publicBox.isSelected = cfg.allowPublic
        publicBox.toolTipText = "关闭时只有同一局域网的设备能连；开启后公网 IP 也能访问（记得只给自己用）"
        publicBox.addActionListener {
            cfg = cfg.copy(allowPublic = publicBox.isSelected)
            ShareStore.save(cfg.copy(users = users, port = portField.value().toIntOrNull() ?: cfg.port, tls = tlsBox.isSelected))
            val srv = frame.ftpServerRef
            if (srv != null && srv.running) {
                // allowPublic 是 @Volatile：下一次握手立刻按新值放行 / 拦截，不用重启共享
                srv.allowPublic = publicBox.isSelected
                info.foreground = MINT
                info.text = if (publicBox.isSelected) "已开放公网访问（立即生效）" else "已恢复为仅局域网（立即生效）"
                if (publicBox.isSelected) ensurePublicIp(force = true)
                refreshStatus(force = true)
            } else {
                info.foreground = TEXT_SUB
                info.text = if (publicBox.isSelected) "下次启动共享时开放公网访问" else "下次启动共享时只允许局域网"
            }
        }
        autoStartBox.addActionListener {
            cfg = cfg.copy(autoStart = autoStartBox.isSelected)
            persist()
            val ok = AutoStart.set(autoStartBox.isSelected)
            info.foreground = if (ok) MINT else WARN
            info.text = if (!AutoStart.supported) "当前是源码运行模式，安装版才能设置开机自启"
            else if (ok) (if (autoStartBox.isSelected) "已加入开机启动" else "已取消开机启动")
            else "设置开机启动失败，可手动放进「启动」文件夹"
        }
        rootLabel.text = cfg.root

        usersBox.apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            alignmentX = LEFT_ALIGNMENT
        }
        statusArea.isOpaque = false
        statusArea.layout = BoxLayout(statusArea, BoxLayout.Y_AXIS)
        // v3.3 里这几行没设 alignmentX，BoxLayout 把整个状态块按 0.5 居中摆了，看起来整列都缩进错位
        statusArea.alignmentX = LEFT_ALIGNMENT

        actionBtn.addActionListener { toggleShare() }

        val form = GlassPanel(corner = 26, padding = 26).apply {
            layout = GridBagLayout()
            var row = 0
            val gbc = { w: Double, gapBottom: Int ->
                GridBagConstraints().apply {
                    gridy = row++
                    weightx = w
                    fill = GridBagConstraints.HORIZONTAL
                    anchor = GridBagConstraints.WEST
                    insets = java.awt.Insets(0, 0, gapBottom, 0)
                }
            }
            val addRow: (java.awt.Component) -> Unit = { add(it, gbc(1.0, 10)) }
            val gap: (Int) -> Unit = { add(Box.createVerticalStrut(it), gbc(0.0, 0)) }

            addRow(label("本机共享", 19f, TEXT_MAIN, true))
            addRow(label("把这台电脑的文件夹以 FTP / FTPS 共享给同一局域网的手机、电视。", 13f, TEXT_SUB))
            gap(10)
            addRow(portField)
            addRow(webPortField)
            addRow(label("手机连热点后，浏览器打开 http://本机IP:网页端口 就能上传 / 下载", 10.5f, TEXT_SUB))
            addRow(speedField)
            addRow(label("共享目录", 13f, TEXT_SUB))
            addRow(rootLabel)
            val rootRow = JPanel(FlowLayout(FlowLayout.LEFT, 10, 0)).apply {
                isOpaque = false
                add(GlassButton("选择目录", small = true).apply { addActionListener { chooseRoot() } })
                add(GlassButton("打开目录", small = true).apply {
                    addActionListener { runCatching { java.awt.Desktop.getDesktop().open(File(cfg.root)) } }
                })
            }
            addRow(rootRow)
            addRow(label("登录账号（可多个）", 13f, TEXT_SUB))
            addRow(usersBox)
            addRow(JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                isOpaque = false
                add(GlassButton("＋ 添加账号", small = true).apply { addActionListener { addUser() } })
            })
            add(permSection, gbc(1.0, 8).apply { fill = GridBagConstraints.HORIZONTAL })
            addRow(tlsBox)
            addRow(publicBox)
            addRow(autoStartBox)
            addRow(linkPortField)
            addRow(JPanel(FlowLayout(FlowLayout.LEFT, 8, 0)).apply {
                isOpaque = false
                add(GlassButton("公网直链（单文件 / 文件夹）", small = true).apply {
                    addActionListener { openLinkDialog() }
                })
                add(label("令牌 + 提取码 + 有效期，随时可改 / 可关", 10.5f, TEXT_SUB))
            })
            // 填中部的空白：小贴士玻璃块
            add(TipBox(listOf(
                "手机和电脑连同一个路由器 / WiFi，才能在局域网里互传",
                "传大文件建议勾选「加密传输」（FTPS），速度差别不大",
                "手机端用「文件盒子」App，或系统文件管理器直接填地址"
            )), GridBagConstraints().apply {
                gridy = row++
                weightx = 1.0
                fill = GridBagConstraints.HORIZONTAL
                insets = Insets(4, 0, 0, 0)
            })
            // 弹簧放在按钮上方：按钮与提示贴到卡片底部，整张卡片纵向用满
            add(Box.createVerticalGlue(), GridBagConstraints().apply {
                gridy = row++
                weightx = 1.0
                weighty = 1.0
                fill = GridBagConstraints.BOTH
            })
            gap(8)
            addRow(actionBtn)
            addRow(info)
        }

        val right = GlassPanel(corner = 26, padding = 18).apply {
            // 竖向 GridBag：每个区块各占一行，内容再长也只是往下排，不会互相压字
            layout = GridBagLayout()
            border = BorderFactory.createEmptyBorder(20, 22, 20, 22)
            var gcRow = 0
            fun gb(c: java.awt.Component) {
                add(c, GridBagConstraints().apply {
                    gridx = 0; gridy = gcRow++
                    weightx = 1.0
                    fill = GridBagConstraints.HORIZONTAL
                    anchor = GridBagConstraints.NORTHWEST
                    insets = Insets(0, 0, 0, 0)
                })
            }
            val statusBox = JPanel().apply {
                isOpaque = false
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                alignmentX = LEFT_ALIGNMENT
                add(label("运行状态", 19f, TEXT_MAIN, true).also { it.alignmentX = LEFT_ALIGNMENT })
                add(Box.createVerticalStrut(12))
                add(statusArea)
            }
            val noteBox = JPanel().apply {
                isOpaque = false
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                add(Box.createVerticalStrut(14))
                add(label("安全说明", 15f, TEXT_MAIN, true))
                add(Box.createVerticalStrut(8))
                listOf(
                    "· 默认只允许局域网；打开公网访问后才会接受外网连接",
                    "· 必须密码登录，错误 3 次自动断开",
                    "· 共享目录之外的文件无法访问（路径做了逃逸校验）",
                    "· 开启 FTPS 后控制通道与数据通道都走 TLS",
                    "· 账号和配置用 AES-256/GCM 加密保存在本机"
                ).forEach { line ->
                    add(label(line, 12.5f, TEXT_SUB).also { it.alignmentX = LEFT_ALIGNMENT })
                    add(Box.createVerticalStrut(4))
                }
            }
            qrCard = QrCard(
                webUrl = { "http://${FtpServer.localAddress()}:${webPortField.value().toIntOrNull() ?: 8080}" },
                appLink = { withPwd ->
                    val port = portField.value().toIntOrNull() ?: 2121
                    val u = users.firstOrNull { !it.isAdmin } ?: users.firstOrNull()
                    ShareLink.build(
                        type = if (tlsBox.isSelected) "ftps" else "ftp",
                        host = FtpServer.localAddress(),
                        port = port,
                        user = u?.user ?: "lanbox",
                        name = "这台电脑",
                        webPort = webPortField.value().toIntOrNull() ?: 8080,
                        password = if (withPwd) (u?.password ?: "") else ""
                    )
                }
            ) { msg, ok ->
                info.foreground = if (ok) MINT else WARN
                info.text = msg
            }
            val qrWrap = JPanel().apply {
                isOpaque = false
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                alignmentX = LEFT_ALIGNMENT
                add(Box.createVerticalStrut(18))
                add(label("扫码连接", 15f, TEXT_MAIN, true).also { it.alignmentX = LEFT_ALIGNMENT })
                add(Box.createVerticalStrut(8))
                add(qrCard)
            }
            gb(statusBox)
            gb(qrWrap)
            gb(noteBox)
            // 底部弹簧：内容不满一屏时贴顶，满屏则正常工作
            add(Box.createVerticalGlue(), GridBagConstraints().apply {
                gridx = 0; gridy = gcRow
                weightx = 1.0; weighty = 1.0
                fill = GridBagConstraints.BOTH
            })
        }

        // 两栏按比例拉伸：整个窗口高度都用上
        val row = JPanel(GridBagLayout()).apply { isOpaque = false }
        val formScroll = com.lanbox.win.ui.GlassScrollPane(form).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder()
            viewport.isOpaque = false
            horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
            verticalScrollBar.unitIncrement = 18
        }
        val rightScroll = com.lanbox.win.ui.GlassScrollPane(right).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder()
            viewport.isOpaque = false
            horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
            verticalScrollBar.unitIncrement = 18
        }
        row.add(formScroll, GridBagConstraints().apply {
            gridx = 0; gridy = 0
            weightx = 0.54; weighty = 1.0
            fill = GridBagConstraints.BOTH
            insets = java.awt.Insets(0, 0, 0, 18)
        })
        row.add(rightScroll, GridBagConstraints().apply {
            gridx = 1; gridy = 0
            weightx = 0.46; weighty = 1.0
            fill = GridBagConstraints.BOTH
        })
        add(row, BorderLayout.CENTER)

        rebuildUsers()
        refreshStatus()
        // 在线连接每 1.5 秒刷新一次
        Timer(1500) { refreshStatus() }.start()
    }

    /** 开机自启时把共享服务一并拉起来 */
    fun autoStartIfNeeded() {
        val running = frame.ftpServerRef?.running == true
        if (cfg.autoStart && !running) toggleShare()
        restoreLinksIfAny()
    }

    /** 上次退出时还没过期的直链，启动后照样能打开（令牌、提取码、有效期都不变） */
    private fun restoreLinksIfAny() {
        if (frame.linkServer != null) return
        val saved = com.lanbox.win.net.LinkStore.load()
        if (saved.none { it.alive }) return
        com.lanbox.win.net.LinkShareServer(cfg.linkPort.coerceIn(1, 65535)).let { srv ->
            saved.forEach { srv.restore(it) }
            if (srv.start()) frame.linkServer = srv
        }
    }

    private fun defaultShareDir(): File =
        File(System.getProperty("user.home"), "LanBox共享").apply { mkdirs() }

    private fun rebuildUsers() {
        usersBox.removeAll()
        users.forEachIndexed { i, u ->
            val badge = if (u.isAdmin) "管理员" else "普通账号"
            val detail = if (u.isAdmin) {
                "全部权限"
            } else {
                buildList {
                    if (u.perm.download) add("下载")
                    if (u.perm.upload) add("上传")
                    if (u.perm.delete) add("删除")
                    if (u.perm.modify) add("改名")
                }.joinToString(" · ").ifEmpty { "无权限" }
            }
            val row = JPanel(BorderLayout()).apply {
                isOpaque = false
                alignmentX = LEFT_ALIGNMENT
                maximumSize = Dimension(Int.MAX_VALUE, 46)
                preferredSize = Dimension(500, 46)
                add(JPanel().apply {
                    isOpaque = false
                    layout = BoxLayout(this, BoxLayout.Y_AXIS)
                    add(label("${u.user}  ·  ${masked(u.password)}", 12f, TEXT_MAIN))
                    add(label("$badge · $detail", 10f, if (u.isAdmin) MINT else CYAN))
                }, BorderLayout.CENTER)
            }
            val ops = JPanel(FlowLayout(FlowLayout.RIGHT, 6, 4)).apply {
                isOpaque = false
                add(GlassButton("改名", small = true).apply { addActionListener { editUser(i) } })
                add(GlassButton("改密", small = true).apply { addActionListener { editPassword(i) } })
                add(GlassButton("权限", small = true).apply { addActionListener { editPerm(i) } })
                add(GlassButton("删除", small = true).apply {
                    addActionListener {
                        if (users.size <= 1) { info.foreground = WARN; info.text = "至少保留一个账号"; return@addActionListener }
                        users.removeAt(i); persist(); rebuildUsers()
                    }
                })
            }
            row.add(ops, BorderLayout.EAST)
            usersBox.add(row)
        }
        refreshDeep(usersBox)
    }

    private fun editUser(index: Int) {
        val v = com.lanbox.win.ui.Dialogs.text(this, "改用户名", "新用户名", users[index].user)
        if (v.isNullOrBlank()) return
        val n = v.trim()
        if (users.any { it.user == n && it !== users[index] }) {
            info.foreground = WARN; info.text = "用户名已存在"; return
        }
        users[index] = users[index].copy(user = n)
        persist(); rebuildUsers()
    }

    private fun editPassword(index: Int) {
        val np = com.lanbox.win.ui.Dialogs.text(
            this, "改密码", "新密码", secret = true, hint = "至少 4 位"
        ) ?: return
        if (np.length < 4) { info.foreground = WARN; info.text = "密码至少 4 位"; return }
        users[index] = users[index].copy(password = np)
        persist(); rebuildUsers()
    }

    /** 改账号角色与四项权限；管理员角色下四项恒开，勾选只对普通账号有意义 */
    private fun editPerm(index: Int) {
        val u = users[index]
        val adminBox = styledCheck("管理员（拥有全部权限，不受目录规则限制）", u.isAdmin)
        val dl = styledCheck("允许下载", u.perm.download)
        val up = styledCheck("允许上传", u.perm.upload)
        val del = styledCheck("允许删除", u.perm.delete)
        val mv = styledCheck("允许改名 / 移动", u.perm.modify)
        fun syncPermState() {
            val a = adminBox.isSelected
            listOf(dl, up, del, mv).forEach { it.isEnabled = !a; if (a) it.isSelected = true }
        }
        adminBox.addActionListener { syncPermState() }
        syncPermState()
        val panel = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            alignmentX = LEFT_ALIGNMENT
            add(adminBox)
            add(Box.createVerticalStrut(8))
            add(JPanel(GridLayout(2, 2, 6, 4)).apply {
                isOpaque = false
                alignmentX = LEFT_ALIGNMENT
                maximumSize = Dimension(Int.MAX_VALUE, 58)
                add(dl); add(up); add(del); add(mv)
            })
            add(Box.createVerticalStrut(6))
            add(label("普通账号默认只有下载权，其他权限在这里逐项打开", 10.5f, TEXT_SUB))
        }
        val ret = com.lanbox.win.ui.Dialogs.panel(this, "账号权限 · ${u.user}", panel, "保存", 420)
        if (!ret) return
        if (u.isAdmin && !adminBox.isSelected && users.count { it.isAdmin && it !== u } == 0) {
            info.foreground = WARN; info.text = "至少保留一个管理员"; return
        }
        users[index] = u.copy(
            role = if (adminBox.isSelected) Perms.ROLE_ADMIN else Perms.ROLE_USER,
            perm = UserPerm(dl.isSelected, up.isSelected, del.isSelected, mv.isSelected)
        )
        persist(); rebuildUsers()
        info.foreground = MINT
        info.text = "已更新 ${u.user} 的权限（重新启动共享后生效）"
    }

    private fun addUser() {
        val nameField = com.lanbox.win.ui.GlassField(placeholder = "例如 guest", width = 240).apply { setText("guest") }
        val passField2 = com.lanbox.win.ui.GlassField(secret = true, placeholder = "至少 4 位", width = 240)
        val adminBox = styledCheck("管理员（拥有全部权限）")
        val dl = styledCheck("允许下载", true)
        val up = styledCheck("允许上传", false)
        val del = styledCheck("允许删除", false)
        val mv = styledCheck("允许改名 / 移动", false)
        fun syncPermState() {
            val a = adminBox.isSelected
            listOf(dl, up, del, mv).forEach { it.isEnabled = !a; if (a) it.isSelected = true }
        }
        adminBox.addActionListener { syncPermState() }
        val panel = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            alignmentX = LEFT_ALIGNMENT
            add(label("用户名", 11.5f, TEXT_SUB))
            add(Box.createVerticalStrut(4))
            nameField.alignmentX = LEFT_ALIGNMENT
            add(nameField)
            add(Box.createVerticalStrut(10))
            add(label("密码", 11.5f, TEXT_SUB))
            add(Box.createVerticalStrut(4))
            passField2.alignmentX = LEFT_ALIGNMENT
            add(passField2)
            add(Box.createVerticalStrut(10))
            add(adminBox)
            add(Box.createVerticalStrut(6))
            add(JPanel(GridLayout(2, 2, 6, 4)).apply {
                isOpaque = false
                alignmentX = LEFT_ALIGNMENT
                maximumSize = Dimension(Int.MAX_VALUE, 58)
                add(dl); add(up); add(del); add(mv)
            })
            add(Box.createVerticalStrut(6))
            add(label("普通账号默认只有下载权；管理员拥有全部权限", 10.5f, TEXT_SUB))
        }
        val ret = com.lanbox.win.ui.Dialogs.panel(this, "添加账号", panel, "保存", 430)
        if (!ret) return
        val n = nameField.text().trim()
        val p = passField2.text()
        if (n.isBlank()) { info.foreground = WARN; info.text = "用户名不能为空"; return }
        if (p.length < 4) { info.foreground = WARN; info.text = "密码至少 4 位"; return }
        if (users.any { it.user == n }) { info.foreground = WARN; info.text = "用户名已存在"; return }
        users.add(
            ShareUser(
                user = n,
                password = p,
                role = if (adminBox.isSelected) Perms.ROLE_ADMIN else Perms.ROLE_USER,
                perm = if (adminBox.isSelected) UserPerm.ADMIN
                else UserPerm(dl.isSelected, up.isSelected, del.isSelected, mv.isSelected)
            )
        )
        persist(); rebuildUsers()
        info.foreground = MINT
        info.text = "已添加账号 $n（重启共享后生效）"
    }

    private fun chooseRoot() {
        val chooser = JFileChooser(File(cfg.root)).apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            dialogTitle = "选择要共享的文件夹"
        }
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return
        val dir = chooser.selectedFile ?: return
        cfg = cfg.copy(root = dir.absolutePath)
        rootLabel.text = cfg.root
        ShareStore.save(cfg.copy(users = users, port = portField.value().toIntOrNull() ?: cfg.port, tls = tlsBox.isSelected))
        if (frame.ftpServerRef?.running == true) frame.ftpServerRef?.changeRoot(dir)
        refreshStatus()
        refreshDeep(this)
    }

    private fun persist() {
        cfg = cfg.copy(
            port = portField.value().toIntOrNull() ?: 2121,
            webPort = webPortField.value().toIntOrNull() ?: 8080,
            linkPort = (linkPortField.value().toIntOrNull() ?: 9334).coerceIn(1, 65535),
            speedKBps = (speedField.value().toIntOrNull() ?: 0).coerceAtLeast(0),
            tls = tlsBox.isSelected,
            root = cfg.root,
            users = users.toList(),
            allowPublic = publicBox.isSelected,
            perms = permSection.getPerms()
        )
        ShareStore.save(cfg)
    }

    /** 公网直链：挑单个文件或文件夹，生成令牌链接（令牌 + 提取码 + 有效期） */
    fun openLinkDialog() {
        persist()
        PublicLinkDialog(
            this,
            portProvider = { linkPortField.value().toIntOrNull() ?: 9334 },
            serverRef = { frame.linkServer },
            rememberServer = { frame.linkServer = it }
        ).isVisible = true
    }

    private fun toggleShare() {
        val running = frame.ftpServerRef?.running == true
        if (running) {
            frame.ftpServerRef?.stop()
            frame.ftpServerRef = null
            frame.webServerRef?.stop()
            frame.webServerRef = null
            Discovery.stopBeacon()
            refreshStatus()
            info.foreground = TEXT_SUB
            info.text = "已停止"
            return
        }
        val port = portField.value().toIntOrNull() ?: 2121
        val bad = users.firstOrNull { it.password.length < 4 }
        if (bad != null) {
            info.foreground = WARN
            info.text = "账号 ${bad.user} 的密码不足 4 位"
            return
        }
        persist()
        val rootDir = File(cfg.root.ifBlank { defaultShareDir().absolutePath }).apply { mkdirs() }
        val webPort = (webPortField.value().toIntOrNull() ?: 8080).coerceIn(1, 65535)
        if (webPort == port) {
            info.foreground = WARN
            info.text = "网页端口不能和 FTP 端口相同"
            return
        }
        val server = FtpServer(
            rootDir, port,
            users.map { it.user to it.password },
            tlsBox.isSelected,
            publicBox.isSelected,
            userPerms = users.associate { it.user to it.effective },
            perms = cfg.perms,
            speedKBps = cfg.speedKBps
        )
        try {
            server.start()
            frame.ftpServerRef = server
            // 网页共享同时起来，端口冲突时只黄字提示，不影响 FTP
            val web = WebServer(rootDir, webPort, users.toList(), cfg.perms, cfg.speedKBps)
            val webOk = runCatching { web.start(); true }.getOrDefault(false)
            if (webOk) {
                frame.webServerRef = web
                Discovery.startBeacon("这台电脑", port, webPort, tlsBox.isSelected)
            }
            info.foreground = if (webOk) MINT else WARN
            info.text = if (webOk) "已启动：FTP/FTPS 与网页共享都在跑"
            else "FTP 已启动，但网页端口 $webPort 被占用，浏览器直连不可用"
        } catch (e: Exception) {
            info.foreground = WARN
            info.text = "启动失败：${e.message}（端口可能被占用）"
        }
        refreshStatus()
    }

    private var lastStatusSig = ""

    /** 后台查一次公网出口 IP；失败 15 秒内不重复打扰，查到了就缓存到进程结束 */
    private fun ensurePublicIp(force: Boolean = false) {
        if (publicIpBusy) return
        val now = System.currentTimeMillis()
        if (!force) {
            if (publicIp != null) return
            if (now - publicIpTriedAt < 15_000L) return
        }
        publicIpBusy = true
        publicIpTriedAt = now
        thread(isDaemon = true) {
            val ip = FtpServer.publicAddress()
            SwingUtilities.invokeLater {
                publicIpBusy = false
                publicIpTriedAt = System.currentTimeMillis()
                if (ip != null) publicIp = ip
                refreshStatus(force = true)
            }
        }
    }

    fun refreshStatus(force: Boolean = false) {
        val server = frame.ftpServerRef
        val running = server?.running == true
        qrCard.refresh()
        val sig = buildString {
            append(running); append('|').append(portField.value())
            append('|').append(frame.webServerRef?.running == true).append('|').append(webPortField.value())
            append('|').append(publicBox.isSelected); append('|')
            append(publicIp ?: "?"); append('|')
            if (server != null) append(server.online.joinToString { "${it.user}@${it.ip}:${it.action}" })
        }
        if (!force && sig == lastStatusSig) return
        lastStatusSig = sig
        statusArea.removeAll()
        frame.shareInfo.text = if (running) "运行中" else "未启动"
        if (running && server != null) {
            val ip = FtpServer.localAddress()
            val port = portField.value().toIntOrNull() ?: 2121
            val proto = if (tlsBox.isSelected) "ftps" else "ftp"
            // 地址后面紧跟「复制」小链接
            statusArea.add(JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                isOpaque = false
                alignmentX = LEFT_ALIGNMENT
                add(label("$proto://$ip:$port", 18f, MINT, true))
                add(copyLink("$proto://$ip:$port") { info.foreground = MINT; info.text = "地址已复制" })
            })
            val webPort = webPortField.value().toIntOrNull() ?: 8080
            val webOn = frame.webServerRef?.running == true
            if (webOn) {
                statusArea.add(Box.createVerticalStrut(4))
                statusArea.add(JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                    isOpaque = false
                    alignmentX = LEFT_ALIGNMENT
                    add(label("http://$ip:$webPort", 15f, CYAN, true))
                    add(copyLink("http://$ip:$webPort") { info.foreground = MINT; info.text = "网页地址已复制" })
                    add(label("　浏览器直接打开，能上传 / 下载", 10.5f, TEXT_SUB))
                })
            }
            statusArea.add(Box.createVerticalStrut(4))
            statusArea.add(label("目录 ${cfg.root}", 11f, TEXT_SUB))
            statusArea.add(Box.createVerticalStrut(4))
            statusArea.add(label("账号 ${users.joinToString("、") { it.user }}", 11f, TEXT_SUB))
            statusArea.add(Box.createVerticalStrut(4))
            statusArea.add(label(
                if (publicBox.isSelected) "访问范围：局域网 + 公网（已开放）" else "访问范围：仅局域网（公网连接会被拒绝）",
                11.5f, if (publicBox.isSelected) WARN else MINT
            ))
            if (publicBox.isSelected) {
                ensurePublicIp()
                statusArea.add(Box.createVerticalStrut(6))
                val pip = publicIp
                when {
                    pip != null -> {
                        statusArea.add(JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                            isOpaque = false
                            alignmentX = LEFT_ALIGNMENT
                            add(label("公网地址  $pip:$port", 14f, CYAN, true))
                            add(copyLink("$proto://$pip:$port") { info.foreground = MINT; info.text = "公网地址已复制" })
                        })
                        statusArea.add(Box.createVerticalStrut(2))
                        statusArea.add(label(
                            "外网用这个地址连；需要在路由器上把 $port 端口映射到本机 ${ip}",
                            10.5f, TEXT_SUB
                        ))
                    }
                    publicIpBusy || System.currentTimeMillis() - publicIpTriedAt < 15_000L ->
                        statusArea.add(label("公网 IP 查询中…", 11.5f, TEXT_SUB))
                    else -> statusArea.add(label(
                        "公网 IP 获取失败（网络不可达或被拦截）；局域网地址 $ip:$port 不受影响",
                        11f, WARN
                    ))
                }
            }
            statusArea.add(Box.createVerticalStrut(10))
            // 谁连着：账号 / 地址 / 正在做什么
            statusArea.add(label("在线连接 ${server.online.size}", 13f, TEXT_MAIN, true))
            statusArea.add(Box.createVerticalStrut(4))
            if (server.online.isEmpty()) {
                statusArea.add(label("暂时没有设备连接", 11f, TEXT_SUB))
            } else {
                server.online.take(6).forEach { o ->
                    statusArea.add(JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                        isOpaque = false
                        alignmentX = LEFT_ALIGNMENT
                        add(label("${o.user.ifBlank { "-" }}  ·  ${o.ip}", 11.5f, MINT))
                        add(copyLink(o.ip))
                    })
                    statusArea.add(label("　${o.action}", 10.5f, TEXT_SUB))
                }
                if (server.online.size > 6) {
                    statusArea.add(label("… 还有 ${server.online.size - 6} 个连接", 10.5f, TEXT_SUB))
                }
            }
            statusArea.add(Box.createVerticalStrut(8))
            val row = JPanel(FlowLayout(FlowLayout.LEFT, 8, 0)).apply {
                isOpaque = false
                add(GlassButton("复制地址", small = true).apply {
                    addActionListener {
                        java.awt.Toolkit.getDefaultToolkit().systemClipboard
                            .setContents(StringSelection("$proto://$ip:$port"), null)
                        info.foreground = MINT
                        info.text = "地址已复制"
                    }
                })
                if (publicBox.isSelected && publicIp != null) {
                    add(GlassButton("复制公网地址", small = true).apply {
                        addActionListener {
                            java.awt.Toolkit.getDefaultToolkit().systemClipboard
                                .setContents(StringSelection("$proto://${publicIp}:$port"), null)
                            info.foreground = MINT
                            info.text = "公网地址已复制"
                        }
                    })
                }
            }
            statusArea.add(row)
            statusArea.add(Box.createVerticalStrut(6))
            // 各种客户端到底支持什么，说清楚，别让人以为是服务端坏了
            statusArea.add(label("· 手机 / 另一台电脑：用「文件盒子」App 填上面的地址即可", 10.5f, TEXT_SUB))
            if (tlsBox.isSelected) {
                statusArea.add(label("· Windows 资源管理器只认明文 FTP：要用资源管理器请输入 ftp://$ip:$port", 10.5f, TEXT_SUB))
                statusArea.add(label("  并在左侧取消勾选「加密传输」后重启共享（自签证书资源管理器不信任）", 10.5f, TEXT_SUB))
            } else {
                statusArea.add(label("· 资源管理器地址栏输入 ftp://$ip:$port 即可（明文 FTP，资源管理器不支持 FTPS）", 10.5f, TEXT_SUB))
            }
            statusArea.add(label("· 浏览器（Chrome / Edge）早已不支持 ftp:// 地址，打不开是正常的", 10.5f, TEXT_SUB))
            statusArea.add(label("· 连不上先看 Windows 防火墙：首次启动弹窗要点「允许访问」", 10.5f, TEXT_SUB))
            actionBtn.text = "停止共享"
        } else {
            statusArea.add(label("未启动", 22f, TEXT_MAIN, true))
            statusArea.add(Box.createVerticalStrut(6))
            statusArea.add(label("按下面四步，手机就能连上这台电脑", 13f, TEXT_SUB))
            statusArea.add(Box.createVerticalStrut(14))
            listOf(
                "1  选一个要共享的文件夹（默认 用户目录下的 LanBox共享）",
                "2  确认端口 2121 和登录账号（密码至少 4 位）",
                "3  点左下角「启动共享」，地址会显示在这里",
                "4  手机文件盒子 / 资源管理器填 ftp://本机IP:2121"
            ).forEach { line ->
                statusArea.add(label(line, 13f, TEXT_SUB))
                statusArea.add(Box.createVerticalStrut(8))
            }
            actionBtn.text = "启动共享"
        }
        actionBtn.repaint()
        alignStatusArea()
        refreshDeep(statusArea)
    }

    /** 状态区里每一行（文字、行容器）统一贴着左边缘排，避免长短不一的行被居中 */
    private fun alignStatusArea() {
        statusArea.alignmentX = LEFT_ALIGNMENT
        for (i in 0 until statusArea.componentCount) {
            val child = statusArea.getComponent(i)
            if (child is javax.swing.JComponent) child.alignmentX = LEFT_ALIGNMENT
        }
    }

    private fun masked(p: String): String = if (p.length <= 2) "••" else p.first() + "•".repeat(p.length - 1)
}

// ---------------- 传输任务 ----------------

class TransfersPanel(private val frame: MainFrame) : JPanel(BorderLayout()) {

    private val listBox = JPanel()
    private val scroll: JScrollPane
    private val emptyCard = GlassPanel(corner = 22, padding = 30).apply {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        alignmentX = CENTER_ALIGNMENT
        listOf(
            label("传输队列是空的", 22f, TEXT_MAIN, true),
            Box.createVerticalStrut(8),
            label("去「服务器」页进入任意一台机器，点文件就能上传或下载", 13f, TEXT_SUB),
            Box.createVerticalStrut(6),
            label("大文件支持暂停 / 续传，终止时会自动清掉残留的半截文件", 13f, TEXT_SUB)
        ).forEach { c ->
            if (c is JLabel) c.alignmentX = CENTER_ALIGNMENT
            add(c)
        }
        maximumSize = Dimension(720, 200)
    }
    /** 汇总：运行条数 + 合计速度 */
    private val summaryLabel = label("空闲", 11f, TEXT_SUB)
    private val rowsById = HashMap<Int, TransferRow>()

    init {
        isOpaque = false
        border = BorderFactory.createEmptyBorder(8, 34, 30, 34)

        val titleBox = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(label("传输任务", 19f, TEXT_MAIN, true))
            add(Box.createVerticalStrut(3))
            add(summaryLabel)
        }
        val top = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(0, 0, 10, 0)
            add(titleBox, BorderLayout.WEST)
        }
        val actions = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0)).apply {
            isOpaque = false
            add(GlassButton("清除已完成", small = true).apply { addActionListener { frame.transfers.clearFinished(); rebuild() } })
        }
        top.add(actions, BorderLayout.EAST)

        listBox.apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
        }
        scroll = com.lanbox.win.ui.GlassScrollPane(listBox).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder()
            viewport.isOpaque = false
            verticalScrollBar.unitIncrement = 18
            horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_NEVER
        }

        add(top, BorderLayout.NORTH)
        add(scroll, BorderLayout.CENTER)
        rebuild()
    }

    fun rebuild() {
        listBox.removeAll()
        rowsById.clear()
        val tasks = synchronized(frame.transfers.tasks) { frame.transfers.tasks.toList() }
        if (tasks.isEmpty()) {
            listBox.add(Box.createVerticalGlue())
            val holder = JPanel(FlowLayout(FlowLayout.CENTER, 0, 0)).apply {
                isOpaque = false
                add(emptyCard)
            }
            holder.alignmentX = CENTER_ALIGNMENT
            listBox.add(holder)
            listBox.add(Box.createVerticalGlue())
        } else {
            tasks.forEach {
                val row = TransferRow(it, frame.transfers)
                rowsById[it.id] = row
                listBox.add(row)
                listBox.add(Box.createVerticalStrut(8))
            }
        }
        refreshDeep(listBox)
        refreshDeep(scroll)
    }

    /** 定时刷新进度（不重建组件，避免鼠标交互被打断） */
    fun tick() {
        val tasks = synchronized(frame.transfers.tasks) { frame.transfers.tasks.toList() }
        val running = tasks.count { it.status == TransferStatus.RUNNING }
        val totalSpeed = tasks.filter { it.status == TransferStatus.RUNNING }.sumOf { it.speed }
        val dirCount = tasks.count { it.status == TransferStatus.QUEUED }
        summaryLabel.text = when {
            tasks.isEmpty() -> "空闲"
            running == 0 && dirCount == 0 -> "共 ${tasks.size} 条，无进行中的任务"
            else -> "运行中 $running 条" + (if (dirCount > 0) "，排队 ${dirCount} 条" else "") +
                (if (totalSpeed > 0) " · 合计 ${humanSize(totalSpeed)}/s" else "")
        }
        if (rowsById.size != tasks.size || tasks.any { rowsById[it.id] == null }) {
            rebuild()
            return
        }
        tasks.forEach { t -> rowsById[t.id]?.update(t) }
    }
}

private class TransferRow(private val task: TransferTask, private val manager: TransferManager) : GlassPanel(corner = 16, padding = 12) {

    private val nameLabel = label(task.displayName, 13f, TEXT_MAIN, true)
    private val subLabel = label("", 10.5f, TEXT_SUB)
    private val bar = JProgressBar(0, 100).apply {
        isOpaque = false
        isBorderPainted = false
        foreground = MINT
        background = TRACK_BG
        preferredSize = Dimension(320, 8)
        maximumSize = Dimension(Int.MAX_VALUE, 8)
        minimumSize = Dimension(40, 8)
        value = 0
    }
    private val actionsRow = JPanel(FlowLayout(FlowLayout.LEFT, 16, 0)).apply { isOpaque = false }
    private var lastStatus: TransferStatus = task.status

    init {
        layout = BorderLayout()
        maximumSize = Dimension(Int.MAX_VALUE, 122)
        preferredSize = Dimension(800, 122)

        val texts = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(nameLabel)
            add(Box.createVerticalStrut(3))
            add(subLabel)
        }
        val barWrap = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(6, 0, 6, 0)
            add(bar, BorderLayout.CENTER)
        }
        add(texts, BorderLayout.NORTH)
        add(barWrap, BorderLayout.CENTER)
        add(actionsRow, BorderLayout.SOUTH)
        rebuildActions()
        update(task)
    }

    private fun link(text: String, color: Color, onClick: () -> Unit): JLabel = JLabel(text).apply {
        font = uiFont(10.5f)
        foreground = color
        cursor = java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR)
        addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) { onClick() }
        })
    }

    private fun rebuildActions() {
        actionsRow.removeAll()
        when (task.status) {
            TransferStatus.RUNNING, TransferStatus.QUEUED ->
                actionsRow.add(link("暂停", CYAN) { manager.pause(task) })
            TransferStatus.PAUSED ->
                actionsRow.add(link("继续", MINT) { manager.resume(task) })
            else -> {}
        }
        if (task.direction == "DOWN" && task.localFile.exists()) {
            actionsRow.add(link("打开", CYAN) {
                runCatching { java.awt.Desktop.getDesktop().open(task.localFile) }
            })
        }
        actionsRow.add(link("目录", CYAN) {
            runCatching {
                val dir = task.parentDir ?: task.localFile.absoluteFile.parentFile
                if (dir != null && dir.exists()) java.awt.Desktop.getDesktop().open(dir)
            }
        })
        if (task.status == TransferStatus.RUNNING || task.status == TransferStatus.QUEUED) {
            actionsRow.add(link("终止", WARN) { manager.cancel(task) })
        } else {
            actionsRow.add(link("删除", WARN) {
                if (!task.localFile.exists()) {
                    manager.removeTask(task)
                } else {
                    val pick = com.lanbox.win.ui.Dialogs.choice(
                        actionsRow, "删除这条记录？",
                        "残留文件还在：\n" + task.localPath,
                        listOf("记录和文件都删", "只删记录", "取消")
                    ) ?: -1
                    when (pick) {
                        0 -> { runCatching { task.localFile.delete() }; manager.removeTask(task) }
                        1 -> manager.removeTask(task)
                        else -> {}
                    }
                }
            })
        }
        refreshDeep(actionsRow)
    }

    fun update(t: TransferTask) {
        val dirText = if (t.direction == "UP") "上传" else "下载"
        val sizeText = if (t.total > 0) "${humanSize(t.done)} / ${humanSize(t.total)}" else humanSize(t.done)
        val speedText = if (t.status == TransferStatus.RUNNING && t.speed > 0) " · ${humanSize(t.speed)}/s" else ""
        subLabel.text = when (t.status) {
            TransferStatus.QUEUED -> "$dirText · 排队中 · $sizeText"
            TransferStatus.RUNNING -> "$dirText · ${t.progress}% · $sizeText$speedText"
            TransferStatus.PAUSED -> "$dirText · 已暂停 · $sizeText"
            TransferStatus.DONE -> "$dirText · 完成 · $sizeText"
            TransferStatus.FAILED -> "$dirText · 失败：${t.error ?: ""}${if (t.cleaned) "（残留已清理）" else ""}"
            TransferStatus.CANCELLED -> if (t.cleaned) "$dirText · 已终止 · 残留已清理" else "$dirText · 已终止"
        }
        bar.value = t.progress
        bar.foreground = when (t.status) {
            TransferStatus.FAILED -> WARN
            TransferStatus.DONE -> MINT
            TransferStatus.CANCELLED -> TEXT_SUB
            TransferStatus.PAUSED -> CYAN
            else -> MINT
        }
        if (t.status != lastStatus) {
            lastStatus = t.status
            rebuildActions()
        }
        bar.repaint()
        subLabel.repaint()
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

private fun randomPass(): String {
    val chars = "abcdefghijkmnpqrstuvwxyz23456789"
    return (1..8).map { chars.random() }.joinToString("")
}

/**
 * 放在 IP / 地址后面的「复制」按钮：点一下写入剪贴板，文字临时变成「已复制」再变回来。
 */
private fun copyLink(value: String, onDone: (() -> Unit)? = null): GlassButton {
    val btn = GlassButton("复制", small = true)
    btn.toolTipText = "复制 $value"
    btn.addActionListener {
        runCatching {
            java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(value), null)
        }
        onDone?.invoke()
        btn.text = "已复制"
        val t = Timer(1200) { btn.text = "复制" }
        t.isRepeats = false
        t.start()
    }
    return btn
}
