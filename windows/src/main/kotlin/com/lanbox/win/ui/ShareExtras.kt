package com.lanbox.win.ui

import com.lanbox.win.data.DirPerm
import com.lanbox.win.data.Perms
import com.lanbox.win.net.Discovery
import com.lanbox.win.ui.GlassField
import com.lanbox.win.util.Qr
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.GridLayout
import java.awt.Insets
import java.awt.image.BufferedImage
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.ImageIcon
import javax.swing.JCheckBox
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTextField
import javax.swing.SwingUtilities

/**
 * 二维码卡：两个内容（网页访问 / App 连接），带显示 / 隐藏、复制，
 * 以及「带上账号密码」勾选——默认关，勾了才把普通账号的密码写进连接串。
 */
class QrCard(
    private val webUrl: () -> String,
    private val appLink: (withPassword: Boolean) -> String,
    private val onInfo: (String, Boolean) -> Unit
) : JPanel() {

    private var showLink = false
    private var visibleCode = true
    private val image = JLabel("", JLabel.CENTER)
    private val hint = label("", 10.5f, TEXT_SUB)
    private val webChip = GlassButton("网页访问", primary = true, small = true)
    private val appChip = GlassButton("App 连接", small = true)
    private val toggleBtn = GlassButton("隐藏", small = true)
    private val copyBtn = GlassButton("复制", small = true)
    private val credBox = JCheckBox("带上账号密码（普通账号）")

    init {
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        alignmentX = java.awt.Component.LEFT_ALIGNMENT

        val chips = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
            isOpaque = false
            alignmentX = java.awt.Component.LEFT_ALIGNMENT
            maximumSize = Dimension(Int.MAX_VALUE, 34)
            add(webChip)
            add(appChip)
        }
        val ops = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
            isOpaque = false
            alignmentX = java.awt.Component.LEFT_ALIGNMENT
            maximumSize = Dimension(Int.MAX_VALUE, 34)
            add(toggleBtn)
            add(copyBtn)
        }
        add(chips)
        add(ops)
        add(Box.createVerticalStrut(10))

        image.alignmentX = java.awt.Component.LEFT_ALIGNMENT
        val wrap = JPanel(GridLayout(1, 1)).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(10, 10, 10, 10)
            add(image)
        }
        add(GlassPanel(corner = 16, padding = 0).apply {
            alignmentX = java.awt.Component.LEFT_ALIGNMENT
            maximumSize = Dimension(236, 236)
            preferredSize = Dimension(236, 236)
            add(wrap)
        })
        add(Box.createVerticalStrut(8))

        credBox.apply {
            isOpaque = false
            alignmentX = java.awt.Component.LEFT_ALIGNMENT
            font = uiFont(11.5f)
            foreground = TEXT_MAIN
            toolTipText = "勾选后连接串里带普通账号的密码，扫到直接能连；只给自己人用"
            addActionListener { sync() }
        }
        add(credBox)
        add(Box.createVerticalStrut(4))
        hint.alignmentX = java.awt.Component.LEFT_ALIGNMENT
        add(hint)

        webChip.addActionListener { if (showLink) { showLink = false; sync() } }
        appChip.addActionListener { if (!showLink) { showLink = true; sync() } }
        toggleBtn.addActionListener { visibleCode = !visibleCode; sync() }
        copyBtn.addActionListener {
            java.awt.Toolkit.getDefaultToolkit().systemClipboard
                .setContents(java.awt.datatransfer.StringSelection(current()), null)
            onInfo(if (showLink) "连接串已复制" else "网址已复制", true)
        }
        sync()
    }

    private fun withPwd(): Boolean = showLink && credBox.isSelected

    private fun current(): String = if (showLink) appLink(withPwd()) else webUrl()

    private fun sync() {
        webChip.setPrimary(!showLink)
        appChip.setPrimary(showLink)
        toggleBtn.text = if (visibleCode) "隐藏" else "显示"
        if (!visibleCode) {
            image.icon = null
            image.text = "二维码已隐藏"
            image.font = uiFont(12f)
            image.foreground = TEXT_SUB
            hint.text = "点「显示」重新出码"
            revalidate()
            repaint()
            return
        }
        image.text = null
        val img: BufferedImage? = runCatching { Qr.image(current(), 196) }.getOrNull()
        image.icon = img?.let { ImageIcon(it) }
        if (img == null) {
            image.text = "二维码生成失败"
            image.font = uiFont(11f)
            image.foreground = WARN
        }
        hint.text = when {
            !showLink && credBox.isSelected -> "网页链接不带密码，浏览器里仍要登录一次（勾选只对 App 连接生效）"
            !showLink -> "手机浏览器扫这张，直接在网页里上传 / 下载"
            credBox.isSelected -> "已带账号密码，扫完可直接连接（别发给外人）"
            else -> "手机用「文件盒子 → 扫码添加」扫这张，不含密码"
        }
        hint.foreground = TEXT_SUB
        revalidate()
        repaint()
    }

    /** 共享启停 / 端口变化后刷新内容 */
    fun refresh() = sync()
}

