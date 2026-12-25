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
import java.awt.LayoutManager
import java.awt.RadialGradientPaint
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseMotionAdapter
import java.awt.geom.Point2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JPasswordField
import javax.swing.JTextField
import javax.swing.SwingUtilities

// ---------- 主题：跟随 Windows 深浅色（注册表 AppsUseLightTheme），读不到默认深色 ----------
object LanTheme {
    val dark: Boolean = runCatching {
        val p = ProcessBuilder(
            "reg", "query",
            "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
            "/v", "AppsUseLightTheme"
        ).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        !out.contains("0x1", ignoreCase = true)
    }.getOrDefault(true)
}

// ---------- 调色板（动态 getter：深浅色同一套名字，调用点不用改） ----------
val INK: Color get() = if (LanTheme.dark) Color(0x07, 0x0A, 0x1E) else Color(0xE8, 0xF0, 0xFA)
val TEXT_MAIN: Color get() = if (LanTheme.dark) Color(0xF6, 0xF9, 0xFF) else Color(0x0A, 0x1A, 0x2E)
val TEXT_SUB: Color get() = if (LanTheme.dark) Color(179, 255, 255, 255) else Color(0x99, 0x10, 0x20, 0x36)
val CYAN: Color get() = if (LanTheme.dark) Color(0x6F, 0xE3, 0xFF) else Color(0x0B, 0x7D, 0xB8)
val VIOLET: Color get() = if (LanTheme.dark) Color(0x9B, 0x8B, 0xFF) else Color(0x5A, 0x5F, 0xE6)
val MINT: Color get() = if (LanTheme.dark) Color(0x5B, 0xE0, 0xC4) else Color(0x0B, 0x95, 0x7C)
val WARN: Color get() = if (LanTheme.dark) Color(0xFF, 0x7A, 0x8A) else Color(0xC6, 0x3A, 0x4B)

/** 进度条等“轨道”底色：深色白 20%、浅色深 16% */
val TRACK_BG: Color get() = if (LanTheme.dark) Color(0x33, 0xFF, 0xFF, 0xFF) else Color(0x29, 0x0A, 0x1A, 0x2E)

/** 主按钮（青紫渐变）上的文字颜色 */
fun onPrimary(): Color = if (LanTheme.dark) Color(0x04, 0x10, 0x1F) else Color.WHITE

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

private fun alpha(c: Color, a: Float): Color =
    Color(c.red, c.green, c.blue, (a * 255).toInt().coerceIn(0, 255))

private fun hints(g2: Graphics2D) {
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
    g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
}

/**
 * 软件实现的液态玻璃（Swing 没有系统级 Backdrop 模糊，这里自己画）：
 * - 壁纸 = 深/浅两套渐变 + 3 团缓慢漂移的柔光；
 * - 玻璃浮层 = 把壁纸按组件位置裁出来 → 降采样再双线性放大当高斯模糊 → 圆角裁切 → 染色 + 镜面高光 + 高光边。
 */
object LiquidGlass {

    private data class WallKey(val w: Int, val h: Int, val step: Int, val dark: Boolean)
    private var wallKey: WallKey? = null
    private var wallImg: BufferedImage? = null

