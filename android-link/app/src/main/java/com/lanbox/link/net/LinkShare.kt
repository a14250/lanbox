package com.lanbox.link.net

import java.net.HttpURLConnection
import java.net.URL
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 公网直链（单文件 / 单文件夹）。
 *
 * 与「我的共享」是两套东西：
 * · 共享 = 整个目录 + 账号密码，走 FTP / 网页；
 * · 直链 = 只把用户挑中的那一个文件或文件夹，用一条带令牌的网址放出去，
 *   别人不需要账号，输对提取码就能下，到期或手动关闭立即失效。
 *
 * 公网怎么通：IPv6 只要有全局地址就是端到端直连；IPv4 靠路由器 DMZ / 端口映射，
 * 本程序不去改路由器配置，只在界面上把该给的信息（端口、内网 IP、出口 IP）说清楚。
 */
class LinkItem(
    val token: String,
    val target: File,
    val name: String,
    val isDir: Boolean,
    /** 4 位提取码；空串表示这条不需要提取码 */
    @Volatile var code: String,
    /** 到期时间戳；0 表示永久 */
    @Volatile var expireAt: Long,
    /** 关闭后链接立刻失效，重新开启即可恢复（不删任务） */
    @Volatile var enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    /** 公网 IPv4 这一路是否放行 */
    @Volatile var openV4: Boolean = true,
    /** 公网 IPv6 这一路是否放行 */
    @Volatile var openV6: Boolean = true,
    /** 局域网 / 本机自测这一路是否放行 */
    @Volatile var openLan: Boolean = true
) {
    val expired: Boolean get() = expireAt > 0 && System.currentTimeMillis() >= expireAt
    val alive: Boolean get() = enabled && !expired

    /** 某一路是否可访问；总开关关了就是全关 */
    fun open(channel: Channel): Boolean = enabled && when (channel) {
        Channel.LAN -> openLan
        Channel.V4 -> openV4
        Channel.V6 -> openV6
    }

    fun setOpen(channel: Channel, on: Boolean) {
        when (channel) {
            Channel.LAN -> openLan = on
            Channel.V4 -> openV4 = on
            Channel.V6 -> openV6 = on
        }
    }

    /** 关掉某一路后，界面上这一行显示成什么样 */
    fun channelStateText(channel: Channel): String = when {
        !enabled -> "总开关已关"
        !open(channel) -> "这一路已关"
        expired -> "已过期"
        else -> "开启"
    }

    val stateText: String
        get() = when {
            !enabled -> "已关闭"
            expired -> "已过期"
            expireAt == 0L -> "永久有效"
            else -> "剩余 " + leftText(expireAt - System.currentTimeMillis())
        }
}

/** 访问来源的三条通道：局域网（含本机回环）、公网 IPv4、公网 IPv6 */
enum class Channel(val tag: String) {
    LAN("局域网"),
    V4("公网 IPv4"),
    V6("公网 IPv6")
}

/** 一条可以直接发给别人的下载地址，带上它属于哪条通道，界面据此做单独开关 */
class LinkUrl(val tag: String, val url: String, val channel: Channel)

/**
 * 判断来访地址属于哪条通道：私有 / 回环 / 链路本地 / ULA 算局域网，其余按地址族分 IPv4、IPv6。
 * 注意双栈 socket 可能把 IPv4 来源报成 ::ffff:a.b.c.d，先剥掉前缀再判。
 */
fun channelOfIp(rawIp: String): Channel {
    var ip = rawIp.substringBefore('%').trim()
    if (ip.startsWith("::ffff:", true)) ip = ip.substring(7)
    if (ip == "::1" || ip == "0:0:0:0:0:0:0:1" || ip.startsWith("127.")) return Channel.LAN
    if (ip.contains(':')) {
        val low = ip.lowercase(Locale.US)
        if (low.startsWith("fe8") || low.startsWith("fe9") ||
            low.startsWith("fea") || low.startsWith("feb")
        ) return Channel.LAN
        if (low.startsWith("fc") || low.startsWith("fd")) return Channel.LAN
        return Channel.V6
    }
    val p = ip.split('.')
    if (p.size == 4) {
        val a = p[0].toIntOrNull() ?: return Channel.V4
        val b = p[1].toIntOrNull() ?: return Channel.V4
        if (a == 10) return Channel.LAN
        if (a == 192 && b == 168) return Channel.LAN
        if (a == 172 && b in 16..31) return Channel.LAN
        if (a == 169 && b == 254) return Channel.LAN
    }
    return Channel.V4
}

/** 一次下载留痕：谁、从哪条通道来、下的是哪个文件、多少字节、是不是分片请求 */
class DlRecord(
    val at: Long,
    val ip: String,
    val channel: Channel,
    val ua: String,
    val name: String,
    val bytes: Long,
    val partial: Boolean,
    /** 文件 / 打包 */
    val kind: String
)

/** 从 User-Agent 里粗暴但够用地猜出「什么设备 + 什么客户端」，两端界面共用这一套文案 */
fun deviceOf(ua: String): String {
    if (ua.isBlank()) return "未知设备"
    val s = ua.lowercase(Locale.US)
    val os = when {
        s.contains("android") -> "Android"
        s.contains("iphone") || s.contains("ipad") || s.contains("ios") -> "iOS"
        s.contains("windows") -> "Windows"
        s.contains("mac os") || s.contains("macintosh") -> "macOS"
        s.contains("linux") -> "Linux"
        else -> ""
    }
    val app = when {
        s.contains("micromessenger") -> "微信"
        s.contains("edg/") -> "Edge"
        s.contains("firefox/") -> "Firefox"
        s.contains("chrome/") || s.contains("crios/") -> "Chrome"
        s.contains("safari/") -> "Safari"
        s.contains("curl/") -> "curl"
        s.contains("wget") -> "wget"
        s.contains("okhttp") -> "OkHttp"
        s.contains("dalvik") -> "App"
        else -> ""
    }
    return listOf(app, os).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "其他客户端" }
}