/** 目录权限区：一行一条规则，操作是真按钮 */
class PermissionSection(private val onChanged: (List<DirPerm>) -> Unit) : JPanel() {

    private val listBox = JPanel()
    private var perms: MutableList<DirPerm> = ArrayList()

    init {
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        alignmentX = java.awt.Component.LEFT_ALIGNMENT
        listBox.apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            alignmentX = java.awt.Component.LEFT_ALIGNMENT
        }
        val title = JPanel(BorderLayout()).apply {
            isOpaque = false
            alignmentX = java.awt.Component.LEFT_ALIGNMENT
            maximumSize = Dimension(Int.MAX_VALUE, 32)
            add(label("目录权限", 13f, TEXT_SUB), BorderLayout.WEST)
            add(JPanel(FlowLayout(FlowLayout.RIGHT, 0, 0)).apply {
                isOpaque = false
                add(GlassButton("＋ 添加规则", small = true).apply { addActionListener { edit(null, -1) } })
            }, BorderLayout.EAST)
        }
        add(title)
        add(Box.createVerticalStrut(4))
        add(listBox)
    }

    fun setPerms(value: List<DirPerm>) {
        perms = value.toMutableList()
        rebuild()
    }

    fun getPerms(): List<DirPerm> = perms.toList()

    private fun rebuild() {
        listBox.removeAll()
        if (perms.isEmpty()) {
            listBox.add(label("未设规则：所有子目录按账号权限走", 10.5f, TEXT_SUB).also {
                it.alignmentX = java.awt.Component.LEFT_ALIGNMENT
            })
        }
        perms.forEachIndexed { i, p ->
            val card = JPanel(BorderLayout()).apply {
                isOpaque = false
                alignmentX = java.awt.Component.LEFT_ALIGNMENT
                maximumSize = Dimension(Int.MAX_VALUE, 42)
                preferredSize = Dimension(420, 42)
            }
            val name = if (Perms.norm(p.path).isEmpty()) "/ （根目录）" else "/" + Perms.norm(p.path)
            val flags = buildList {
                add(if (p.download) "下载" else "禁下载")
                add(if (p.upload) "上传" else "禁上传")
                add(if (p.delete) "删除" else "禁删除")
                add(if (p.modify) "改名" else "禁改名")
            }.joinToString(" · ")
            val text = JPanel().apply {
                isOpaque = false
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                add(label(name, 11.5f, TEXT_MAIN))
                add(label(flags, 10f, TEXT_SUB))
            }
            card.add(text, BorderLayout.CENTER)
            card.add(JPanel(FlowLayout(FlowLayout.RIGHT, 6, 4)).apply {
                isOpaque = false
                add(GlassButton("编辑", small = true).apply { addActionListener { edit(p, i) } })
                add(GlassButton("删除", small = true).apply {
                    addActionListener { perms.removeAt(i); commit() }
                })
            }, BorderLayout.EAST)
            listBox.add(card)
        }
        refreshDeep(listBox)
    }

    private fun commit() {
        rebuild()
        refreshDeep(this)
        onChanged(perms.toList())
    }

    private fun edit(target: DirPerm?, index: Int) {
        val result = DirPermDialog.show(this, target) ?: return
        if (index >= 0) perms[index] = result else perms.add(result)
        if (perms.count { Perms.norm(it.path) == Perms.norm(result.path) } > 1) {
            Dialogs.info(this, "提示", "已经有这个目录的规则了，改那条吧")
        }
        perms = perms.distinctBy { Perms.norm(it.path) }.toMutableList()
        commit()
    }
}

/** 统一风格的勾选框：透明底、白字、统一字体 */
fun styledCheck(text: String, selected: Boolean = false): javax.swing.JCheckBox =
    javax.swing.JCheckBox(text, selected).apply {
        isOpaque = false
        font = uiFont(12.5f)
        foreground = TEXT_MAIN
        alignmentX = java.awt.Component.LEFT_ALIGNMENT
    }

/** 一条目录权限的编辑框；返回 null 表示取消 */
object DirPermDialog {