    private data class BlurKey(
        val id: Int, val w: Int, val h: Int, val x: Int, val y: Int,
        val step: Int, val dark: Boolean, val factor: Int
    )
    private val blurCache = object : LinkedHashMap<BlurKey, BufferedImage>(6, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<BlurKey, BufferedImage>?) = size > 12
    }

    private data class CardKey(val w: Int, val h: Int, val arc: Int, val dark: Boolean)
    private var cardKey: CardKey? = null
    private var cardImg: BufferedImage? = null

    fun phaseStep(phase: Double): Int =
        (((phase / (Math.PI * 2)) % 1.0 + 1.0) % 1.0 * 36).toInt().coerceIn(0, 35)

    fun paintWallpaper(g2: Graphics2D, w: Int, h: Int, phase: Double, dark: Boolean) {
        if (w <= 0 || h <= 0) return
        val wf = w.toFloat()
        val hf = h.toFloat()
        g2.paint = GradientPaint(
            0f, 0f, if (dark) Color(0x04, 0x07, 0x18) else Color(0xEA, 0xF2, 0xFD),
            0f, hf, if (dark) Color(0x08, 0x10, 0x28) else Color(0xEE, 0xF5, 0xFD)
        )
        g2.fillRect(0, 0, w, h)
        // 斜向亮带，让纯竖向渐变不那么单调
        g2.paint = GradientPaint(
            0f, 0f, Color(0, 0, 0, 0),
            wf, hf * 0.7f,
            if (dark) Color(0x1A, 0x18, 0x40, 140) else Color(0xD3, 0xE4, 0xFB, 120)
        )
        g2.fillRect(0, 0, w, h)

        val dx = (Math.sin(phase) * 0.10 * wf).toFloat()
        glow(g2, wf * 0.22f + dx, hf * 0.10f, wf * 0.80f,
            if (dark) Color(0x6F, 0xE3, 0xFF, 84) else Color(0x5C, 0xC8, 0xF5, 120))
        glow(g2, wf * 0.86f - dx, hf * 0.70f, wf * 0.84f,
            if (dark) Color(0x9B, 0x8B, 0xFF, 74) else Color(0x8F, 0x8D, 0xF5, 105))
        glow(g2, wf * 0.10f + dx * 1.4f, hf * 0.96f, wf * 0.66f,
            if (dark) Color(0x5B, 0xE0, 0xC4, 34) else Color(0x7F, 0xE3, 0xCE, 70))
    }

    private fun glow(g2: Graphics2D, cx: Float, cy: Float, radius: Float, color: Color) {
        if (radius <= 1f) return
        g2.paint = RadialGradientPaint(
            Point2D.Float(cx, cy), radius,
            floatArrayOf(0f, 1f),
            arrayOf(color, Color(color.red, color.green, color.blue, 0))
        )
        g2.fillOval((cx - radius).toInt(), (cy - radius).toInt(), (radius * 2).toInt(), (radius * 2).toInt())
    }

    @Synchronized
    private fun wallpaper(w: Int, h: Int, phase: Double, dark: Boolean): BufferedImage {
        val step = phaseStep(phase)
        val key = WallKey(w, h, step, dark)
        wallImg?.let { if (key == wallKey) return it }
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        hints(g)
        paintWallpaper(g, w, h, step / 36.0 * Math.PI * 2, dark)
        g.dispose()
        wallKey = key
        wallImg = img
        return img
    }

    /** 降采样再双线性拉回原尺寸 —— 廉价但观感不错的软件模糊 */
    fun blur(img: BufferedImage, factor: Int): BufferedImage {
        val f = factor.coerceAtLeast(1)
        val w = img.width
        val h = img.height
        val sw = (w / f).coerceAtLeast(1)
        val sh = (h / f).coerceAtLeast(1)
        val small = BufferedImage(sw, sh, BufferedImage.TYPE_INT_ARGB)
        val g1 = small.createGraphics()
        g1.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g1.drawImage(img, 0, 0, sw, sh, null)
        g1.dispose()
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g2 = out.createGraphics()
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g2.drawImage(small, 0, 0, w, h, null)
        g2.dispose()
        return out
    }

    /**
     * 玻璃浮层的底：找祖先 GlassRoot 的壁纸 → 按本组件在窗口中的位置裁一块 → 模糊 → 裁圆角画出来。
     * 找不到 GlassRoot（独立小窗口等）时退化为自身生成的一段柔光底。
     */
    fun paintBackdropGlass(g2: Graphics2D, comp: JComponent, w: Int, h: Int, arc: Float, blurFactor: Int = 6) {
        if (w <= 0 || h <= 0) return
        val dark = LanTheme.dark
        val shape = RoundRectangle2D.Float(0f, 0f, w.toFloat(), h.toFloat(), arc, arc)

        var root: GlassRoot? = null
        var p: java.awt.Container? = comp.parent
        while (p != null) {
            if (p is GlassRoot) { root = p; break }
            p = p.parent
        }
        val backdrop: BufferedImage? = if (root != null && root.width > 0 && root.height > 0) {
            val pt = SwingUtilities.convertPoint(comp, 0, 0, root)
            val key = BlurKey(System.identityHashCode(comp), w, h, pt.x, pt.y, phaseStep(root.phase), dark, blurFactor)
            blurCache[key] ?: run {
                val wall = wallpaper(root.width, root.height, root.phase, dark)
                val crop = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
                val cg = crop.createGraphics()
                cg.drawImage(wall, -pt.x, -pt.y, null)
                cg.dispose()
                val b = blur(crop, blurFactor)
                blurCache[key] = b
                b
            }
        } else null

        val oldClip = g2.clip
        g2.clip(shape)
        if (backdrop != null) g2.drawImage(backdrop, 0, 0, null) else g2.drawImage(localBlurred(w, h, dark), 0, 0, null)
        // 表面染色
        g2.color = if (dark) Color(255, 255, 255, 22) else Color(255, 255, 255, 120)
        g2.fill(shape)
        // 顶部镜面高光：左上亮 → 右下透明
        g2.paint = GradientPaint(
            0f, 0f, Color(255, 255, 255, if (dark) 86 else 170),
            w * 0.55f, h * 0.75f, Color(255, 255, 255, 0)
        )
        g2.fill(shape)
        // 底部内侧暗角
        g2.paint = GradientPaint(
            0f, h * 0.62f, Color(0, 8, 24, 0),
            0f, h.toFloat(), Color(0, 8, 24, if (dark) 48 else 14)
        )
        g2.fill(shape)
        g2.clip = oldClip
        // 高光描边：左上亮、右下柔
        g2.stroke = BasicStroke(1.1f)
        g2.paint = GradientPaint(
            0f, 0f, Color(255, 255, 255, if (dark) 200 else 250),
            w.toFloat(), h.toFloat(), Color(255, 255, 255, if (dark) 38 else 120)
        )
        g2.draw(shape)
    }

    /** 自生成柔光底：渐变 + 两团光斑，模糊后使用（用于弹窗卡片这种没有壁纸可采样的场景） */
    private fun localBlurred(w: Int, h: Int, dark: Boolean): BufferedImage {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        hints(g)
        if (dark) g.paint = GradientPaint(0f, 0f, Color(0x04, 0x07, 0x18), w * 0.8f, h.toFloat(), Color(0x1A, 0x17, 0x48))
        else g.paint = GradientPaint(0f, 0f, Color(0xE6, 0xF0, 0xFD), w * 0.8f, h.toFloat(), Color(0xCB, 0xDD, 0xF9))
        g.fillRect(0, 0, w, h)
        glow(g, w * 0.10f, h * 0.05f, w * 0.9f, if (dark) Color(0x6F, 0xE3, 0xFF, 150) else Color(0x4F, 0xC0, 0xF0, 160))
        glow(g, w * 0.92f, h * 0.92f, w * 0.95f, if (dark) Color(0x9B, 0x8B, 0xFF, 150) else Color(0x8F, 0x8D, 0xF5, 130))
        g.dispose()
        return blur(img, 9)
    }

    @Synchronized
    private fun dialogGlassImage(w: Int, h: Int, arc: Int, dark: Boolean): BufferedImage {
        val key = CardKey(w, h, arc, dark)
        cardImg?.let { if (key == cardKey) return it }
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g2 = img.createGraphics()
        hints(g2)
        val shape = RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, arc.toFloat(), arc.toFloat())
        // 落影（窗口逐像素透明，阴影画在卡片四周）
        g2.color = Color(0, 0, 0, if (dark) 70 else 34)
        g2.fill(RoundRectangle2D.Float(1f, 4f, w - 2f, h - 5f, arc.toFloat(), arc.toFloat()))
        val oldClip = g2.clip
        g2.clip(shape)
        g2.drawImage(localBlurred(w, h, dark), 0, 0, null)
        g2.color = if (dark) Color(255, 255, 255, 30) else Color(255, 255, 255, 140)
        g2.fill(shape)
        g2.paint = GradientPaint(0f, 0f, Color(255, 255, 255, if (dark) 72 else 150), w * 0.5f, h * 0.45f, Color(255, 255, 255, 0))
        g2.fill(shape)
        g2.paint = GradientPaint(0f, h * 0.66f, Color(0, 8, 24, 0), 0f, h.toFloat(), Color(0, 8, 24, if (dark) 40 else 10))
        g2.fill(shape)
        g2.clip = oldClip
        g2.stroke = BasicStroke(1.1f)
        g2.paint = GradientPaint(
            0f, 0f, Color(255, 255, 255, if (dark) 210 else 252),
            w.toFloat(), h.toFloat(), Color(255, 255, 255, if (dark) 50 else 130)
        )
        g2.draw(shape)
        g2.dispose()
        cardKey = key
        cardImg = img
        return img
    }

    /** 弹窗玻璃卡片底：模糊柔光 + 染色 + 高光 + 落影 */
    fun paintDialogGlass(g2: Graphics2D, w: Int, h: Int, arc: Float) {
        if (w <= 0 || h <= 0) return
        g2.drawImage(dialogGlassImage(w, h, arc.toInt(), LanTheme.dark), 0, 0, null)
    }
}

