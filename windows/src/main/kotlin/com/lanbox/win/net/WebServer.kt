package com.lanbox.win.net

import com.lanbox.win.data.DirPerm
import com.lanbox.win.data.Perms
import com.lanbox.win.data.UserPerm
import com.lanbox.win.data.ShareUser
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 浏览器直连共享：手机连热点后用浏览器打开 http://IP:端口 就能列目录、上传、下载。
 * · 与 FTP 共用同一个共享根目录、同一份账号与目录权限
 * · 账号设了密码就用 HTTP Basic 认证（浏览器原生弹窗），没设密码则直接进入
 * · 下载支持 Range（浏览器可断点、视频可拖动进度）
 * · 限速对下载与上传同时生效
 */
class WebServer(
    root: File,
    private val port: Int,
    accounts: List<ShareUser>,
    perms: List<DirPerm> = emptyList(),
    speedKBps: Int = 0
) {

    @Volatile
    private var rootDir: File = root

    @Volatile
    private var accounts: List<ShareUser> = accounts

    @Volatile
    private var perms: List<DirPerm> = perms

    @Volatile
    private var speedKBps: Int = speedKBps

    @Volatile
    var running: Boolean = false
        private set

    private var serverSocket: ServerSocket? = null

    /** 网页端在线连接，便于在共享页展示 */
    class Online(val ip: String, val agent: String, val since: Long)

    val online = CopyOnWriteArrayList<Online>()

    fun update(cfg: List<ShareUser>, rules: List<DirPerm>, speed: Int) {
        accounts = cfg
        perms = rules
        speedKBps = speed
    }

    fun changeRoot(dir: File) {
        dir.mkdirs()
        rootDir = dir
    }

    fun start() {
        rootDir.mkdirs()
        val ss = ServerSocket(port)
        serverSocket = ss
        running = true
        Thread({
            while (running) {
                val socket = try {
                    ss.accept()
                } catch (e: Exception) {
                    break
                }
                Thread { handle(socket) }.apply { isDaemon = true }.start()
            }
        }, "web-accept").apply { isDaemon = true }.start()
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        online.clear()
    }

    // ---------------- 单个请求 ----------------

    private inner class Req(
        val method: String,
        val rawQuery: String,
        val headers: Map<String, String>,
        val input: InputStream,
        val out: OutputStream,
        val ip: String
    ) {
        val query: Map<String, String> = parseQuery(rawQuery)

        fun q(k: String): String = query[k] ?: ""

        fun header(k: String): String = headers[k.lowercase(Locale.US)] ?: ""

        /** 表单字段：浏览器新建目录时 name 在请求体里，不能只看 query */
        fun form(key: String): String {
            val ct = header("content-type").lowercase(Locale.US)
            if (!ct.contains("application/x-www-form-urlencoded")) return ""
            val len = header("content-length").toIntOrNull() ?: return ""
            if (len <= 0 || len > 1_000_000) return ""
            val bytes = ByteArray(len)
            var off = 0
            while (off < len) {
                val n = input.read(bytes, off, len - off)
                if (n <= 0) break
                off += n
            }
            val text = String(bytes, 0, off, Charsets.UTF_8)
            text.split('&').forEach { pair ->
                val kv = pair.split('=', limit = 2)
                if (kv.size == 2) {
                    val k = runCatching { URLDecoder.decode(kv[0], "UTF-8") }.getOrDefault(kv[0])
                    if (k == key) return runCatching { URLDecoder.decode(kv[1], "UTF-8") }.getOrDefault(kv[1])
                }
            }
            return ""
        }

        /** 同名表单字段可能多个（批量删除勾了多个文件） */
        fun formAll(key: String): List<String> {
            val ct = header("content-type").lowercase(Locale.US)
            if (!ct.contains("application/x-www-form-urlencoded")) return emptyList()
            val len = header("content-length").toIntOrNull() ?: return emptyList()
            if (len <= 0 || len > 2_000_000) return emptyList()
            val bytes = ByteArray(len)
            var off = 0
            while (off < len) {
                val n = input.read(bytes, off, len - off)
                if (n <= 0) break
                off += n
            }
            val out = ArrayList<String>()
            String(bytes, 0, off, Charsets.UTF_8).split('&').forEach { pair ->
                val kv = pair.split('=', limit = 2)
                if (kv.size == 2) {
                    val k = runCatching { URLDecoder.decode(kv[0], "UTF-8") }.getOrDefault(kv[0])
                    if (k == key) out.add(runCatching { URLDecoder.decode(kv[1], "UTF-8") }.getOrDefault(kv[1]))
                }
            }
            return out
        }

        fun send(code: Int, type: String, body: ByteArray, extra: Map<String, String> = emptyMap()) {
            val sb = StringBuilder()
            sb.append("HTTP/1.1 $code ${reason(code)}\r\n")
            sb.append("Content-Type: $type\r\n")
            sb.append("Content-Length: ${body.size}\r\n")
            sb.append("Cache-Control: no-store\r\n")
            sb.append("Connection: close\r\n")
            extra.forEach { (k, v) -> sb.append("$k: $v\r\n") }
            sb.append("\r\n")
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
            out.write(body)
            out.flush()
        }

        fun sendText(code: Int, text: String, extra: Map<String, String> = emptyMap()) =
            send(code, "text/html; charset=utf-8", text.toByteArray(Charsets.UTF_8), extra)

        fun sendJson(text: String) =
            send(200, "application/json; charset=utf-8", text.toByteArray(Charsets.UTF_8))
    }

    private fun reason(code: Int): String = when (code) {
        200 -> "OK"
        206 -> "Partial Content"
        303 -> "See Other"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        409 -> "Conflict"
        500 -> "Internal Server Error"
        else -> "OK"
    }

    private fun handle(socket: Socket) {
        val ip = runCatching { socket.inetAddress?.hostAddress }.getOrNull() ?: "?"
        try {
            val input = BufferedInputStream(socket.getInputStream(), 64 * 1024)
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
            val req = Req(method, query, headers, input, out, ip)
            val agent = headers["user-agent"] ?: ""
            online.add(Online(ip, shortAgent(agent), System.currentTimeMillis()))

            // 认证
            val authed = auth(req)
            if (authed == null) {
                req.sendText(
                    401, "<h3>需要登录</h3><p>请输入共享账号与密码。</p>",
                    mapOf("WWW-Authenticate" to "Basic realm=\"LanBox\", charset=\"UTF-8\"")
                )
                return
            }
            val perm = authed.effective

            when {
                path == "/" || path == "/index.html" -> browse(req, perm)
                path == "/dl" -> download(req, perm)
                path == "/up" -> upload(req, perm)
                path == "/del" -> remove(req, perm)
                path == "/delbatch" -> removeBatch(req, perm)
                path == "/mkdir" -> mkdir(req, perm)
                path == "/ren" -> rename(req, perm)
                path == "/ping" -> req.sendJson("{\"ok\":true,\"app\":\"LanBox\"}")
                else -> req.sendText(404, page("找不到页面", "<p class=\"muted\">链接不正确。</p>"))
            }
        } catch (e: Exception) {
            runCatching { socket.getOutputStream().write("HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\n\r\n".toByteArray()) }
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun shortAgent(ua: String): String = when {
        ua.contains("Android") -> "Android 浏览器"
        ua.contains("iPhone") || ua.contains("iPad") -> "iOS 浏览器"
        ua.contains("Windows") -> "Windows 浏览器"
        ua.contains("Macintosh") -> "Mac 浏览器"
        else -> "浏览器"
    }

    /** 认证通过返回账号，失败返回 null；没设密码则返回匿名账号 */
    private fun auth(req: Req): ShareUser? {
        val list = accounts
        val needAuth = list.any { it.password.isNotEmpty() }
        if (!needAuth) return ShareUser("访客", "", Perms.ROLE_USER, UserPerm.GUEST)
        val raw = req.header("authorization")
        if (!raw.startsWith("Basic ", ignoreCase = true)) return null
        val decoded = runCatching {
            String(Base64.getDecoder().decode(raw.substring(6).trim()), Charsets.UTF_8)
        }.getOrNull() ?: return null
        val user = decoded.substringBefore(':')
        val pass = decoded.substringAfter(':', "")
        return list.firstOrNull { it.user == user && it.password == pass }
    }

    // ---------------- 页面 ----------------

    private fun safeResolve(rel: String): File? {
        val clean = rel.trim().trim('/')
        if (clean.split('/').any { it == ".." }) return null
        val base = rootDir
        val f = if (clean.isEmpty()) base else File(base, clean)
        val canonical = runCatching { f.canonicalFile }.getOrNull() ?: return null
        val rootCanonical = runCatching { base.canonicalFile }.getOrNull() ?: return null
        if (canonical != rootCanonical && !canonical.path.startsWith(rootCanonical.path + File.separator)) return null
        return canonical
    }

    private fun relOf(f: File): String {
        val rootCanonical = runCatching { rootDir.canonicalFile }.getOrNull() ?: rootDir
        val p = runCatching { f.canonicalFile }.getOrNull() ?: f
        return p.path.removePrefix(rootCanonical.path).trim(File.separatorChar).replace(File.separatorChar, '/')
    }

    private fun browse(req: Req, perm: UserPerm) {
        val readOnly = !perm.upload && !perm.delete && !perm.modify
        val rel = req.q("p")
        val dir = safeResolve(rel)
        if (dir == null || !dir.isDirectory) {
            req.sendText(404, page("目录不存在", "<p class=\"muted\">没有这个目录，或它不在共享范围内。</p>"))
            return
        }
        if (!Perms.allows(perms, rel, "list")) {
            req.sendText(403, page("无权访问", "<p class=\"muted\">这个目录不允许浏览。</p>"))
            return
        }
        val canUpload = Perms.can(perm, perms, rel, "upload")
        val canDelete = Perms.can(perm, perms, rel, "delete")
        val canModify = Perms.can(perm, perms, rel, "modify")
        val canDownload = Perms.can(perm, perms, rel, "download")

        val files = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.US) })) ?: emptyList()
        val sb = StringBuilder()
        val notice = req.q("msg")
        if (notice.isNotEmpty()) sb.append("<div class=\"toast\">").append(esc(notice)).append("</div>")
        sb.append("<div class=\"head\"><div><div class=\"crumb\">")
        sb.append(crumb(rel))
        sb.append("</div><div class=\"sub\">").append(files.size).append(" 项")
        if (readOnly) sb.append(" · 只能看和下载")
        if (!canUpload) sb.append(" · 不可上传")
        if (!canDownload) sb.append(" · 不可下载")
        sb.append("</div></div>")
        if (canUpload) {
            val pickId = "pick-upload"
            sb.append("<form class=\"up\" method=\"post\" enctype=\"multipart/form-data\" action=\"/up?p=")
                .append(enc(rel)).append("\">")
                .append("<input id=\"").append(pickId).append("\" class=\"fileinput\" type=\"file\" name=\"f\" multiple ")
                .append("onchange=\"if(this.files&&this.files.length)this.form.submit()\">")
                .append("<label class=\"btn primary\" for=\"").append(pickId).append("\">选择文件（可多选）</label>")
                .append("</form>")
        }
        sb.append("</div>")

        if (canUpload) {
            sb.append("<form class=\"fold\" method=\"post\" action=\"/mkdir?p=").append(enc(rel))
                .append("\"><input name=\"n\" placeholder=\"新文件夹名\" required><button class=\"btn\" type=\"submit\">新建</button></form>")
        }

        val canPick = canDelete
        if (canPick) {
            sb.append("<div class=\"selbar\"><label class=\"chk all\"><input type=\"checkbox\" id=\"pickall\" onchange=\"pickAll(this)\"><span>全选</span></label>")
                .append("<button class=\"btn sm danger\" onclick=\"delPick()\">删除所选</button>")
                .append("<span class=\"muted small\" id=\"picknum\">未选</span></div>")
        }

        sb.append("<ul class=\"list\">")
        if (rel.isNotEmpty()) {
            val upRel = rel.substringBeforeLast('/', "")
            sb.append("<li class=\"row\"><a class=\"name\" href=\"/?p=").append(enc(upRel))
                .append("\"><span class=\"ico\">↩</span> 返回上一级</a></li>")
        }
        files.forEach { f ->
            val childRel = if (rel.isEmpty()) f.name else "$rel/${f.name}"
            val isDir = f.isDirectory
            val ico = if (isDir) "📁" else fileIcon(f.name)
            sb.append("<li class=\"row\">")
            if (canPick) {
                sb.append("<label class=\"chk\"><input type=\"checkbox\" class=\"pick\" value=\"")
                    .append(esc(childRel)).append("\" onchange=\"pickOne()\"></label>")
            }
            if (isDir) {
                sb.append("<a class=\"name\" href=\"/?p=").append(enc(childRel)).append("\">")
                    .append("<span class=\"ico\">").append(ico).append("</span>")
                    .append("<span class=\"nm\">").append(esc(f.name)).append("</span></a>")
            } else {
                sb.append("<span class=\"name\">")
                    .append("<span class=\"ico\">").append(ico).append("</span>")
                    .append("<span class=\"nm\">").append(esc(f.name)).append("</span>")
                    .append("<span class=\"meta\">").append(size(f.length())).append("</span></span>")
            }
            sb.append("<span class=\"acts\">")
            if (!isDir && canDownload) {
                sb.append("<a class=\"btn sm\" href=\"/dl?p=").append(enc(childRel)).append("\">下载</a>")
            }
            if (canModify) {
                sb.append("<a class=\"btn sm ghost\" href=\"/?p=").append(enc(rel))
                    .append("\" onclick=\"return ren('").append(escUrl(childRel)).append("','")
                    .append(escUrl(f.name)).append("')\">改名</a>")
            }
            if (canDelete) {
                sb.append("<button class=\"btn sm danger\" onclick=\"del('").append(escUrl(childRel))
                    .append("')\">删除</button>")
            }
            sb.append("</span></li>")
        }
        if (files.isEmpty()) sb.append("<li class=\"empty muted\">这里是空的</li>")
        sb.append("</ul>")

        req.sendText(200, page(if (rel.isEmpty()) "共享文件" else rel.substringAfterLast('/'), sb.toString()))
    }

    private fun crumb(rel: String): String {
        val sb = StringBuilder()
        sb.append("<a href=\"/?p=\">根目录</a>")
        if (rel.isEmpty()) return sb.toString()
        var acc = ""
        rel.split('/').filter { it.isNotEmpty() }.forEach { seg ->
            acc = if (acc.isEmpty()) seg else "$acc/$seg"
            sb.append("<span class=\"sep\">/</span><a href=\"/?p=").append(enc(acc)).append("\">")
                .append(esc(seg)).append("</a>")
        }
        return sb.toString()
    }

    private fun page(title: String, body: String): String = """
<!doctype html>
<html lang="zh-CN"><head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<title>${esc(title)} · 文件盒子</title>
<style>
:root{--bg:#0d1220;--card:rgba(255,255,255,.06);--line:rgba(255,255,255,.12);--txt:#eaf2ff;--mut:#9fb0cc;--cy:#6fe3ff;--pu:#a48bff}
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
body{margin:0;padding:16px 14px 40px;background:radial-gradient(120% 80% at 0% 0%,#1a2540 0%,#0d1220 55%,#0a0e18 100%);color:var(--txt);font:15px/1.55 -apple-system,BlinkMacSystemFont,"PingFang SC","Microsoft YaHei",sans-serif;min-height:100vh}
a{color:var(--cy);text-decoration:none}
.head{display:flex;align-items:flex-start;gap:10px;justify-content:space-between;margin-bottom:14px}
.crumb{font-size:14px;color:var(--mut);word-break:break-all}
.crumb a{color:var(--txt)}
.crumb .sep{margin:0 6px;color:var(--mut)}
.sub{font-size:12px;color:var(--mut);margin-top:4px}
.up{margin:0}
.btn{display:inline-flex;align-items:center;justify-content:center;gap:6px;padding:9px 14px;border-radius:12px;border:1px solid var(--line);background:var(--card);color:var(--txt);font-size:14px;cursor:pointer;transition:transform .12s ease,background .15s ease}
.btn:active{transform:scale(.97)}
.btn.sm{padding:6px 10px;font-size:13px;border-radius:10px}
.btn.primary{background:linear-gradient(120deg,var(--cy),var(--pu));color:#0b1020;border:none;font-weight:600}
.btn.danger{color:#ff8a8a;border-color:rgba(255,120,120,.35)}
.btn.ghost{color:var(--mut)}
.fold{display:flex;gap:8px;margin:10px 0 16px}
.fold input{flex:1;padding:10px 12px;border-radius:12px;border:1px solid var(--line);background:var(--card);color:var(--txt);font-size:14px;outline:none}
.fold input::placeholder{color:#6d7f9c}
.list{list-style:none;margin:0;padding:0;border-radius:16px;overflow:hidden;border:1px solid var(--line);background:var(--card)}
.row{display:flex;align-items:center;gap:10px;padding:12px 14px;border-bottom:1px solid rgba(255,255,255,.07)}
.row:last-child{border-bottom:none}
.name{display:flex;align-items:center;gap:10px;flex:1;min-width:0;color:var(--txt)}
.ico{font-size:18px;flex:none}
.nm{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.meta{font-size:12px;color:var(--mut);flex:none}
.acts{display:flex;gap:6px;flex:none}
.empty{padding:26px;text-align:center}
.muted{color:var(--mut)}
.foot{margin-top:22px;font-size:12px;color:var(--mut);text-align:center}
.fileinput{position:absolute;width:1px;height:1px;opacity:0;pointer-events:none}
.up{position:relative}
.selbar{display:flex;align-items:center;gap:10px;margin:0 0 10px;flex-wrap:wrap}
.chk{display:inline-flex;align-items:center;gap:6px;font-size:13px;color:var(--mut);padding:4px 2px}
.chk input{width:18px;height:18px;accent-color:#6fe3ff;margin:0}
.small{font-size:12px}
.toast{margin:0 0 14px;padding:10px 14px;border-radius:12px;background:rgba(111,227,255,.14);border:1px solid rgba(111,227,255,.3);font-size:13px}
</style></head>
<body>$body
<div class="foot">文件盒子 · LanBox · 局域网内直连，不经过任何服务器</div>
<script>
function del(p){if(!confirm('删除 '+p+' ？'))return false;var f=document.createElement('form');f.method='post';f.action='/del?p='+encodeURIComponent(p);document.body.appendChild(f);f.submit();return false}
function pickAll(box){document.querySelectorAll('.pick').forEach(function(c){c.checked=box.checked});pickOne()}
function pickOne(){var n=document.querySelectorAll('.pick:checked').length;var t=document.getElementById('picknum');if(t)t.textContent=n?('已选 '+n+' 项'):'未选';var a=document.getElementById('pickall');var all=document.querySelectorAll('.pick');if(a)a.checked=all.length>0&&n===all.length}
function delPick(){var picked=[].slice.call(document.querySelectorAll('.pick:checked')).map(function(c){return c.value});if(!picked.length){alert('先勾选文件');return false}if(!confirm('删除这 '+picked.length+' 项？'))return false;var f=document.createElement('form');f.method='post';f.action='/delbatch?p='+encodeURIComponent(new URLSearchParams(location.search).get('p')||'');picked.forEach(function(v){var i=document.createElement('input');i.type='hidden';i.name='n';i.value=v;f.appendChild(i)});document.body.appendChild(f);f.submit();return false}
function ren(p,old){var n=prompt('新的名字',old);if(!n||n===old)return false;var f=document.createElement('form');f.method='post';f.action='/ren?p='+encodeURIComponent(p)+'&n='+encodeURIComponent(n);document.body.appendChild(f);f.submit();return false}
</script>
</body></html>
""".trimIndent()

    // ---------------- 下载 ----------------

    private fun download(req: Req, perm: UserPerm) {
        if (!perm.download) {
            req.sendText(403, page("不可下载", "<p class=\"muted\">当前账号没有下载权限。</p>"))
            return
        }
        val rel = req.q("p")
        val f = safeResolve(rel)
        if (f == null || !f.isFile) {
            req.sendText(404, page("文件不存在", "<p class=\"muted\">没有这个文件。</p>"))
            return
        }
        if (!Perms.allows(perms, rel, "download")) {
            req.sendText(403, page("不可下载", "<p class=\"muted\">这个目录只允许上传。</p>"))
            return
        }
        val total = f.length()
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
                start = (total - b.toLongOrNull().orZero()).coerceAtLeast(0)
                end = total - 1
            }
            if (start > end || start >= total) {
                req.send(416, "text/plain", ByteArray(0), mapOf("Content-Range" to "bytes */$total"))
                return
            }
            partial = true
        }

        val headers = mutableMapOf(
            "Content-Disposition" to "attachment; filename=\"${asciiName(f.name)}\"; filename*=UTF-8''${enc(f.name)}",
            "Accept-Ranges" to "bytes"
        )
        if (partial) headers["Content-Range"] = "bytes $start-$end/$total"
        val length = end - start + 1
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ${if (partial) 206 else 200} ${if (partial) "Partial Content" else "OK"}\r\n")
        sb.append("Content-Type: application/octet-stream\r\n")
        sb.append("Content-Length: $length\r\n")
        sb.append("Connection: close\r\n")
        headers.forEach { (k, v) -> sb.append("$k: $v\r\n") }
        sb.append("\r\n")
        req.out.write(sb.toString().toByteArray(Charsets.UTF_8))

        val throttle = Throttle(speedKBps)
        FileInputStream(f).use { fin ->
            fin.channel.position(start)
            val buf = ByteArray(64 * 1024)
            var sent = 0L
            while (sent < length) {
                val want = minOf(buf.size.toLong(), length - sent).toInt()
                val n = fin.read(buf, 0, want)
                if (n <= 0) break
                req.out.write(buf, 0, n)
                sent += n
                throttle.account(n)
            }
            req.out.flush()
        }
    }

    // ---------------- 上传 ----------------

    private fun upload(req: Req, perm: UserPerm) {
        val rel = req.q("p")
        val dir = safeResolve(rel)
        if (dir == null || !dir.isDirectory) {
            req.sendText(404, page("目录不存在", "<p class=\"muted\">上传目标目录不在共享范围内。</p>"))
            return
        }
        if (!Perms.can(perm, perms, rel, "upload")) {
            req.sendText(403, page("不可上传", "<p class=\"muted\">这个目录不允许上传。</p>"))
            return
        }
        val ctype = req.header("content-type")
        val boundary = boundaryOf(ctype)
        if (boundary == null) {
            req.sendText(400, page("请求无效", "<p class=\"muted\">不是标准的文件上传表单。</p>"))
            return
        }
        val length = req.header("content-length").toLongOrNull() ?: -1L
        if (length <= 0) {
            req.sendText(400, page("请求无效", "<p class=\"muted\">缺少内容长度。</p>"))
            return
        }
        val throttle = Throttle(speedKBps)
        var saved = 0
        var failed = 0
        streamParts(req.input, boundary, length) { part ->
            if (part.fileName != null) {
                val safeName = sanitize(part.fileName)
                if (safeName == null) {
                    part.skip(true)
                    failed++
                } else {
                    val target = uniqueFile(dir, safeName)
                    FileOutputStream(target).use { fos ->
                        val buf = ByteArray(64 * 1024)
                        var n = part.input.read(buf)
                        while (n > 0) {
                            fos.write(buf, 0, n)
                            throttle.account(n)
                            n = part.input.read(buf)
                        }
                    }
                    saved++
                }
            } else {
                part.skip(true)
            }
        }
        val back = "/?p=${enc(rel)}"
        val msg = if (failed > 0) "已上传 $saved 个文件，$failed 个被忽略" else "已上传 $saved 个文件"
        req.sendText(303, "", mapOf("Location" to "$back&msg=${enc(msg)}"))
    }

    private fun boundaryOf(contentType: String): String? {
        if (!contentType.lowercase(Locale.US).startsWith("multipart/form-data")) return null
        val i = contentType.lowercase(Locale.US).indexOf("boundary=")
        if (i < 0) return null
        return contentType.substring(i + 9).trim().substringBefore(';').trim('"')
    }

    private class Part(val name: String, val fileName: String?, val input: InputStream) {
        private var skipped = false
        fun skip(all: Boolean) {
            if (!all || skipped) return
            skipped = true
            runCatching { input.readBytes() }
        }
    }

    /** 流式解析 multipart，file 部分的内容直接写到目标文件，避免占内存 */
    private fun streamParts(raw: InputStream, boundary: String, length: Long, onPart: (Part) -> Unit) {
        val counted = CountingInput(raw, length)
        val br = HeaderLineReader(counted)
        val delim = "\r\n--$boundary".toByteArray(Charsets.UTF_8)
        // 先把第一段边界读掉
        var line = br.line()
        while (line != null && !line.trimEnd().endsWith("--$boundary")) line = br.line()

        while (true) {
            var headerLine = br.line() ?: return
            if (headerLine.isEmpty()) headerLine = br.line() ?: return
            var name = ""
            var fileName: String? = null
            var cur = headerLine
            while (cur.isNotEmpty()) {
                val lower = cur.lowercase(Locale.US)
                if (lower.startsWith("content-disposition:")) {
                    name = attr(cur, "name") ?: ""
                    fileName = attr(cur, "filename")
                }
                cur = br.line() ?: break
            }
            val partInput = BoundaryInput(counted, delim)
            val part = Part(name, fileName, partInput)
            onPart(part)
            part.skip(true)
            if (partInput.atEnd) return
        }
    }

    private fun attr(header: String, key: String): String? {
        val lower = header.lowercase(Locale.US)
        val i = lower.indexOf("$key=\"")
        if (i < 0) {
            val j = lower.indexOf("$key=")
            if (j < 0) return null
            return header.substring(j + key.length + 1).substringBefore(';').trim().trim('"')
        }
        val from = i + key.length + 2
        val end = header.indexOf('"', from)
        if (end < 0) return null
        return header.substring(from, end)
    }

    /** 统计已读字节，避免越界读到下一个请求 */
    private class CountingInput(private val inner: InputStream, private var remaining: Long) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = inner.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val want = minOf(len.toLong(), remaining).toInt()
            val n = inner.read(b, off, want)
            if (n > 0) remaining -= n
            return n
        }
    }

    /** 按行读请求头 */
    private class HeaderLineReader(private val input: InputStream) {
        fun line(): String? {
            val sb = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0) return if (sb.isEmpty()) null else sb.toString()
                if (c == '\n'.code) return sb.toString().trimEnd('\r')
                if (c == '\r'.code) continue
                sb.append(c.toChar())
                if (sb.length > 8192) return sb.toString()
            }
        }
    }

    /** 读到下一个边界为止的部件内容流 */
    private class BoundaryInput(private val input: InputStream, private val delim: ByteArray) : InputStream() {
        var atEnd = false
            private set
        private var hitEnd = false
        private val matched = ByteArrayOutputStream()

        override fun read(): Int {
            val one = ByteArray(1)
            val n = read(one, 0, 1)
            return if (n <= 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (hitEnd || len <= 0) return -1
            var produced = 0
            while (produced < len) {
                val c = input.read()
                if (c < 0) {
                    hitEnd = true
                    atEnd = true
                    break
                }
                matched.write(c)
                if (matchesDelim()) {
                    // 整个分隔符吃掉，结束
                    matched.reset()
                    hitEnd = true
                    atEnd = true
                    // 结束标记后可能跟 "--"
                    val a = input.read()
                    if (a == '-'.code) input.read()
                    break
                }
                if (!isPrefixOfDelim()) {
                    // 不是边界前缀，全部吐出
                    val bytes = matched.toByteArray()
                    matched.reset()
                    for (x in bytes) {
                        if (produced == len) {
                            // 放不下，留一个待读
                            pending = x
                            return len
                        }
                        b[off + produced] = x
                        produced++
                    }
                    if (produced >= len) break
                }
            }
            return if (produced == 0 && hitEnd) -1 else produced
        }

        private var pending: Byte? = null

        private fun matchesDelim(): Boolean {
            val cur = matched.toByteArray()
            return cur.size == delim.size && cur.contentEquals(delim)
        }

        private fun isPrefixOfDelim(): Boolean {
            val cur = matched.toByteArray()
            if (cur.size > delim.size) return false
            for (i in cur.indices) if (cur[i] != delim[i]) return false
            return true
        }
    }

    // ---------------- 删除 / 新建 / 改名 ----------------

    private fun remove(req: Req, perm: UserPerm) {
        val rel = req.q("p")
        val f = safeResolve(rel)
        val back = backTo(rel)
        if (f == null || rel.isEmpty()) {
            req.sendText(403, page("不允许删除", "<p class=\"muted\">共享根目录不能删除。</p>"))
            return
        }
        if (!Perms.can(perm, perms, rel, "delete")) {
            req.sendText(403, page("不可删除", "<p class=\"muted\">这个目录不允许删除。</p>"))
            return
        }
        val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
        req.sendText(303, "", mapOf("Location" to "$back&msg=${enc(if (ok) "已删除" else "删除失败")}"))
    }

    /** 批量删除：表单里多个同名 n 字段，一个一个校验权限再删 */
    private fun removeBatch(req: Req, perm: UserPerm) {
        val rel = req.q("p")
        val back = backTo(rel)
        val names = req.formAll("n").ifEmpty { req.query["n"]?.let { listOf(it) } ?: emptyList() }
        var ok = 0
        var denied = 0
        names.forEach { name ->
            val childRel = if (rel.isEmpty()) name else "$rel/$name"
            val f = safeResolve(childRel)
            if (f == null || !Perms.can(perm, perms, childRel, "delete")) {
                denied++
                return@forEach
            }
            val done = runCatching { if (f.isDirectory) f.deleteRecursively() else f.delete() }.getOrDefault(false)
            if (done) ok++ else denied++
        }
        val msg = "已删除 $ok 项" + if (denied > 0) "，$denied 项被拒绝" else ""
        req.sendText(303, "", mapOf("Location" to "$back&msg=${enc(msg)}"))
    }

    private fun mkdir(req: Req, perm: UserPerm) {
        val rel = req.q("p")
        val name = req.q("n").trim().ifBlank { req.form("n").trim() }
        val back = backTo(rel)
        if (!Perms.can(perm, perms, rel, "mkdir")) {
            req.sendText(403, page("不可新建", "<p class=\"muted\">这个目录不允许新建。</p>"))
            return
        }
        val safe = sanitize(name)
        val dir = safeResolve(rel)
        if (safe == null || dir == null) {
            req.sendText(400, page("名称无效", "<p class=\"muted\">换个名字再试。</p>"))
            return
        }
        val target = File(dir, safe)
        val ok = !target.exists() && target.mkdirs()
        req.sendText(303, "", mapOf("Location" to "$back&msg=${enc(if (ok) "已新建 $safe" else "新建失败，可能已存在")}"))
    }

    private fun rename(req: Req, perm: UserPerm) {
        val rel = req.q("p")
        val newName = req.q("n").trim().ifBlank { req.form("n").trim() }
        val back = backTo(rel)
        val f = safeResolve(rel)
        val safe = sanitize(newName)
        if (!Perms.can(perm, perms, rel, "modify")) {
            req.sendText(403, page("不可改名", "<p class=\"muted\">这个目录不允许改名。</p>"))
            return
        }
        if (f == null || safe == null || !f.exists()) {
            req.sendText(400, page("改名失败", "<p class=\"muted\">文件不存在或名字无效。</p>"))
            return
        }
        val target = File(f.parentFile, safe)
        val ok = !target.exists() && f.renameTo(target)
        req.sendText(303, "", mapOf("Location" to "$back&msg=${enc(if (ok) "已改名" else "改名失败")}"))
    }

    private fun backTo(rel: String): String {
        val parent = rel.trim('/').substringBeforeLast('/', "")
        return if (parent.isEmpty()) "/?p=" else "/?p=${enc(parent)}"
    }

    // ---------------- 小工具 ----------------

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var i = 1
        while (f.exists() && i < 999) {
            f = File(dir, "$base ($i)$ext")
            i++
        }
        return f
    }

    private fun sanitize(name: String): String? {
        val n = name.substringAfterLast('/').substringAfterLast('\\').trim()
        if (n.isEmpty() || n == "." || n == "..") return null
        if (n.contains('\u0000')) return null
        return n.take(120)
    }

    private fun asciiName(name: String): String =
        name.map { if (it.code in 32..126 && it != '"') it else '_' }.joinToString("")

    private fun fileIcon(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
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

    private fun size(n: Long): String = when {
        n < 1024 -> "$n B"
        n < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", n / 1024.0)
        n < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", n / 1024.0 / 1024.0)
        else -> String.format(Locale.US, "%.2f GB", n / 1024.0 / 1024.0 / 1024.0)
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun escUrl(s: String): String = esc(s).replace("'", "\\'")

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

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
            if (sb.length > 16384) return sb.toString()
        }
    }

    /** 令牌桶式限速，交给调用方按字节记账 */
    private class Throttle(private val kbPerSec: Int) {
        private val bps = kbPerSec.coerceAtLeast(0) * 1024L
        private var startNs = System.nanoTime()
        private var written = 0L

        fun account(n: Int) {
            if (bps <= 0L) return
            written += n
            val expectNs = written * 1_000_000_000L / bps
            val actualNs = System.nanoTime() - startNs
            val gap = expectNs - actualNs
            if (gap > 2_000_000L) {
                runCatching { Thread.sleep((gap / 1_000_000L).coerceIn(1, 100)) }
            }
        }
    }
}

// 兼容 Long? 的 orZero
private fun Long?.orZero(): Long = this ?: 0L

// 没用到但保留给未来的日期展示
@Suppress("unused")
private fun fmtDate(t: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date(t))