class LinkShareServer(port: Int) {

    @Volatile
    var port: Int = port

    private val items = CopyOnWriteArrayList<LinkItem>()
    private val sockets = CopyOnWriteArrayList<ServerSocket>()
    private val fails = ConcurrentHashMap<String, Fail>()
    private val rnd = SecureRandom()

    @Volatile
    var running: Boolean = false
        private set

    @Volatile
    var boundV4: Boolean = false
        private set

    @Volatile
    var boundV6: Boolean = false
        private set

    @Volatile
    var lastError: String? = null
        private set

    private class Fail(var count: Int, var since: Long)

    fun list(): List<LinkItem> = items.toList()

    /** 从上次退出时的存档恢复一条任务（令牌、提取码、有效期都照旧） */
    fun restore(item: LinkItem) {
        if (items.none { it.token == item.token }) items.add(item)
    }

    fun aliveCount(): Int = items.count { it.alive }

    fun newCode(): String = (1000 + rnd.nextInt(9000)).toString()

    private fun newToken(): String {
        val alphabet = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val sb = StringBuilder()
        repeat(20) { sb.append(alphabet[rnd.nextInt(alphabet.length)]) }
        return sb.toString()
    }

    /** ttlMs <= 0 表示永久 */
    fun create(target: File, code: String, ttlMs: Long): LinkItem {
        val abs = runCatching { target.canonicalFile }.getOrDefault(target.absoluteFile)
        val item = LinkItem(
            token = newToken(),
            target = abs,
            name = abs.name.ifBlank { abs.path },
            isDir = abs.isDirectory,
            code = code.trim(),
            expireAt = if (ttlMs <= 0L) 0L else System.currentTimeMillis() + ttlMs
        )
        items.add(item)
        return item
    }

    fun remove(item: LinkItem) {
        synchronized(dlLock) { dls.remove(item.token) }
        runCatching { LinkStore.saveDownloads(snapshotDls()) }
        items.remove(item)
    }

    /** 停止监听但保留任务列表（重新 start 后原链接继续可用） */
    // ---------------- 下载记录 ----------------

    private val dlLock = Any()
    private val dls = HashMap<String, MutableList<DlRecord>>()

    /** 每条直链最多留这么多条记录，旧的自动挤掉 */
    private val dlKeep = 60

    private fun snapshotDls(): Map<String, List<DlRecord>> =
        synchronized(dlLock) { dls.mapValues { it.value.toList() } }

    fun loadDls(all: Map<String, List<DlRecord>>) {
        synchronized(dlLock) {
            dls.clear()
            all.forEach { (k, v) -> dls[k] = v.toMutableList() }
        }
    }

    private fun logDl(item: LinkItem, req: Req, name: String, bytes: Long, partial: Boolean, kind: String) {
        val rawIp = req.ip.substringBefore('%')
        val rec = DlRecord(
            at = System.currentTimeMillis(),
            ip = rawIp,
            channel = channelOfIp(req.ip),
            ua = req.header("user-agent"),
            name = name,
            bytes = bytes,
            partial = partial,
            kind = kind
        )
        synchronized(dlLock) {
            val list = dls.getOrPut(item.token) { ArrayList() }
            list.add(rec)
            while (list.size > dlKeep) list.removeAt(0)
        }
        runCatching { LinkStore.saveDownloads(snapshotDls()) }
    }

    /** 某条直链的下载记录，最新在前 */
    fun downloads(item: LinkItem): List<DlRecord> =
        synchronized(dlLock) { (dls[item.token] ?: emptyList()).sortedByDescending { it.at } }

    fun clearDownloads(item: LinkItem) {
        synchronized(dlLock) { dls.remove(item.token) }
        runCatching { LinkStore.saveDownloads(snapshotDls()) }
    }

    fun stop() {
        running = false
        sockets.forEach { runCatching { it.close() } }
        sockets.clear()
        boundV4 = false
        boundV6 = false
    }