/** 全屏窗口底：深浅两套渐变壁纸 + 缓慢漂移的柔光 */
class GlassRoot(layout: LayoutManager) : JPanel(layout) {

    var phase = 0.0
        private set

    init {
        isOpaque = true
        background = INK
        val timer = javax.swing.Timer(55) {
            phase += 0.018
            if (phase > Math.PI * 2) phase = 0.0
            repaint()
        }
        timer.start()
    }

    override fun paintComponent(g: Graphics) {
        super.paintComponent(g)
        val g2 = g.create() as Graphics2D
        hints(g2)
        LiquidGlass.paintWallpaper(g2, width, height, phase, LanTheme.dark)
        g2.dispose()
    }
}

/**
 * 悬浮玻璃顶栏：真正“采样壁纸 + 模糊”的液态玻璃条，圆角胶囊外形，自带外投影。
 * 用法和普通 JPanel(BorderLayout) 一样。
 */
class GlassBar(private val corner: Int = 30) : JPanel(BorderLayout()) {

    init {
        isOpaque = false
        alignmentX = Component.LEFT_ALIGNMENT
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        hints(g2)
        val w = width
        val h = height
        if (w <= 0 || h <= 0) { g2.dispose(); return }
        val arc = corner.toFloat()
        val dark = LanTheme.dark
        // 外投影：几层逐渐扩散的半透明黑，让玻璃条“浮”在壁纸上
        for (i in 4 downTo 1) {
            g2.color = Color(0, 0, 0, if (dark) 8 + (4 - i) * 9 else 6 + (4 - i) * 4)
            g2.fill(
                RoundRectangle2D.Float(
                    2f - i, 3f + i * 1.6f,
                    w - 4f + i * 2f, h - 6f + i * 1.2f,
                    arc + i, arc + i
                )
            )
        }
        LiquidGlass.paintBackdropGlass(g2, this, w, h, arc, blurFactor = 6)
        g2.dispose()
    }
}