    fun show(parent: java.awt.Component, target: DirPerm?): DirPerm? {
        val pathField = GlassField(placeholder = "例如 photos 或 docs/2026", width = 300).apply {
            setText(target?.path ?: "")
        }
        val dl = styledCheck("允许下载", target?.download ?: true)
        val up = styledCheck("允许上传", target?.upload ?: true)
        val del = styledCheck("允许删除", target?.delete ?: true)
        val mv = styledCheck("允许改名", target?.modify ?: true)
        val panel = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            alignmentX = java.awt.Component.LEFT_ALIGNMENT
            add(label("相对共享目录的路径（留空 = 全部目录）", 11.5f, TEXT_SUB))
            add(Box.createVerticalStrut(4))
            pathField.alignmentX = java.awt.Component.LEFT_ALIGNMENT
            add(pathField)
            add(Box.createVerticalStrut(6))
            add(label("例如：只读资料 / 手机上传（不要写盘符）", 10.5f, TEXT_SUB))
            add(Box.createVerticalStrut(10))
            add(JPanel(GridLayout(2, 2, 6, 4)).apply {
                isOpaque = false
                alignmentX = java.awt.Component.LEFT_ALIGNMENT
                maximumSize = Dimension(Int.MAX_VALUE, 58)
                add(dl); add(up); add(del); add(mv)
            })
        }
        val ok = Dialogs.panel(
            parent,
            if (target == null) "添加目录权限" else "编辑目录权限",
            panel,
            "保存",
            430
        )
        if (!ok) return null
        return DirPerm(
            path = Perms.norm(pathField.text()),
            download = dl.isSelected,
            upload = up.isSelected,
            delete = del.isSelected,
            modify = mv.isSelected
        )
    }
}

/**
 * 附近设备：不再自动轮询，点「扫描」才开始听广播；
 * 结果排除本机（同一台机器上开着的共享不算「附近」）。
 */
class NearbyDevices(private val onPick: (Discovery.Peer) -> Unit) : JPanel() {

    private val listBox = JPanel()
    private val scanBtn = GlassButton("扫描附近设备", small = true)
    private val tip = label("未扫描：点「扫描附近设备」", 10.5f, TEXT_SUB)

    init {
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        alignmentX = java.awt.Component.LEFT_ALIGNMENT
        listBox.apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            alignmentX = java.awt.Component.LEFT_ALIGNMENT
        }
        val head = JPanel(FlowLayout(FlowLayout.LEFT, 8, 0)).apply {
            isOpaque = false
            alignmentX = java.awt.Component.LEFT_ALIGNMENT
            maximumSize = Dimension(Int.MAX_VALUE, 34)
            add(scanBtn)
            add(tip)
        }
        add(head)
        add(Box.createVerticalStrut(6))
        add(listBox)

        scanBtn.addActionListener { scan() }
    }

    fun scan() {
        scanBtn.isEnabled = false
        tip.text = "扫描中…（约 4 秒，需对方正在共享）"
        listBox.removeAll()
        refreshDeep(listBox)
        Thread {
            val found = runCatching { Discovery.scanOnce(4000) }.getOrDefault(emptyList())
            SwingUtilities.invokeLater {
                scanBtn.isEnabled = true
                tip.text = if (found.isEmpty()) "没找到别的设备" else "找到 ${found.size} 台"
                render(found)
            }
        }.apply { isDaemon = true }.start()
    }

    private fun render(peers: List<Discovery.Peer>) {
        listBox.removeAll()
        peers.forEach { p ->
            val row = GlassPanel(corner = 14, padding = 10).apply {
                layout = BorderLayout()
                alignmentX = java.awt.Component.LEFT_ALIGNMENT
                maximumSize = Dimension(Int.MAX_VALUE, 58)
                preferredSize = Dimension(560, 58)
                add(JPanel().apply {
                    isOpaque = false
                    layout = BoxLayout(this, BoxLayout.Y_AXIS)
                    add(label(p.name, 13f, TEXT_MAIN, true))
                    add(label("${p.host}:${p.port}　${if (p.tls) "FTPS" else "FTP"}　网页 ${p.webPort}", 10.5f, TEXT_SUB))
                }, BorderLayout.CENTER)
                add(GlassButton("连接", small = true).apply {
                    addActionListener { onPick(p) }
                }, BorderLayout.EAST)
            }
            listBox.add(row)
            listBox.add(Box.createVerticalStrut(6))
        }
        refreshDeep(listBox)
        refreshDeep(this)
    }
}

/** 行内小按钮：原来用文字链接的地方都换成它，颜色只当强调用 */
fun link(text: String, color: java.awt.Color, onClick: () -> Unit): GlassButton {
    val b = GlassButton(text, small = true)
    b.foreground = color
    b.addActionListener { onClick() }
    return b
}

/** BoxLayout 里改完内容后要往上递一次 layout 请求，否则新行不显示 */
fun refreshDeep(c: java.awt.Component?) {
    var cur = c
    var guard = 0
    while (cur != null && guard < 8) {
        (cur as? javax.swing.JComponent)?.let {
            if (it.layout != null) it.revalidate()
            it.repaint()
        }
        cur = cur.parent
        guard++
    }
}
