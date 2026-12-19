package com.lanbox.fileshare.util

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.net.URLDecoder
import java.net.URLEncoder

/** 连接串：lanbox://connect?type=ftps&host=1.2.3.4&port=2121&user=lanbox&name=手机&web=8080 */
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
        type: String, host: String, port: Int, user: String, name: String, webPort: Int,
        password: String = ""
    ): String {
        val pairs = mutableListOf(
            "type" to type,
            "host" to host,
            "port" to port.toString(),
            "user" to user,
            "name" to name,
            "web" to webPort.toString()
        )
        if (password.isNotEmpty()) pairs.add("pwd" to password)
        val q = pairs.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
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
        val port = map["port"]?.toIntOrNull() ?: 21
        return Parsed(
            type = map["type"] ?: "ftp",
            host = host,
            port = port,
            user = map["user"] ?: "",
            name = map["name"] ?: host,
            webPort = map["web"]?.toIntOrNull() ?: 8080,
            password = map["pwd"] ?: ""
        )
    }
}

/** 二维码位图：黑码白底，放在深色卡片上时外面套一层白色圆角 */
object Qr {
    fun bitmap(text: String, size: Int = 720): Bitmap {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 2
        )
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val offset = y * w
            for (x in 0 until w) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }
}