/**
 * 液态玻璃滚动条：只有一条半透明圆角滑块，不画轨道、不铺系统白底，
 * 滚动条后面直接透出壁纸。main() 里用 UIManager.put("ScrollBarUI", 类名) 全局启用。
 */
class GlassScrollBarUI : javax.swing.plaf.basic.BasicScrollBarUI() {

    override fun update(g: Graphics, c: JComponent) {
        // 跳过默认的系统底色填充，只画滑块
        paint(g, c)
    }

    override fun paintTrack(g: Graphics, c: JComponent, trackBounds: Rectangle) {
        // 轨道不画，透出后面的壁纸
    }

    override fun paintThumb(g: Graphics, c: JComponent, r: Rectangle) {
        if (r.isEmpty) return
        val g2 = g.create() as Graphics2D
        hints(g2)
        val hot = isThumbRollover || isDragging
        g2.color = if (LanTheme.dark) {
            Color(255, 255, 255, if (hot) 124 else 66)
        } else {
            Color(0x0A, 0x1A, 0x2E, if (hot) 112 else 56)
        }
        val inset = 2f
        val arc = (r.width - inset * 2).coerceAtLeast(1f)
        g2.fill(RoundRectangle2D.Float(r.x + inset, r.y + 2f, r.width - inset * 2, r.height - 4f, arc, arc))
        g2.dispose()
    }

