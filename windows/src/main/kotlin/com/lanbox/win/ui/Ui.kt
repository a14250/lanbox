package com.lanbox.win.ui

import java.awt.BasicStroke
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GridLayout
import java.awt.event.MouseMotionAdapter
import java.awt.LayoutManager
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.Point2D
import java.awt.geom.RoundRectangle2D
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JPasswordField
import javax.swing.JTextField

// ---------- 调色板 ----------
val INK = Color(0x07, 0x0A, 0x1E)
val TEXT_MAIN = Color(0xF6, 0xF9, 0xFF)
val TEXT_SUB = Color(179, 255, 255, 255)
val CYAN = Color(0x6F, 0xE3, 0xFF)
val VIOLET = Color(0x9B, 0x8B, 0xFF)
val MINT = Color(0x5B, 0xE0, 0xC4)
val WARN = Color(0xFF, 0x7A, 0x8A)

private val CJK_FONT: String = run {
    val candidates = listOf("Microsoft YaHei UI", "Microsoft YaHei", "PingFang SC", "Noto Sans CJK SC", "SansSerif")
    val available = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
    candidates.firstOrNull { it in available } ?: "SansSerif"
}

/** 高清屏缩放系数：JVM 已按系统 DPI 整体放大时为 1，仅用于少量需要手动补偿的场景 */
val DPI_SCALE: Double = run {
    runCatching {
        val cfg = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
            .defaultScreenDevice.defaultConfiguration
        cfg.defaultTransform.scaleX
    }.getOrDefault(1.0).coerceIn(1.0, 3.0)
}

/** 全局字号微调档位：字体整体提一档，配合系统 DPI 缩放阅读更舒服 */
private const val FONT_STEP = 1.2f

fun uiFont(size: Float, bold: Boolean = false): Font =
    Font(CJK_FONT, if (bold) Font.BOLD else Font.PLAIN, Math.round(size + FONT_STEP))

/** 深色底 + 两团缓慢呼吸的青紫光晕 */
class GlassRoot(layout: LayoutManager) : JPanel(layout) {

    private var phase = 0.0

    init {
        isOpaque = true
        background = INK
        val timer = javax.swing.Timer(45) {
            phase += 0.014
            if (phase > Math.PI * 2) phase = 0.0
            repaint()
        }
        timer.start()
    }

    override fun paintComponent(g: Graphics) {
        super.paintComponent(g)
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)

        val w = width.toFloat()
        val h = height.toFloat()
        g2.paint = GradientPaint(0f, 0f, Color(0x07, 0x0A, 0x1E), 0f, h, Color(0x0A, 0x12, 0x30))
        g2.fillRect(0, 0, width, height)

        val dx = (Math.sin(phase) * 0.12 * w).toFloat()
        drawGlow(g2, w * 0.26f + dx, h * 0.16f, w * 0.78f, Color(0x6F, 0xE3, 0xFF, 58))
        drawGlow(g2, w * 0.82f - dx, h * 0.80f, w * 0.72f, Color(0x9B, 0x8B, 0xFF, 50))

        g2.dispose()
    }

    private fun drawGlow(g2: Graphics2D, cx: Float, cy: Float, radius: Float, color: Color) {
        val paint = RadialGradientPaint(
            Point2D.Float(cx, cy), radius,
            floatArrayOf(0f, 1f),
            arrayOf(color, Color(color.red, color.green, color.blue, 0))
        )
        g2.paint = paint
        g2.fillOval((cx - radius).toInt(), (cy - radius).toInt(), (radius * 2).toInt(), (radius * 2).toInt())
    }
}