    fun start(): Boolean {
        runCatching { loadDls(LinkStore.loadDownloads()) }
        if (running) return true
        lastError = null
        boundV4 = false
        boundV6 = false

        // 先绑 IPv6 通配：JDK 默认双栈，一个 socket 就能同时收 v4 和 v6。
        // 反过来先绑 0.0.0.0 会把端口占掉，IPv6 就再也绑不上了（实测就是这样失败的）。
        val wild = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName("::"), port), 128)
            }
        }
        if (wild.isSuccess) {
            sockets.add(wild.getOrThrow())
            boundV6 = true
            val v4 = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port), 128)
                }
            }
            if (v4.isSuccess) {
                sockets.add(v4.getOrThrow())
            }
            // v4 绑失败说明上面那个 v6 socket 是双栈的，IPv4 流量也走它
            boundV4 = true
        } else {
            lastError = wild.exceptionOrNull()?.message
            val v4 = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port), 128)
                }
            }
            if (v4.isSuccess) {
                sockets.add(v4.getOrThrow())
                boundV4 = true
                // 系统没给通配 v6（常见于关掉 IPv6 的机器），再退到逐个本机全局地址
                PublicNet.globalIpv6().forEach { v6 ->
                    val one = runCatching {
                        ServerSocket().apply {
                            reuseAddress = true
                            bind(InetSocketAddress(InetAddress.getByName(v6.address), port), 128)
                        }
                    }
                    if (one.isSuccess) {
                        sockets.add(one.getOrThrow())
                        boundV6 = true
                    }
                }
            }
        }

        if (sockets.isEmpty()) return false
        running = true
        sockets.forEach { ss ->
            Thread({
                while (running) {
                    val s = try {
                        ss.accept()
                    } catch (e: Exception) {
                        break
                    }
                    Thread { handle(s) }.apply { isDaemon = true }.start()
                }
            }, "link-accept").apply { isDaemon = true }.start()
        }
        return true
    }

    /** 某条任务在各端对应的下载地址（带通道标记），界面据此逐条开关 */
    fun linksOf(item: LinkItem, includeLocals: Boolean = false): List<LinkUrl> {
        val out = ArrayList<LinkUrl>()
        if (includeLocals) {
            val lan = PublicNet.localIpv4()
            out.add(LinkUrl("局域网 IPv4", "http://$lan:$port/s/${item.token}", Channel.LAN))
        }
        // 同一台机器常有多个全局 IPv6，但运营商只放行出口那一条（其余在外面连不上），
        // 所以这里只保留出口地址；查不到出口地址时退回第一个稳定地址。
        val v6s = PublicNet.globalIpv6()
        val pub6 = PublicNet.publicIpv6()
        val picked = if (pub6 != null) v6s.filter { it.address.equals(pub6, true) }.ifEmpty { v6s.take(1) }
        else v6s.take(1)
        picked.forEach { v6 ->
            out.add(LinkUrl("公网 IPv6", "http://[${v6.address}]:$port/s/${item.token}", Channel.V6))
        }
        val pip = PublicNet.publicIpv4()
        if (pip != null) out.add(LinkUrl("公网 IPv4", "http://$pip:$port/s/${item.token}", Channel.V4))
        return out
    }

    /**
     * 本机所有能对外发的地址，界面逐条探测可达性（绿=可达 / 红=不可达）：
     * 公网 IPv6 全部候选（出口那条排最前、后面带「·出口」）→ 公网 IPv4 → 局域网 IPv4。
     */
    fun allUrls(item: LinkItem): List<LinkUrl> {
        val out = ArrayList<LinkUrl>()
        val pub6 = PublicNet.publicIpv6()
        PublicNet.globalIpv6()
            .sortedBy { !(pub6 != null && it.address.equals(pub6, true)) }
            .forEach { v6 ->
                val egress = pub6 != null && v6.address.equals(pub6, true)
                out.add(
                    LinkUrl(
                        if (egress) "公网 IPv6·出口" else "公网 IPv6",
                        "http://[${v6.address}]:$port/s/${item.token}",
                        Channel.V6
                    )
                )
            }
        PublicNet.publicIpv4()?.let { pip ->
            out.add(LinkUrl("公网 IPv4", "http://$pip:$port/s/${item.token}", Channel.V4))
        }
        val lan = PublicNet.localIpv4()
        out.add(LinkUrl("局域网 IPv4", "http://$lan:$port/s/${item.token}", Channel.LAN))
        return out
    }

    // ---------------- HTTP ----------------

    private inner class Req(
        val method: String,
        val path: String,
        val rawQuery: String,
        val headers: Map<String, String>,
        val input: InputStream,
        val out: OutputStream,
        val ip: String
    ) {
        val query: Map<String, String> = parseQuery(rawQuery)

        fun q(k: String): String = query[k] ?: ""

        fun header(k: String): String = headers[k.lowercase(Locale.US)] ?: ""

        fun form(key: String): String {
            val ct = header("content-type").lowercase(Locale.US)
            if (!ct.contains("application/x-www-form-urlencoded")) return ""
            val len = header("content-length").toIntOrNull() ?: return ""
            if (len <= 0 || len > 65536) return ""
            val bytes = ByteArray(len)
            var off = 0
            while (off < len) {
                val n = input.read(bytes, off, len - off)
                if (n <= 0) break
                off += n
            }
            return parseQuery(String(bytes, 0, off, Charsets.UTF_8))[key] ?: ""
        }

        fun head(code: Int, type: String, length: Long, extra: Map<String, String> = emptyMap()) {
            val sb = StringBuilder()
            sb.append("HTTP/1.1 $code ${reason(code)}\r\n")
            sb.append("Content-Type: $type\r\n")
            sb.append("Content-Length: $length\r\n")
            sb.append("Cache-Control: no-store\r\n")
            sb.append("Referrer-Policy: no-referrer\r\n")
            sb.append("Connection: close\r\n")
            extra.forEach { (k, v) -> sb.append("$k: $v\r\n") }
            sb.append("\r\n")
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
            out.flush()
        }

        fun send(code: Int, type: String, body: ByteArray, extra: Map<String, String> = emptyMap()) {
            head(code, type, body.size.toLong(), extra)
            if (method != "HEAD" && body.isNotEmpty()) out.write(body)
            out.flush()
        }

        fun html(code: Int, text: String, extra: Map<String, String> = emptyMap()) =
            send(code, "text/html; charset=utf-8", text.toByteArray(Charsets.UTF_8), extra)
    }

    private fun reason(code: Int): String = when (code) {
        200 -> "OK"
        206 -> "Partial Content"
        303 -> "See Other"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        410 -> "Gone"
        416 -> "Range Not Satisfiable"
        429 -> "Too Many Requests"
        503 -> "Service Unavailable"
        else -> "OK"
    }

    private fun handle(socket: Socket) {
        val ip = runCatching { socket.inetAddress?.hostAddress }.getOrNull() ?: "?"
        try {
            socket.soTimeout = 30_000
            val input = BufferedInputStream(socket.getInputStream(), 32 * 1024)
            val out = BufferedOutputStream(socket.getOutputStream(), 64 * 1024)

            val requestLine = readLine(input) ?: return
            val parts = requestLine.split(' ')
            if (parts.size < 2) return
            val method = parts[0].uppercase(Locale.US)
            val target = parts[1]
            val headers = LinkedHashMap<String, String>()
            while (true) {
                val line = readLine(input) ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) headers[line.substring(0, idx).trim().lowercase(Locale.US)] =
                    line.substring(idx + 1).trim()
            }

            val path = target.substringBefore('?')
            val query = target.substringAfter('?', "")
            val req = Req(method, path, query, headers, input, out, ip)

            if (path == "/ping") {
                req.send(200, "application/json; charset=utf-8", "{\"ok\":true,\"app\":\"LanBox-Link\"}".toByteArray())
                return
            }
            if (!path.startsWith("/s/")) {
                req.html(404, page("链接不完整", "<p class=\"mut\">请使用完整的分享链接，或用二维码扫码打开。</p>"))
                return
            }

            val rest = path.removePrefix("/s/")
            val token = rest.substringBefore('/')
            val verb = rest.substringAfter('/', "")
            val item = items.firstOrNull { it.token == token }
            if (item == null) {
                req.html(404, page("链接无效", "<p class=\"mut\">这条直链不存在，可能已被删除。</p>"))
                return
            }
            // 逐路开关：这条链接只在被放行的那条通道上响应
            val channel = channelOfIp(ip)
            if (!item.open(channel)) {
                val why = if (!item.enabled) "分享者关闭了这条直链。"
                else "分享者关掉了「${channel.tag}」这一路，换成别的地址再试。"
                req.html(403, page(if (item.enabled) "这个地址已关闭" else "链接已被关闭", "<p class=\"mut\">$why</p>"))
                return
            }
            when {
                !item.enabled -> {
                    req.html(403, page("链接已被关闭", "<p class=\"mut\">分享者关闭了这条直链。</p>"))
                    return
                }

                item.expired -> {
                    req.html(410, page("链接已过期", "<p class=\"mut\">有效期到了，请联系分享者重新生成。</p>"))
                    return
                }
            }

            // 提取码：GET 显示输入页，POST 校验后种 cookie
            if (item.code.isNotEmpty() && !cookieOk(req, item)) {
                if (method == "POST") {
                    val fail = fails[ip]
                    val now = System.currentTimeMillis()
                    if (fail != null && now - fail.since < 10 * 60_000L && fail.count >= 8) {
                        req.html(429, page("尝试太频繁", "<p class=\"mut\">10 分钟后再试，或联系分享者。</p>"))
                        return
                    }
                    if (req.form("code").trim() == item.code) {
                        fails.remove(ip)
                        req.html(
                            303, "", mapOf(
                                "Location" to "/s/${item.token}",
                                "Set-Cookie" to "${cookieName(item)}=${sig(item)}; Path=/s/${item.token}; HttpOnly; SameSite=Lax; Max-Age=86400"
                            )
                        )
                    } else {
                        val f = fails.getOrPut(ip) { Fail(0, now) }
                        if (now - f.since > 10 * 60_000L) {
                            f.count = 0
                            f.since = now
                        }
                        f.count++
                        req.html(
                            403,
                            page(
                                "提取码不对",
                                "<p class=\"mut\">再试一次，错误次数过多会临时锁定。</p>" + codeForm(item)
                            )
                        )
                    }
                    return
                }
                req.html(200, page("需要提取码", "<p class=\"mut\">「${esc(item.name)}」需要提取码才能下载。</p>" + codeForm(item)))
                return
            }

            when (verb) {
                "" -> entry(req, item)
                "dl" -> if (item.isDir) req.html(404, page("不是文件", "")) else sendFile(req, item, item.target, item.name)
                "f" -> {
                    val f = resolveChild(item, req.q("p"))
                    if (f == null || !f.isFile || !inside(item.target, f)) {
                        req.html(404, page("文件不存在", "<p class=\"mut\">它可能被移走或删除了。</p>"))
                    } else {
                        sendFile(req, item, f, f.name)
                    }
                }

                "z" -> {
                    if (!item.isDir) req.html(404, page("不是文件夹", ""))
                    else {
                        val base = if (req.q("p").isBlank()) item.target else resolveChild(item, req.q("p"))
                        if (base == null || !base.isDirectory || !inside(item.target, base)) {
                            req.html(404, page("目录不存在", ""))
                        } else {
                            sendZip(req, base, item)
                        }
                    }
                }

                else -> req.html(404, page("找不到页面", "<p class=\"mut\">链接不正确。</p>"))
            }
        } catch (e: Exception) {
            runCatching {
                socket.getOutputStream().write("HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\n\r\n".toByteArray())
            }
        } finally {
            runCatching { socket.close() }
        }
    }

    // ---------------- 各页面 ----------------

    private fun entry(req: Req, item: LinkItem) {
        if (!item.target.exists()) {
            req.html(404, page("文件不见了", "<p class=\"mut\">分享的内容已被移动或删除。</p>"))
            return
        }
        if (!item.isDir) {
            sendFile(req, item, item.target, item.name)
            return
        }
        val rel = req.q("p").trim('/')
        val dir = if (rel.isEmpty()) item.target else resolveChild(item, rel)
        if (dir == null || !dir.isDirectory || !inside(item.target, dir)) {
            req.html(404, page("目录不存在", ""))
            return
        }
        req.html(200, folderPage(item, dir, rel))
    }

    private fun folderPage(item: LinkItem, dir: File, rel: String): String {
        val files = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.US) }))
            ?: emptyList()
        val sb = StringBuilder()
        sb.append("<div class=\"hd\"><div class=\"ttl\">").append(esc(item.name)).append("</div>")
        sb.append("<div class=\"mut\">").append(if (rel.isEmpty()) "共享文件夹" else "/" + esc(rel))
            .append(" · ").append(files.size).append(" 项</div></div>")
        sb.append("<div class=\"bar\">")
        sb.append("<a class=\"btn primary\" href=\"/s/").append(item.token)
            .append("/z?p=").append(enc(rel)).append("\">打包下载 zip</a>")
        if (rel.isNotEmpty()) {
            val up = rel.substringBeforeLast('/', "")
            sb.append("<a class=\"btn\" href=\"/s/").append(item.token).append("?p=").append(enc(up)).append("\">返回上一级</a>")
        }
        sb.append("</div><ul class=\"list\">")
        files.forEach { f ->
            val childRel = if (rel.isEmpty()) f.name else "$rel/${f.name}"
            if (f.isDirectory) {
                sb.append("<li><a href=\"/s/").append(item.token).append("?p=").append(enc(childRel)).append("\">")
                    .append("<span class=\"ic\">📁</span><span class=\"nm\">").append(esc(f.name)).append("</span></a>")
                    .append("<a class=\"btn sm\" href=\"/s/").append(item.token).append("/z?p=").append(enc(childRel))
                    .append("\">zip</a></li>")
            } else {
                sb.append("<li><a href=\"/s/").append(item.token).append("/f?p=").append(enc(childRel)).append("\">")
                    .append("<span class=\"ic\">").append(iconOf(f.name)).append("</span>")
                    .append("<span class=\"nm\">").append(esc(f.name)).append("</span></a>")
                    .append("<span class=\"sz\">").append(sizeText(f.length())).append("</span></li>")
            }
        }
        if (files.isEmpty()) sb.append("<li class=\"mut\">这里是空的</li>")
        sb.append("</ul>")
        return page(item.name, sb.toString(), item)
    }

    private fun codeForm(item: LinkItem): String = """
<form class="cf" method="post" action="/s/${item.token}">
<input class="code" name="code" inputmode="numeric" maxlength="8" placeholder="4 位提取码" autofocus>
<button class="btn primary" type="submit">打开</button>
</form>""".trimIndent()

    // ---------------- 文件 / 打包 ----------------

    private fun sendFile(req: Req, item: LinkItem?, file: File, name: String) {
        val total = file.length()
        var start = 0L
        var end = total - 1
        var partial = false
        val range = req.header("range")
        if (range.startsWith("bytes=")) {
            val spec = range.substring(6).substringBefore(',')
            val a = spec.substringBefore('-').trim()
            val b = spec.substringAfter('-', "").trim()
            if (a.isNotEmpty()) start = a.toLongOrNull() ?: 0L
            if (b.isNotEmpty()) end = b.toLongOrNull() ?: (total - 1)
            if (a.isEmpty() && b.isNotEmpty()) {
                start = (total - (b.toLongOrNull() ?: 0L)).coerceAtLeast(0)
                end = total - 1
            }
            if (start > end || start >= total) {
                req.send(416, "text/plain", ByteArray(0), mapOf("Content-Range" to "bytes */$total"))
                return
            }
            partial = true
        }
        val length = if (total == 0L) 0L else end - start + 1
        val extra = mutableMapOf(
            "Content-Disposition" to "attachment; filename=\"${asciiName(name)}\"; filename*=UTF-8''${enc(name)}",
            "Accept-Ranges" to "bytes"
        )
        if (partial) extra["Content-Range"] = "bytes $start-$end/$total"
        req.head(if (partial) 206 else 200, "application/octet-stream", length, extra)
        if (req.method == "HEAD") return
        FileInputStream(file).use { fin ->
            fin.channel.position(start)
            val buf = ByteArray(64 * 1024)
            var sent = 0L
            while (sent < length) {
                val want = minOf(buf.size.toLong(), length - sent).toInt()
                val n = fin.read(buf, 0, want)
                if (n <= 0) break
                req.out.write(buf, 0, n)
                sent += n
            }
            req.out.flush()
        }
        if (item != null) logDl(item, req, name, if (total == 0L) 0L else end - start + 1, partial, "文件")
    }

    private fun sendZip(req: Req, dir: File, item: LinkItem) {
        val zipName = (if (dir == item.target) item.name else dir.name) + ".zip"
        val sb = StringBuilder()
        sb.append("HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: application/zip\r\n")
        sb.append("Content-Disposition: attachment; filename=\"${asciiName(zipName)}\"; filename*=UTF-8''${enc(zipName)}\r\n")
        sb.append("Cache-Control: no-store\r\nConnection: close\r\nTransfer-Encoding: chunked\r\n\r\n")
        req.out.write(sb.toString().toByteArray(Charsets.UTF_8))
        if (req.method == "HEAD") {
            req.out.write("0\r\n\r\n".toByteArray(Charsets.US_ASCII))
            req.out.flush()
            return
        }
        val chunked = ChunkedOutput(req.out)
        val buffered = BufferedOutputStream(chunked, 128 * 1024)
        val zos = ZipOutputStream(buffered, Charsets.UTF_8)
        var zipped = 0L
        val base = dir
        val prefix = if (dir == item.target) item.name else dir.name
        try {
            base.walkTopDown().forEach { f ->
                if (!f.isFile) return@forEach
                val rel = f.relativeTo(base).path.replace(File.separatorChar, '/')
                zos.putNextEntry(ZipEntry("$prefix/$rel"))
                FileInputStream(f).use { it.copyTo(zos, 64 * 1024) }
                zipped += f.length()
                zos.closeEntry()
            }
        } catch (e: Exception) {
            // 打包中途出错（文件被占用/删除）：到此为止，浏览器那头会得到一个不完整的 zip
        } finally {
            runCatching { zos.finish(); zos.flush() }
            runCatching { buffered.flush() }
            runCatching { chunked.finish() }
        }
        logDl(item, req, zipName, zipped, false, "打包")
    }

    // ---------------- 工具 ----------------

    private fun cookieName(item: LinkItem) = "lbx_${item.token}"

    private fun sig(item: LinkItem): String {
        val md = MessageDigest.getInstance("SHA-256")
        val raw = md.digest("lanbox|${item.token}|${item.code}".toByteArray(Charsets.UTF_8))
        return raw.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun cookieOk(req: Req, item: LinkItem): Boolean {
        val raw = req.header("cookie")
        if (raw.isEmpty()) return false
        val want = "${cookieName(item)}=${sig(item)}"
        return raw.split(';').map { it.trim() }.any { it == want }
    }

    private fun resolveChild(item: LinkItem, rel: String): File? {
        val clean = rel.trim().trim('/')
        if (clean.split('/').any { it == ".." }) return null
        return if (clean.isEmpty()) item.target else runCatching { File(item.target, clean).canonicalFile }.getOrNull()
    }

    private fun inside(root: File, f: File): Boolean {
        val r = runCatching { root.canonicalFile }.getOrDefault(root)
        val c = runCatching { f.canonicalFile }.getOrDefault(f)
        return c == r || c.path.startsWith(r.path + File.separator)
    }

    private fun parseQuery(raw: String): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        raw.split('&').forEach { pair ->
            if (pair.isEmpty()) return@forEach
            val k = pair.substringBefore('=')
            val v = pair.substringAfter('=', "")
            map[runCatching { URLDecoder.decode(k, "UTF-8") }.getOrDefault(k)] =
                runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
        }
        return map
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val c = input.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
            if (sb.length > 8192) return sb.toString()
        }
    }

    private fun asciiName(name: String): String =
        name.map { if (it.code in 32..126 && it != '"') it else '_' }.joinToString("")

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun esc(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun iconOf(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic" -> "🖼"
        "mp4", "mkv", "mov", "avi", "webm" -> "🎬"
        "mp3", "flac", "wav", "m4a", "aac" -> "🎵"
        "pdf" -> "📕"
        "zip", "rar", "7z", "tar", "gz" -> "🗜"
        "apk" -> "📦"
        "txt", "md", "log" -> "📝"
        "doc", "docx", "xls", "xlsx", "ppt", "pptx" -> "📄"
        else -> "📄"
    }

    private fun page(title: String, body: String, item: LinkItem? = null): String {
        val meta = if (item == null) "" else
            "<div class=\"meta\">${if (item.isDir) "文件夹" else "文件"} · ${esc(item.name)} · ${item.stateText}</div>"
        return """
<!doctype html>
<html lang="zh-CN"><head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="robots" content="noindex,nofollow">
<title>${esc(title)} · 文件盒子直链</title>
<style>
:root{--bg:#0b1020;--card:rgba(255,255,255,.06);--line:rgba(255,255,255,.13);--txt:#eaf2ff;--mut:#9fb0cc;--cy:#6fe3ff;--pu:#a48bff}
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
body{margin:0;padding:20px 16px 48px;background:radial-gradient(120% 80% at 0% 0%,#1a2540 0%,#0d1220 55%,#0a0e18 100%);color:var(--txt);font:15px/1.6 -apple-system,BlinkMacSystemFont,"PingFang SC","Microsoft YaHei",sans-serif;min-height:100vh}
.wrap{max-width:720px;margin:0 auto}
.hd{margin-bottom:16px}
.ttl{font-size:20px;font-weight:700;word-break:break-all}
.mut{color:var(--mut);font-size:13px}
.meta{color:var(--mut);font-size:12px;margin-top:6px}
.bar{display:flex;gap:8px;flex-wrap:wrap;margin:12px 0 14px}
.btn{display:inline-flex;align-items:center;justify-content:center;gap:6px;padding:10px 16px;border-radius:12px;border:1px solid var(--line);background:var(--card);color:var(--txt);font-size:14px;text-decoration:none;transition:transform .12s ease,background .15s ease}
.btn:active{transform:scale(.97)}
.btn.primary{background:linear-gradient(120deg,var(--cy),var(--pu));color:#0b1020;border:none;font-weight:700}
.btn.sm{padding:6px 10px;font-size:12.5px;border-radius:10px}
.list{list-style:none;margin:0;padding:0;border:1px solid var(--line);border-radius:16px;overflow:hidden;background:var(--card)}
.list li{display:flex;align-items:center;gap:10px;padding:12px 14px;border-bottom:1px solid rgba(255,255,255,.07)}
.list li:last-child{border-bottom:none}
.list a{display:flex;align-items:center;gap:10px;flex:1;min-width:0;color:var(--txt);text-decoration:none}
.ic{font-size:18px}
.nm{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.sz{font-size:12px;color:var(--mut);flex:none}
.cf{display:flex;gap:8px;margin-top:14px;max-width:320px}
.cf .code{flex:1;padding:11px 14px;border-radius:12px;border:1px solid var(--line);background:var(--card);color:var(--txt);font-size:16px;letter-spacing:4px;text-align:center;outline:none}
.foot{margin-top:26px;font-size:12px;color:var(--mut);text-align:center}
</style></head>
<body><div class="wrap">
<div class="hd"><div class="ttl">${esc(title)}</div>$meta</div>
$body
<div class="foot">文件盒子 · 公网直链 · 点对点传输，不经过任何第三方服务器</div>
</div></body></html>
""".trimIndent()
    }

    /** 分块传输：zip 边压边发，不落临时文件 */
    private class ChunkedOutput(private val raw: OutputStream) : OutputStream() {
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (closed || len <= 0) return
            raw.write(Integer.toHexString(len).toByteArray(Charsets.US_ASCII))
            raw.write(CRLF)
            raw.write(b, off, len)
            raw.write(CRLF)
        }

        override fun flush() {
            raw.flush()
        }

        override fun close() {
            closed = true
        }

        fun finish() {
            if (closed) return
            closed = true
            raw.write("0\r\n\r\n".toByteArray(Charsets.US_ASCII))
            raw.flush()
        }

        companion object {
            private val CRLF = "\r\n".toByteArray(Charsets.US_ASCII)
        }
    }
}