    override fun createDecreaseButton(orientation: Int): JButton = zeroButton()

    override fun createIncreaseButton(orientation: Int): JButton = zeroButton()

    private fun zeroButton(): JButton = JButton().apply {
        preferredSize = Dimension(0, 0)
        minimumSize = Dimension(0, 0)
        maximumSize = Dimension(0, 0)
        isFocusable = false
        isContentAreaFilled = false
        isBorderPainted = false
    }

    override fun getPreferredSize(c: JComponent): Dimension {
        val d = super.getPreferredSize(c)
        return if (c is javax.swing.JScrollBar && c.orientation == javax.swing.JScrollBar.VERTICAL) {
            Dimension(8, d.height)
        } else {
            Dimension(d.width, 8)
        }
    }
}

/** 液态玻璃滚动面板：两个滚动条都换成 [GlassScrollBarUI]，内部滚动条一律透明底 */
class GlassScrollPane(view: Component? = null) : javax.swing.JScrollPane(view) {

    init {
        verticalScrollBar.setUI(GlassScrollBarUI())
        horizontalScrollBar.setUI(GlassScrollBarUI())
        verticalScrollBar.isOpaque = false
        horizontalScrollBar.isOpaque = false
    }
}

/** 品牌角标：青紫渐变圆角方块 + 「盒」字 */
class BrandBadge(private val badgeSize: Int = 38) : JComponent() {

    init {
        preferredSize = Dimension(badgeSize, badgeSize)
        minimumSize = Dimension(badgeSize, badgeSize)
        maximumSize = Dimension(badgeSize, badgeSize)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        hints(g2)
        val s = badgeSize.toFloat()
        val arc = s * 0.30f
        val shape = RoundRectangle2D.Float(0.5f, 0.5f, s - 1f, s - 1f, arc, arc)
        val dark = LanTheme.dark
        // 外发光
        g2.color = Color(CYAN.red, CYAN.green, CYAN.blue, 90)
        g2.fill(RoundRectangle2D.Float(0f, 2f, s, s, arc, arc))
        g2.paint = GradientPaint(
            0f, 0f, if (dark) Color(0x6F, 0xE3, 0xFF) else Color(0x2E, 0x9B, 0xE0),
            s, s, if (dark) Color(0x9B, 0x8B, 0xFF) else Color(0x6C, 0x6B, 0xF2)
        )
        g2.fill(shape)
        g2.paint = GradientPaint(0f, 0f, Color(255, 255, 255, 120), 0f, s * 0.6f, Color(255, 255, 255, 0))
        g2.fill(shape)
        g2.color = Color(255, 255, 255, 130)
        g2.stroke = BasicStroke(1f)
        g2.draw(shape)
        g2.font = uiFont(badgeSize * 0.42f, true)
        g2.color = onPrimary()
        val fm = g2.fontMetrics
        val tx = (badgeSize - fm.stringWidth("盒")) / 2f
        val ty = (badgeSize - fm.height) / 2f + fm.ascent
        g2.drawString("盒", tx, ty)
        g2.dispose()
    }
}