/** 玻璃卡片：半透明白渐变 + 高光描边 + 圆角 */
open class GlassPanel(
    private val corner: Int = 22,
    padding: Int = 16,
    onClick: (() -> Unit)? = null,
    /** 弹窗模式：底板几乎不透明，避免文字和字段跟后面的窗口糊在一起 */
    private val solid: Boolean = false
) : JPanel() {

    init {
        isOpaque = false
        border = BorderFactory.createEmptyBorder(padding, padding, padding, padding)
        if (onClick != null) {
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    onClick()
                }
            })
        }
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        val w = (width - 1).toFloat()
        val h = (height - 1).toFloat()
        val r = corner.toFloat()
        val shape = RoundRectangle2D.Float(0f, 0f, w, h, r, r)

        // 落影：让卡片看起来浮在背景上
        g2.color = Color(0, 0, 0, 70)
        g2.fill(RoundRectangle2D.Float(1f, 5f, w - 2f, h - 6f, r, r))
        g2.color = Color(0, 0, 0, 40)
        g2.fill(RoundRectangle2D.Float(3f, 8f, w - 6f, h - 10f, r, r))

        // 玻璃主体：上亮下暗
        if (solid) {
            // 弹窗底板：先铺实底，再叠一层很淡的高光，保证文字对比度
            g2.color = Color(15, 22, 40, 246)
            g2.fill(shape)
            g2.paint = GradientPaint(0f, 0f, Color(120, 190, 255, 26), 0f, h, Color(120, 190, 255, 4), false)
            g2.fill(shape)
            g2.paint = GradientPaint(0f, 0f, Color(240, 250, 255, 40), 0f, h * 0.22f, Color(255, 255, 255, 0))
            g2.fill(shape)
        } else {
            g2.paint = GradientPaint(0f, 0f, Color(255, 255, 255, 34), w * 0.35f, h * 0.5f, Color(255, 255, 255, 8), true)
            g2.fill(shape)
            // 顶部高光带（液态玻璃的“反光”）
            g2.paint = GradientPaint(0f, 0f, Color(240, 250, 255, 64), 0f, h * 0.26f, Color(255, 255, 255, 0))
            g2.fill(shape)
            // 底部内侧暗角
            g2.paint = GradientPaint(0f, h * 0.70f, Color(0, 8, 24, 0), 0f, h, Color(0, 8, 24, 34))
            g2.fill(shape)
        }

        // 双描边：外圈亮、内圈柔和
        g2.stroke = BasicStroke(1f)
        g2.color = Color(200, 235, 255, 108)
        g2.draw(shape)
        g2.color = Color(255, 255, 255, 46)
        g2.draw(RoundRectangle2D.Float(1.5f, 1.5f, w - 3f, h - 3f, r, r))

        g2.dispose()
        super.paintComponent(g)
    }
}

/** 玻璃按钮：主按钮为青紫渐变，次按钮为半透明白 */
class GlassButton(
    text: String,
    private var primary: Boolean = false,
    private val small: Boolean = false
) : JButton(text) {

    private var hover = false
    private var pressed = false

    init {
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        isOpaque = false
        alignmentX = Component.LEFT_ALIGNMENT
        font = uiFont(if (small) 11.5f else 13f, true)
        foreground = if (primary) Color(0x06, 0x12, 0x2A) else TEXT_MAIN
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        border = BorderFactory.createEmptyBorder(
            if (small) 6 else 10, if (small) 12 else 16,
            if (small) 6 else 10, if (small) 12 else 16
        )
        addMouseListener(object : MouseAdapter() {
            override fun mouseEntered(e: MouseEvent) { hover = true; repaint() }
            override fun mouseExited(e: MouseEvent) { hover = false; repaint() }
            override fun mousePressed(e: MouseEvent) { pressed = true; repaint() }
            override fun mouseReleased(e: MouseEvent) { pressed = false; repaint() }
        })
    }

    /** 切换主 / 次样式（协议选择这类「选中态」用） */
    fun setPrimary(v: Boolean) {
        if (primary == v) return
        primary = v
        foreground = if (v) Color(0x06, 0x12, 0x2A) else TEXT_MAIN
        repaint()
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        val w = width.toFloat()
        val h = height.toFloat()
        val arc = h - 1
        val shape = RoundRectangle2D.Float(0f, 0f, w - 1, h - 1, arc, arc)
        val alpha = if (pressed) 0.75f else if (hover) 1f else 0.92f
        g2.paint = if (primary) {
            GradientPaint(0f, 0f, alpha(CYAN, alpha), w, 0f, alpha(VIOLET, alpha))
        } else {
            GradientPaint(
                0f, 0f, Color(255, 255, 255, if (hover) 78 else 50),
                0f, h, Color(255, 255, 255, if (hover) 32 else 16)
            )
        }
        g2.fill(shape)
        g2.paint = Color(255, 255, 255, if (primary) 88 else if (hover) 88 else 56)
        g2.stroke = BasicStroke(1f)
        g2.draw(shape)
        g2.dispose()
        super.paintComponent(g)
    }
}

private fun alpha(c: Color, a: Float): Color =
    Color(c.red, c.green, c.blue, (a * 255).toInt().coerceIn(0, 255))

/**
 * 自绘的圆角输入框。
 * 关键是**不调用** super.paintComponent：以前用 GlassPanel 包 JTextField，
 * 每个平台的 L&F 都会自己刷一层白底/渐变，于是字段和卡片之间出现一条「断层」。
 * 这里背景、描边全自己画，里面的 JTextField 只当透明的文字层用。
 */