// ---------------- 任务存档 ----------------

/**
 * 直链任务存档：%APPDATA%\LanBox\links.dat，一行一条。
 * 字段用 URL-Base64 包一层，路径里的竖线/中文都不会把格式搅坏。
 * 重启程序后按原令牌恢复，别人手里的链接不会因为关一次软件就失效。
 */
object LinkStore {

    /** 安卓端由 App 启动时指到 filesDir；桌面端缺省仍用 %APPDATA%\LanBox */
    @Volatile
    var rootOverride: File? = null
        set(v) {
            field = v
            if (v != null) runCatching { v.mkdirs() }
        }

    private val file: java.nio.file.Path
        get() {
            val dir = rootOverride ?: run {
                val appData = System.getenv("APPDATA")
                if (appData != null) File(appData, "LanBox")
                else File(System.getProperty("user.home"), ".lanbox")
            }
            runCatching { dir.mkdirs() }
            return File(dir, "links.dat").toPath()
        }

    fun load(): List<LinkItem> {
        if (!java.nio.file.Files.exists(file)) return emptyList()
        return runCatching {
            java.nio.file.Files.readAllLines(file, Charsets.UTF_8).mapNotNull { line ->
                val p = line.split("|")
                if (p.size < 8 || p[0].isBlank()) return@mapNotNull null
                LinkItem(
                    token = p[0],
                    target = File(decode(p[1])),
                    name = decode(p[2]),
                    isDir = p[3] == "1",
                    code = p[4],
                    expireAt = p[5].toLongOrNull() ?: 0L,
                    enabled = p[6] == "1",
                    createdAt = p[7].toLongOrNull() ?: System.currentTimeMillis(),
                    // 旧存档没有这三段，缺省全开
                    openV4 = p.getOrNull(8)?.let { it != "0" } ?: true,
                    openV6 = p.getOrNull(9)?.let { it != "0" } ?: true,
                    openLan = p.getOrNull(10)?.let { it != "0" } ?: true
                )
            }
        }.getOrDefault(emptyList())
    }