/** 材质卡片：实色竖向渐变 + 顶部镜面高光 + 渐亮描边 + 落影；solid=true 时是弹窗用的模糊玻璃卡 */
open class GlassPanel(
    private val corner: Int = 22,
    padding: Int = 16,
    onClick: (() -> Unit)? = null,
    /** 弹窗模式：真实模糊玻璃底（自带柔光壁纸采样） */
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
        hints(g2)
        val w = (width - 1).toFloat()
        val h = (height - 1).toFloat()
        val r = corner.toFloat()
        if (w <= 0f || h <= 0f) { g2.dispose(); return }

        if (solid) {
            LiquidGlass.paintDialogGlass(g2, width, height, r)
        } else {
            val dark = LanTheme.dark
            val shape = RoundRectangle2D.Float(0.5f, 0.5f, w, h, r, r)
            // 落影：两层，让卡片看起来浮在壁纸上
            g2.color = if (dark) Color(0, 0, 0, 52) else Color(0x1B, 0x3A, 0x66, 24)
            g2.fill(RoundRectangle2D.Float(1f, 4f, w - 2f, h - 5f, r, r))
            g2.color = if (dark) Color(0, 0, 0, 32) else Color(0x1B, 0x3A, 0x66, 14)
            g2.fill(RoundRectangle2D.Float(3f, 8f, w - 6f, h - 9f, r, r))
            // 材质主体：上亮下暗的实色渐变
            g2.paint = if (dark) {
                GradientPaint(0f, 0f, Color(0x15, 0x20, 0x3C), 0f, h, Color(0x0D, 0x15, 0x2B))
            } else {
                GradientPaint(0f, 0f, Color(0xFF, 0xFF, 0xFF), 0f, h, Color(0xF2, 0xF7, 0xFE))
            }
            g2.fill(shape)
            // 顶部高光带（液态玻璃反光）
            g2.paint = GradientPaint(
                0f, 0f, Color(255, 255, 255, if (dark) 22 else 150),
                0f, Math.min(h * 0.5f, 70f), Color(255, 255, 255, 0)
            )
            g2.fill(shape)
            // 高光描边
            g2.stroke = BasicStroke(1f)
            g2.paint = GradientPaint(
                0f, 0f, Color(255, 255, 255, if (dark) 82 else 255),
                w, h, Color(255, 255, 255, if (dark) 16 else 70)
            )
            g2.draw(shape)
        }
        g2.dispose()
        super.paintComponent(g)
    }
}