class GlassField(
    placeholder: String = "",
    secret: Boolean = false,
    width: Int = 200
) : JPanel(BorderLayout()) {

    val input: JTextField = if (secret) JPasswordField(width) else JTextField(width)
    private var focused = false

    init {
        isOpaque = false
        alignmentX = Component.LEFT_ALIGNMENT
        input.isOpaque = false
        input.border = BorderFactory.createEmptyBorder(9, 12, 9, 12)
        input.font = uiFont(13f)
        input.foreground = TEXT_MAIN
        input.caretColor = CYAN
        input.background = Color(0, 0, 0, 0)
        input.toolTipText = placeholder
        input.addFocusListener(object : java.awt.event.FocusAdapter() {
            override fun focusGained(e: java.awt.event.FocusEvent) {
                focused = true; repaint()
            }

            override fun focusLost(e: java.awt.event.FocusEvent) {
                focused = false; repaint()
            }
        })
        add(input, BorderLayout.CENTER)
        preferredSize = Dimension(width, 40)
        maximumSize = Dimension(Int.MAX_VALUE, 40)
        minimumSize = Dimension(80, 40)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        val w = width - 1f
        val h = height - 1f
        val shape = RoundRectangle2D.Float(0.5f, 0.5f, w, h, 14f, 14f)
        // 一点点下沉感，避免看起来像贴纸
        g2.color = Color(0, 0, 0, 46)
        g2.fill(RoundRectangle2D.Float(1.5f, 2.5f, w, h, 14f, 14f))
        g2.color = Color(255, 255, 255, if (focused) 40 else 26)
        g2.fill(shape)
        g2.paint = GradientPaint(0f, 0f, Color(255, 255, 255, if (focused) 30 else 18), 0f, h, Color(255, 255, 255, 0))
        g2.fill(shape)
        g2.stroke = BasicStroke(if (focused) 1.6f else 1f)
        g2.color = if (focused) CYAN else Color(255, 255, 255, 72)
        g2.draw(shape)
        g2.dispose()
        // 故意不调 super.paintComponent：背景由上面自己画，文字层交给子组件
    }

    fun text(): String =
        if (input is JPasswordField) String((input as JPasswordField).password) else input.text

    fun setText(v: String) {
        input.text = v
        if (input is JPasswordField) (input as JPasswordField).caretPosition = v.length
        else input.caretPosition = 0
    }
}

/** 圆角输入框（带上方小标题） */
class FieldRow(text: String, placeholder: String, secret: Boolean = false) : JPanel() {

    private val field = GlassField(placeholder = placeholder, secret = secret)

    init {
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        val lb = JLabel(text).apply {
            font = uiFont(11.5f)
            foreground = TEXT_SUB
            alignmentX = LEFT_ALIGNMENT
        }
        field.alignmentX = LEFT_ALIGNMENT
        add(lb)
        add(Box.createVerticalStrut(4))
        add(field)
        alignmentX = Component.LEFT_ALIGNMENT
        maximumSize = Dimension(Int.MAX_VALUE, 62)
    }

    fun value(): String = field.text()

    fun setValue(v: String) = field.setText(v)
}

fun label(text: String, size: Float = 13f, color: Color = TEXT_MAIN, bold: Boolean = false): JLabel =
    JLabel(text).apply {
        font = uiFont(size, bold)
        foreground = color
        alignmentX = Component.LEFT_ALIGNMENT
    }

/**
 * 弹窗头：系统标题栏在 Windows 上会刷成一条紫红色的金属条，跟整体完全不搭，
 * 所以弹窗一律 setUndecorated(true)，用这条玻璃头代替（可拖动、右上角关闭）。
 */
fun glassDialogHeader(title: String, dlg: javax.swing.JDialog, subtitle: String? = null): JPanel {
    val bar = JPanel(BorderLayout(8, 0)).apply {
        isOpaque = false
        border = BorderFactory.createEmptyBorder(0, 2, 10, 2)
        maximumSize = Dimension(Int.MAX_VALUE, if (subtitle == null) 34 else 52)
        alignmentX = Component.LEFT_ALIGNMENT
    }
    val texts = JPanel().apply {
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        add(label(title, 16f, TEXT_MAIN, true))
        if (subtitle != null) add(label(subtitle, 10.5f, TEXT_SUB))
    }
    bar.add(texts, BorderLayout.CENTER)
    bar.add(GlassButton("×", small = true).apply {
        preferredSize = Dimension(36, 28)
        addActionListener { dlg.dispose() }
    }, BorderLayout.EAST)

    val anchor = intArrayOf(0, 0)
    bar.addMouseListener(object : MouseAdapter() {
        override fun mousePressed(e: MouseEvent) {
            anchor[0] = e.x
            anchor[1] = e.y
        }
    })
    bar.addMouseMotionListener(object : MouseMotionAdapter() {
        override fun mouseDragged(e: MouseEvent) {
            val loc = bar.locationOnScreen
            dlg.setLocation(loc.x + e.x - anchor[0], loc.y + e.y - anchor[1])
        }
    })
    return bar
}