    fun save(items: List<LinkItem>) {
        runCatching {
            val text = items.joinToString("\n") { item ->
                listOf(
                    item.token, encode(item.target.absolutePath), encode(item.name),
                    if (item.isDir) "1" else "0", item.code, item.expireAt.toString(),
                    if (item.enabled) "1" else "0", item.createdAt.toString(),
                    if (item.openV4) "1" else "0",
                    if (item.openV6) "1" else "0",
                    if (item.openLan) "1" else "0"
                ).joinToString("|")
            }
            java.nio.file.Files.write(file, text.toByteArray(Charsets.UTF_8))
        }
    }

    private val dlFile: java.nio.file.Path
        get() = file.resolveSibling("downloads.dat")

    fun saveDownloads(all: Map<String, List<DlRecord>>) {
        runCatching {
            val sb = StringBuilder()
            all.forEach { (token, list) ->
                list.forEach { r ->
                    sb.append(
                        listOf(
                            token, r.at.toString(), r.ip, r.channel.name,
                            encode(r.ua), encode(r.name), r.bytes.toString(),
                            if (r.partial) "1" else "0", encode(r.kind)
                        ).joinToString("|")
                    ).append('\n')
                }
            }
            java.nio.file.Files.write(dlFile, sb.toString().toByteArray(Charsets.UTF_8))
        }
    }