/** 胶囊玻璃按钮：主按钮青紫渐变 + 发光，次按钮为半透明白片；按下内缩回弹 */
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
        foreground = if (primary) onPrimary() else TEXT_MAIN
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        border = BorderFactory.createEmptyBorder(
            if (small) 6 else 10, if (small) 13 else 17,
            if (small) 6 else 10, if (small) 13 else 17
        )
        addMouseListener(object : MouseAdapter() {
            override fun mouseEntered(e: MouseEvent) { hover = true; repaint() }
            override fun mouseExited(e: MouseEvent) { hover = false; pressed = false; repaint() }
            override fun mousePressed(e: MouseEvent) { pressed = true; repaint() }
            override fun mouseReleased(e: MouseEvent) { pressed = false; repaint() }
        })
    }

    /** 切换主 / 次样式（协议选择、Tab 分段选中态都用它） */
    fun setPrimary(v: Boolean) {
        if (primary == v) return
        primary = v
        foreground = if (v) onPrimary() else TEXT_MAIN
        repaint()
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        hints(g2)
        val dark = LanTheme.dark
        val w = width.toFloat()
        val h = height.toFloat()
        // 按下：整体内缩 1.5px，做出“压下去”的触感
        val inset = if (pressed) 1.5f else 0f
        val arc = h - 1f
        val shape = RoundRectangle2D.Float(inset, inset, w - 1f - inset * 2, h - 1f - inset * 2, arc, arc)

        if (primary) {
            // 彩色外发光
            g2.color = Color(CYAN.red, CYAN.green, CYAN.blue, if (pressed) 36 else if (hover) 86 else 52)
            g2.fill(RoundRectangle2D.Float(1f, 2.5f, w - 2f, h - 2f, arc, arc))
            val a = if (pressed) 0.82f else if (hover) 1f else 0.95f
            g2.paint = GradientPaint(0f, 0f, alpha(CYAN, a), w, 0f, alpha(VIOLET, a))
        } else {
            g2.paint = if (dark) {
                GradientPaint(
                    0f, 0f, Color(255, 255, 255, if (hover) 82 else 48),
                    0f, h, Color(255, 255, 255, if (hover) 38 else 16)
                )
            } else {
                GradientPaint(
                    0f, 0f, Color(255, 255, 255, if (hover) 252 else 228),
                    0f, h, Color(255, 255, 255, if (hover) 232 else 188)
                )
            }
        }
        g2.fill(shape)

        // 顶部镜面高光
        g2.paint = GradientPaint(
            0f, inset, Color(255, 255, 255, if (primary) 130 else if (dark) 72 else 170),
            0f, h * 0.58f, Color(255, 255, 255, 0)
        )
        g2.fill(shape)

        // 高光描边
        g2.stroke = BasicStroke(if (primary) 1.1f else 1f)
        g2.paint = if (primary) {
            GradientPaint(
                0f, inset, Color(255, 255, 255, 205),
                w, h, Color(255, 255, 255, 90)
            )
        } else if (dark) {
            GradientPaint(
                0f, inset, Color(255, 255, 255, 100),
                w, h, Color(255, 255, 255, 26)
            )
        } else {
            Color(0x0A, 0x1A, 0x2E, 42)
        }
        g2.draw(shape)
        g2.dispose()
        super.paintComponent(g)
    }
}

/**
 * 自绘的圆角输入框。
 * 关键是**不调用** super.paintComponent：背景、描边全自己画，里面的 JTextField 只当透明的文字层用。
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
        input.addFocusListener(object : FocusAdapter() {
            override fun focusGained(e: FocusEvent) {
                focused = true
                repaint()
            }

            override fun focusLost(e: FocusEvent) {
                focused = false
                repaint()
            }
        })
        add(input, BorderLayout.CENTER)
        preferredSize = Dimension(width, 40)
        maximumSize = Dimension(Int.MAX_VALUE, 40)
        minimumSize = Dimension(80, 40)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        hints(g2)
        val dark = LanTheme.dark
        val w = width - 1f
        val h = height - 1f
        val shape = RoundRectangle2D.Float(0.5f, 0.5f, w, h, 15f, 15f)
        // 一点点下沉感，避免看起来像贴纸
        g2.color = if (dark) Color(0, 0, 0, 46) else Color(0x1B, 0x3A, 0x66, 16)
        g2.fill(RoundRectangle2D.Float(1.5f, 2.5f, w, h, 15f, 15f))
        // 实底
        g2.color = if (dark) Color(0x0A, 0x11, 0x24) else Color(0xFF, 0xFF, 0xFF)
        g2.fill(shape)
        // 顶部微高光
        g2.paint = GradientPaint(0f, 0f, Color(255, 255, 255, if (dark) 14 else 0), 0f, h * 0.6f, Color(255, 255, 255, 0))
        g2.fill(shape)
        // 聚焦：内圈柔光 + 青色描边
        if (focused) {
            g2.stroke = BasicStroke(3.2f)
            g2.color = Color(CYAN.red, CYAN.green, CYAN.blue, 56)
            g2.draw(RoundRectangle2D.Float(2f, 2f, w - 3f, h - 3f, 13f, 13f))
        }
        g2.stroke = BasicStroke(if (focused) 1.6f else 1f)
        g2.color = if (focused) CYAN else if (dark) Color(255, 255, 255, 58) else Color(0x0A, 0x1A, 0x2E, 46)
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