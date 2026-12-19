package com.lanbox.win.util

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.awt.image.BufferedImage
import java.net.URLDecoder
import java.net.URLEncoder

/** 连接串：lanbox://connect?type=ftps&host=1.2.3.4&port=2121&user=lanbox&name=电脑&web=8080 */
object ShareLink {

    data class Parsed(
        val type: String,
        val host: String,
        val port: Int,
        val user: String,
        val name: String,
        val webPort: Int,
        /** 只有勾了「带上账号密码」才有值 */
        val password: String = ""
    )

    fun build(
        type: String,
        host: String,
        port: Int,
        user: String,
        name: String,
        webPort: Int,
        password: String = ""
    ): String {
        val items = mutableListOf(
            "type" to type,
            "host" to host,
            "port" to port.toString(),
            "user" to user,
            "name" to name,
            "web" to webPort.toString()
        )
        if (password.isNotEmpty()) items.add("pwd" to password)
        val q = items.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        return "lanbox://connect?$q"
    }

    fun parse(raw: String): Parsed? {
        val text = raw.trim()
        if (!text.startsWith("lanbox://", ignoreCase = true)) return null
        val query = text.substringAfter('?', "")
        if (query.isEmpty()) return null
        val map = LinkedHashMap<String, String>()
        query.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val k = pair.substringBefore('=')
            val v = pair.substringAfter('=', "")
            map[runCatching { URLDecoder.decode(k, "UTF-8") }.getOrDefault(k)] =
                runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
        }
        val host = map["host"] ?: return null
        return Parsed(
            type = map["type"] ?: "ftp",
            host = host,
            port = map["port"]?.toIntOrNull() ?: 21,
            user = map["user"] ?: "",
            name = map["name"] ?: host,
            webPort = map["web"]?.toIntOrNull() ?: 8080,
            password = map["pwd"] ?: ""
        )
    }
}

/** 二维码图形：黑码白底，Swing 里包成 ImageIcon 显示 */
object Qr {
    fun image(text: String, size: Int = 320): BufferedImage {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 1
        )
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val img = BufferedImage(matrix.width, matrix.height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                img.setRGB(x, y, if (matrix.get(x, y)) 0x000000 else 0xFFFFFF)
            }
        }
        return img
    }
}