    fun loadDownloads(): Map<String, List<DlRecord>> {
        if (!java.nio.file.Files.exists(dlFile)) return emptyMap()
        return runCatching {
            val out = LinkedHashMap<String, MutableList<DlRecord>>()
            java.nio.file.Files.readAllLines(dlFile, Charsets.UTF_8).forEach { line ->
                val p = line.split("|")
                if (p.size < 9) return@forEach
                val ch = runCatching { Channel.valueOf(p[3]) }.getOrDefault(Channel.LAN)
                out.getOrPut(p[0]) { ArrayList() }.add(
                    DlRecord(
                        at = p[1].toLongOrNull() ?: 0L,
                        ip = p[2],
                        channel = ch,
                        ua = decode(p[4]),
                        name = decode(p[5]),
                        bytes = p[6].toLongOrNull() ?: 0L,
                        partial = p[7] == "1",
                        kind = decode(p[8])
                    )
                )
            }
            out
        }.getOrDefault(emptyMap())
    }

    private fun encode(s: String): String =
        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray(Charsets.UTF_8))

    private fun decode(s: String): String =
        runCatching { String(java.util.Base64.getUrlDecoder().decode(s), Charsets.UTF_8) }.getOrDefault(s)
}

// ---------------- 地址探测 ----------------

