package com.lanbox.win.ui

import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Dialog
import java.awt.Dimension
import java.awt.FlowLayout
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JDialog
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * 应用内统一弹窗：暗色玻璃底 + 同一套圆角字段和按钮。
 * 不再用 JOptionPane —— 那是系统灰底原生框，跟主界面完全两个风格。
 */
object Dialogs {

    private fun build(
        owner: Component?,
        title: String,
        body: JPanel,
        okText: String,
        cancelText: String?,
        width: Int,
        onOk: (JDialog) -> Unit
    ): JDialog {
        val window = owner?.let { SwingUtilities.getWindowAncestor(it) }
        val dlg = JDialog(window, title, Dialog.ModalityType.APPLICATION_MODAL)
        dlg.background = INK
        runCatching { dlg.isUndecorated = true }

        val card = GlassPanel(corner = 22, padding = 20, solid = true).apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(glassDialogHeader(title, dlg))
            add(Box.createVerticalStrut(6))
            body.alignmentX = Component.LEFT_ALIGNMENT
            add(body)
            add(Box.createVerticalStrut(16))
            val row = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0)).apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                maximumSize = Dimension(Int.MAX_VALUE, 44)
            }
            if (cancelText != null) {
                row.add(GlassButton(cancelText).apply { addActionListener { dlg.dispose() } })
            }
            row.add(GlassButton(okText, primary = true).apply { addActionListener { onOk(dlg) } })
            add(row)
        }
        val pad = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(14, 14, 14, 14)
            add(card, BorderLayout.CENTER)
        }
        dlg.contentPane = JPanel(BorderLayout()).apply {
            isOpaque = false
            add(pad, BorderLayout.CENTER)
        }
        dlg.pack()
        dlg.setSize(maxOf(dlg.width, width), dlg.height)
        // 弹窗外框做成真透明（无边框窗口才支持逐像素透明），只留圆角卡片 + 落影
        val canSeeThrough = runCatching {
            java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                .defaultScreenDevice.isWindowTranslucencySupported(
                    java.awt.GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT
                )
        }.getOrDefault(false)
        if (canSeeThrough) dlg.background = Color(0, 0, 0, 0)
        dlg.setLocationRelativeTo(owner)
        return dlg
    }

    private fun messageBody(message: String): JPanel = JPanel().apply {
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        message.split("\n").forEach { line ->
            val l = JLabel(line)
            l.font = uiFont(12.5f)
            l.foreground = TEXT_MAIN
            l.alignmentX = Component.LEFT_ALIGNMENT
            add(l)
        }
    }

    /** 单行文本输入；取消或留空返回 null */
    fun text(
        owner: Component?,
        title: String,
        fieldLabel: String,
        initial: String = "",
        secret: Boolean = false,
        hint: String = ""
    ): String? {
        val field = GlassField(secret = secret, width = 300).apply { setText(initial) }
        val body = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(label(fieldLabel, 11.5f, TEXT_SUB))
            add(Box.createVerticalStrut(4))
            add(field)
            if (hint.isNotBlank()) {
                add(Box.createVerticalStrut(6))
                add(label(hint, 10.5f, TEXT_SUB))
            }
        }
        var result: String? = null
        val dlg = build(owner, title, body, "确定", "取消", 380) { d ->
            result = field.text()
            if (!result.isNullOrBlank()) d.dispose()
        }
        field.input.addActionListener {
            result = field.text()
            if (!result.isNullOrBlank()) dlg.dispose()
        }
        dlg.rootPane.defaultButton = null
        SwingUtilities.invokeLater { field.input.requestFocusInWindow() }
        dlg.isVisible = true
        return result?.takeIf { it.isNotBlank() }
    }

    /** 两选一确认 */
    fun confirm(
        owner: Component?,
        title: String,
        message: String,
        okText: String = "确定",
        cancelText: String = "取消"
    ): Boolean {
        var ok = false
        val dlg = build(owner, title, messageBody(message), okText, cancelText, 360) { d ->
            ok = true
            d.dispose()
        }
        dlg.isVisible = true
        return ok
    }

    /** 只有「知道了」的提示 */
    fun info(owner: Component?, title: String, message: String) {
        val dlg = build(owner, title, messageBody(message), "知道了", null, 340) { d -> d.dispose() }
        dlg.isVisible = true
    }

    /** 多选一：返回按钮下标，关窗返回 null */
    fun choice(
        owner: Component?,
        title: String,
        message: String,
        options: List<String>
    ): Int? {
        var picked: Int? = null
        val window = owner?.let { SwingUtilities.getWindowAncestor(it) }
        val dlg = JDialog(window, title, Dialog.ModalityType.APPLICATION_MODAL)
        dlg.background = INK
        runCatching { dlg.isUndecorated = true }
        val card = GlassPanel(corner = 22, padding = 20, solid = true).apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(glassDialogHeader(title, dlg))
            add(Box.createVerticalStrut(6))
            add(messageBody(message))
            add(Box.createVerticalStrut(16))
            val row = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0)).apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                maximumSize = Dimension(Int.MAX_VALUE, 44)
            }
            options.forEachIndexed { i, text ->
                row.add(GlassButton(text, primary = i == 0).apply {
                    addActionListener { picked = i; dlg.dispose() }
                })
            }
            add(row)
        }
        val pad = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(14, 14, 14, 14)
            add(card, BorderLayout.CENTER)
        }
        dlg.contentPane = GlassRoot(BorderLayout()).apply { add(pad, BorderLayout.CENTER) }
        dlg.pack()
        dlg.setSize(maxOf(dlg.width, 380), dlg.height)
        dlg.setLocationRelativeTo(owner)
        dlg.isVisible = true
        return picked
    }

    /** 自定义内容面板 + 保存/取消 */
    fun panel(
        owner: Component?,
        title: String,
        body: JPanel,
        okText: String = "保存",
        width: Int = 420
    ): Boolean {
        var ok = false
        val dlg = build(owner, title, body, okText, "取消", width) { d ->
            ok = true
            d.dispose()
        }
        dlg.isVisible = true
        return ok
    }
}