object PublicNet {

    class V6(val address: String, val ifName: String, val temporary: Boolean)

    private fun isUla(addr: InetAddress): Boolean {
        val b = addr.address
        return b.size == 16 && (b[0].toInt() and 0xfe) == 0xfc
    }

    private fun virtualNic(name: String): Boolean {
        val n = name.lowercase(Locale.US)
        return listOf("vmware", "virtualbox", "vethernet", "hyper-v", "wsl", "docker", "loopback", "bluetooth")
            .any { n.contains(it) }
    }

    /** 本机可用的全局 IPv6：排除回环、链路本地、ULA、虚拟网卡；稳定地址排前面 */
    fun globalIpv6(): List<V6> {
        val out = ArrayList<V6>()
        runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence()
                .filter { runCatching { it.isUp && !it.isLoopback && !it.isVirtual }.getOrDefault(false) }
                .forEach { nic ->
                    if (virtualNic(nic.name)) return@forEach
                    nic.inetAddresses.asSequence()
                        .filterIsInstance<java.net.Inet6Address>()
                        .filter { a ->
                            !a.isLoopbackAddress && !a.isLinkLocalAddress && !a.isSiteLocalAddress &&
                                !a.isMulticastAddress && !a.isAnyLocalAddress && !isUla(a)
                        }
                        .forEach { a ->
                            val host = a.hostAddress.substringBefore('%')
                            if (out.none { it.address == host }) {
                                out.add(V6(host, nic.name, isTemporary(a)))
                            }
                        }
                }
        }
        return out.sortedBy { it.temporary }
    }

    /** Windows 隐私扩展的临时地址：接口标识里带随机位，重启/续租会变，做直链不如稳定地址好 */
    private fun isTemporary(a: java.net.Inet6Address): Boolean = runCatching {
        val b = a.address
        // 全局地址最后 64 位若明显是随机的（RFC 4941），这里只做温和判断：低 64 位里第 1 字节的 u/l 位
        (b[8].toInt() and 0x02) != 0
    }.getOrDefault(false)

    /** 出口 IPv6：依次问几家回显服务，拿到运营商真正路由出去的那一条；全不通返回 null（60 秒内不重复试） */
    fun publicIpv6(force: Boolean = false): String? {
        val now = System.currentTimeMillis()
        if (!force) {
            cachedPublic6?.let { if (now - cachedAt6 < 10 * 60_000L) return it }
            if (now - lastFail6 < 60_000L) return null
        }
        for (u in ECHO6) {
            val ip = echo(u, true)
            if (ip != null) {
                cachedPublic6 = ip
                cachedAt6 = now
                return ip
            }
        }
        lastFail6 = now
        if (force) cachedPublic6 = null
        return null
    }

    fun localIpv4(): String = runCatching {
        var fallback = "127.0.0.1"
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .forEach { nic ->
                nic.inetAddresses.asSequence()
                    .filterIsInstance<java.net.Inet4Address>()
                    .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    .forEach { a ->
                        val h = a.hostAddress ?: return@forEach
                        if (h.startsWith("10.") || h.startsWith("192.168.") || h.matches(Regex("^172\\.(1[6-9]|2[0-9]|3[01])\\..*"))) {
                            fallback = if (fallback == "127.0.0.1") h else fallback
                        }
                    }
            }
        fallback
    }.getOrDefault("127.0.0.1")

    @Volatile private var cachedPublic4: String? = null
    @Volatile private var cachedAt = 0L
    @Volatile private var lastFail4 = 0L
    @Volatile private var cachedPublic6: String? = null
    @Volatile private var cachedAt6 = 0L
    @Volatile private var lastFail6 = 0L

    // 出口回显服务：一家不通换下一家（只走对应地址族的域名）
    private val ECHO6 = listOf(
        "https://ipv6.icanhazip.com/",
        "https://api6.ipify.org/",
        "https://v6.ident.me/",
        "https://ipv6.ip.sb/ip"
    )
    private val ECHO4 = listOf(
        "https://ipv4.icanhazip.com/",
        "https://api.ipify.org/",
        "https://ipv4.ident.me/",
        "https://ipv4.ip.sb/ip"
    )

    private fun echo(url: String, v6: Boolean): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3500
            readTimeout = 3500
            requestMethod = "GET"
            setRequestProperty("User-Agent", "LanBoxLink/1.5")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            val t = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
            if (v6) t.takeIf { it.contains(':') && it.length <= 45 && it.none { c -> c == ' ' || c == '<' || c == '\n' } }
            else t.takeIf { it.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")) }
        } finally {
            runCatching { conn.disconnect() }
        }
    }.getOrNull()

    /** 出口 IPv4：同上，问几家回显服务；全不通返回 null（界面直说，不猜） */
    fun publicIpv4(force: Boolean = false): String? {
        val now = System.currentTimeMillis()
        if (!force) {
            cachedPublic4?.let { if (now - cachedAt < 10 * 60_000L) return it }
            if (now - lastFail4 < 60_000L) return null
        }
        for (u in ECHO4) {
            val ip = echo(u, false)
            if (ip != null) {
                cachedPublic4 = ip
                cachedAt = now
                return ip
            }
        }
        lastFail4 = now
        if (force) cachedPublic4 = null
        return null
    }
}

// ---------------- 可达性探测 ----------------

/**
 * 从本机经某条链地址请求一次 /ping：真正走一遍 TCP + HTTP（不是 127.0.0.1 回环），
 * 能拿到 200 才算「这条地址上服务在应答」；进程被系统冻结时会超时，据此标红。
 */
object Reach {
    class Result(val ok: Boolean, val ms: Long, val note: String)

    /** http://[240e:..]:9334/s/令牌 → http://[240e:..]:9334/ping */
    fun pingUrl(linkUrl: String): String = linkUrl.substringBefore("/s/").trimEnd('/') + "/ping"

    /** 从链接里取出主机地址（IPv6 去掉方括号，IPv4 去掉端口） */
    fun hostOf(linkUrl: String): String {
        val authority = linkUrl.substringAfter("://").substringBefore("/")
        return if (authority.startsWith("[")) authority.substringAfter("[").substringBefore("]")
        else authority.substringBefore(":")
    }

    fun ping(linkUrl: String, timeoutMs: Int = 2500): Result {
        val t0 = System.nanoTime()
        fun spent() = (System.nanoTime() - t0) / 1_000_000
        return try {
            val c = URL(pingUrl(linkUrl)).openConnection() as HttpURLConnection
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.useCaches = false
            c.setRequestProperty("User-Agent", "LanBoxLink probe")
            try {
                val code = c.responseCode
                val body = if (code == 200) c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() } else ""
                if (code == 200 && body.contains("\"ok\":true")) Result(true, spent(), "")
                else Result(false, spent(), "应答异常 $code")
            } finally {
                runCatching { c.disconnect() }
            }
        } catch (e: java.net.SocketTimeoutException) {
            Result(false, spent(), "超时无应答")
        } catch (e: Exception) {
            Result(false, spent(), "连不上")
        }
    }
}

// ---------------- 小工具 ----------------

internal fun leftText(ms: Long): String {
    if (ms <= 0) return "0 分钟"
    val min = ms / 60_000
    return when {
        min < 60 -> "$min 分钟"
        min < 60 * 24 -> "${min / 60} 小时 ${min % 60} 分"
        else -> "${min / 1440} 天 ${(min % 1440) / 60} 小时"
    }
}

internal fun sizeText(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", n / 1024.0)
    n < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", n / 1024.0 / 1024.0)
    else -> String.format(Locale.US, "%.2f GB", n / 1024.0 / 1024.0 / 1024.0)
}

internal fun timeText(ts: Long): String =
    if (ts <= 0) "永久" else SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(ts))
