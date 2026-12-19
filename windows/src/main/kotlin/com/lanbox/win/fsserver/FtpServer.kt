package com.lanbox.win.fsserver

import com.lanbox.win.data.DirPerm
import com.lanbox.win.data.Perms
import com.lanbox.win.data.UserPerm
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * 内置 FTP / FTPS 服务端。
 * · 只暴露 rootDir 一个目录，路径做了逃逸防护
 * · 支持显式 TLS（AUTH TLS + PROT P），证书运行时自签生成
 * · 密码错误 3 次断开
 */
class FtpServer(
    private var rootDir: File,
    private val port: Int,
    private val users: List<Pair<String, String>>,
    private val enableTls: Boolean,
    @Volatile var allowPublic: Boolean = false,
    /** 每个账号的权限（管理员全开，普通账号默认只有下载） */
    private val userPerms: Map<String, UserPerm> = emptyMap(),
    /** 目录权限规则，与网页共享共用 */
    private val perms: List<DirPerm> = emptyList(),
    /** 限速 KB/s，0 表示不限 */
    private val speedKBps: Int = 0
) {

    /** 来源是否属于局域网 / 本机（公网访问关闭时只允许这些地址） */
    private fun isLanAddress(addr: InetAddress?): Boolean {
        if (addr == null) return false
        if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress) return true
        val b = addr.address
        if (b.size == 4) {
            val b0 = b[0].toInt() and 0xFF
            val b1 = b[1].toInt() and 0xFF
            if (b0 == 100 && b1 in 64..127) return true          // 100.64/10 运营商 NAT
            if (b0 == 198 && b1 in 18..19) return true           // 198.18/15 基准测试段
            if (b0 == 169 && b1 == 254) return true              // 链路本地
            if (b0 >= 240) return true                            // 保留段
            return false
        }
        if (b.size == 16) {
            // IPv4-mapped 地址（::ffff:a.b.c.d）：取后 4 字节按 IPv4 规则判断
            val mapped = (0..9).all { b[it] == 0.toByte() } && b[10] == 0xFF.toByte() && b[11] == 0xFF.toByte()
            if (mapped) return isLanAddress(InetAddress.getByAddress(b.copyOfRange(12, 16)))
            val b0 = b[0].toInt() and 0xFF
            val b1 = b[1].toInt() and 0xFF
            if (b0 == 0xFC || b0 == 0xFD) return true            // fc00::/7 唯一本地地址
            if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return true  // fe80::/10 链路本地
        }
        return false
    }

    /** Windows 文件名里不允许的字符：手机上发来的名字若命中，直接给明确提示 */
    private fun illegalName(arg: String): String? {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return null
        val bad = "?*|<>:\""
        for (seg in arg.split('/')) {
            if (seg.isEmpty()) continue
            seg.firstOrNull { it in bad }?.let { return it.toString() }
        }
        return null
    }

    /** 一条在线连接：账号、来源地址、登录时间、当前在做什么 */
    class OnlineSession(val ip: String, val since: Long) {
        @Volatile var user: String = "-"
        @Volatile var action: String = "已连接"
    }

    /** 当前在线连接（界面上展示"谁连着"） */
    val online = java.util.concurrent.CopyOnWriteArrayList<OnlineSession>()

    /** 运行中修改共享目录（界面上切目录时用） */
    fun changeRoot(dir: File) {
        dir.mkdirs()
        rootDir = dir
    }

    @Volatile
    var running: Boolean = false
        private set

    private var serverSocket: ServerSocket? = null
    private var sslContext: SSLContext? = null

    fun start() {
        rootDir.mkdirs()
        if (enableTls) sslContext = buildContext()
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
        }, "ftp-accept").apply { isDaemon = true }.start()
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    // ---------------- 单个客户端 ----------------

    private inner class Session(val socket: Socket) {

        var out: PrintWriter? = null
        var reader: BufferedReader? = null
        var current = socket
        var authed = false
        var pendingUser: String? = null
        var failed = 0
        var dir = ""
        var tls = false
        var protP = false
        var pasv: ServerSocket? = null
        /** 主动模式（PORT / EPRT）里客户端给出的数据地址；PASV / EPSV 时清空 */
        var activeTarget: java.net.InetSocketAddress? = null
        var renameFrom: String? = null
        /** 当前账号权限 */
        var perm: UserPerm = UserPerm(false, false, false, false)
        var type = "I"
        /** REST 断点续传偏移 */
        var rest: Long = 0

        fun openStreams() {
            out = PrintWriter(OutputStreamWriter(current.getOutputStream(), Charsets.UTF_8), true)
            reader = BufferedReader(InputStreamReader(current.getInputStream(), Charsets.UTF_8))
        }
    }

    private fun handle(socket: Socket) {
        val peer = socket.inetAddress
        if (!allowPublic && !isLanAddress(peer)) {
            // 公网访问没开：连上就直接劝离，不进入认证流程
            runCatching {
                val out = socket.getOutputStream()
                out.write("421 当前只允许局域网访问，请在电脑端「我的共享」里打开公网访问\r\n".toByteArray(Charsets.UTF_8))
                out.flush()
            }
            runCatching { socket.close() }
            return
        }
        val s = Session(socket)
        val info = OnlineSession(peer?.hostAddress ?: "?", System.currentTimeMillis())
        online.add(info)
        try {
            s.openStreams()
            reply(s, "220 文件盒子 FTP 服务就绪")
            while (running) {
                val line = s.reader?.readLine() ?: break
                val cmd = line.substringBefore(' ').uppercase(Locale.US)
                val arg = line.substringAfter(' ', "").trim()
                when (cmd) {
                    "USER" -> {
                        s.pendingUser = arg
                        if (enableTls && !s.authed) {
                            reply(s, "331 需要密码（若启用加密请先 AUTH TLS）")
                        } else {
                            reply(s, "331 需要密码")
                        }
                    }
                    "PASS" -> {
                        val u = s.pendingUser ?: ""
                        val matched = users.any { it.first == u && it.second == arg }
                        if (matched) {
                            s.authed = true
                            s.failed = 0
                            s.perm = userPerms[u] ?: UserPerm.GUEST
                            info.user = u
                            info.action = "空闲"
                            reply(s, "230 登录成功")
                        } else {
                            s.failed++
                            if (s.failed >= 3) {
                                reply(s, "421 密码错误次数过多，断开连接")
                                break
                            }
                            reply(s, "530 用户名或密码错误")
                        }
                    }
                    "AUTH" -> {
                        if (!enableTls) {
                            reply(s, "502 本服务未启用加密")
                        } else if (arg.uppercase(Locale.US).startsWith("TLS")) {
                            reply(s, "234 开始 TLS 握手")
                            val ctx = sslContext
                            if (ctx != null) {
                                val raw = s.current
                                val ssl = ctx.socketFactory.createSocket(
                                    raw, raw.inetAddress.hostAddress, raw.port, true
                                ) as SSLSocket
                                ssl.useClientMode = false
                                ssl.startHandshake()
                                s.current = ssl
                                s.tls = true
                                s.authed = false
                                s.openStreams()
                            }
                        } else {
                            reply(s, "504 不支持的加密类型")
                        }
                    }
                    "PBSZ" -> reply(s, "200 PBSZ=0")
                    "PROT" -> {
                        s.protP = arg.uppercase(Locale.US) == "P"
                        reply(s, "200 PROT ${if (s.protP) "P" else "C"}")
                    }
                    "FEAT" -> {
                        reply(s, "211-Features:")
                        send(s, " UTF8")
                        if (enableTls) send(s, " AUTH TLS")
                        send(s, " PBSZ")
                        send(s, " PROT")
                        send(s, " SIZE")
                        send(s, " MDTM")
                        send(s, " PASV")
                        send(s, " REST STREAM")
                        reply(s, "211 End")
                    }
                    "OPTS" -> reply(s, "200 OK")
                    "SYST" -> reply(s, "215 UNIX Type: L8")
                    "NOOP" -> reply(s, "200 OK")
                    "PWD", "XPWD" -> reply(s, "257 \"/${s.dir}\" is current directory")
                    "CWD" -> {
                        val target = resolve(s, arg)
                        if (target != null && target.isDirectory) {
                            s.dir = relativeTo(target)
                            reply(s, "250 目录切换成功")
                        } else {
                            reply(s, "550 目录不存在")
                        }
                    }
                    "CDUP" -> {
                        val idx = s.dir.lastIndexOf('/')
                        s.dir = if (idx <= 0) "" else s.dir.substring(0, idx)
                        reply(s, "250 已返回上级目录")
                    }
                    "TYPE" -> {
                        s.type = arg.uppercase(Locale.US).take(1)
                        reply(s, "200 类型已切换")
                    }
                    "PASV" -> openPassive(s)
                    "EPSV" -> openEpsv(s)
                    "PORT" -> {
                        val target = parsePort(s, arg)
                        if (target == null) reply(s, "501 PORT 参数不合法") else {
                            s.activeTarget = target
                            runCatching { s.pasv?.close() }; s.pasv = null
                            reply(s, "200 PORT 命令成功")
                        }
                    }
                    "EPRT" -> {
                        val target = parseEprt(s, arg)
                        if (target == null) reply(s, "501 EPRT 参数不合法") else {
                            s.activeTarget = target
                            runCatching { s.pasv?.close() }; s.pasv = null
                            reply(s, "200 EPRT 命令成功")
                        }
                    }
                    "LIST" -> { info.action = "浏览目录"; sendListing(s, arg, nlst = false) }
                    "NLST" -> { info.action = "浏览目录"; sendListing(s, arg, nlst = true) }
                    "REST" -> {
                        s.rest = arg.toLongOrNull()?.coerceAtLeast(0) ?: 0
                        reply(s, "350 将从 ${s.rest} 字节处继续")
                    }
                    "SIZE" -> {
                        val f = resolve(s, arg)
                        if (f != null && f.isFile) reply(s, "213 ${f.length()}") else reply(s, "550 文件不存在")
                    }
                    "MDTM" -> {
                        val f = resolve(s, arg)
                        if (f != null) {
                            val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
                            reply(s, "213 ${fmt.format(Date(f.lastModified()))}")
                        } else {
                            reply(s, "550 文件不存在")
                        }
                    }
                    "RETR" -> { info.action = "下载 " + arg.substringAfterLast('/'); sendFile(s, arg) }
                    "STOR" -> { info.action = "上传 " + arg.substringAfterLast('/'); receiveFile(s, arg) }
                    "DELE" -> {
                        if (!requireAuth(s)) return
                        val f = resolve(s, arg)
                        when {
                            !s.perm.delete -> reply(s, "550 当前账号没有删除权限")
                            f != null && !Perms.allows(perms, relativeTo(f), "delete") -> reply(s, "550 该目录不允许删除")
                            f != null && f.isFile && f.delete() -> reply(s, "250 删除成功")
                            else -> reply(s, "550 删除失败")
                        }
                    }
                    "MKD", "XMKD" -> {
                        if (!requireAuth(s)) return
                        illegalName(arg)?.let {
                            reply(s, "550 文件夹名里有 Windows 不允许的字符「$it」，换个名字吧")
                            return
                        }
                        val f = resolve(s, arg)
                        when {
                            f == null -> reply(s, "550 创建失败：路径不合法")
                            !s.perm.upload -> reply(s, "550 当前账号没有上传 / 新建权限")
                            !Perms.allows(perms, relativeTo(f), "mkdir") -> reply(s, "550 该目录不允许新建")
                            f.isDirectory || f.mkdirs() -> reply(s, "257 \"/${relativeTo(f)}\" 已创建")
                            else -> reply(s, "550 创建失败（目录可能同名或没有写入权限）")
                        }
                    }
                    "RMD", "XRMD" -> {
                        if (!requireAuth(s)) return
                        val f = resolve(s, arg)
                        when {
                            !s.perm.delete -> reply(s, "550 当前账号没有删除权限")
                            f != null && !Perms.allows(perms, relativeTo(f), "delete") -> reply(s, "550 该目录不允许删除")
                            f != null && f.isDirectory && f.delete() -> reply(s, "250 已删除")
                            else -> reply(s, "550 删除失败")
                        }
                    }
                    "RNFR" -> {
                        if (!requireAuth(s)) return
                        val f = resolve(s, arg)
                        when {
                            !s.perm.modify -> reply(s, "550 当前账号没有改名权限")
                            f != null && !Perms.allows(perms, relativeTo(f), "modify") -> reply(s, "550 该目录不允许改名")
                            else -> {
                                s.renameFrom = arg
                                reply(s, "350 请提供新名称")
                            }
                        }
                    }
                    "RNTO" -> {
                        if (!requireAuth(s)) return
                        val from = resolve(s, s.renameFrom ?: "")
                        val to = resolve(s, arg)
                        when {
                            !s.perm.modify -> reply(s, "550 当前账号没有改名权限")
                            from != null && !Perms.allows(perms, relativeTo(from), "modify") -> reply(s, "550 该目录不允许改名")
                            from != null && to != null && from.renameTo(to) -> reply(s, "250 重命名成功")
                            else -> reply(s, "550 重命名失败")
                        }
                        s.renameFrom = null
                    }
                    "QUIT" -> {
                        reply(s, "221 再见")
                        break
                    }
                    else -> reply(s, "502 命令未实现：$cmd")
                }
            }
        } catch (_: Exception) {
        } finally {
            online.remove(info)
            runCatching { s.pasv?.close() }
            runCatching { s.current.close() }
        }
    }

    private fun requireAuth(s: Session): Boolean {
        if (!s.authed) {
            reply(s, "530 请先登录")
            return false
        }
        return true
    }

    private fun reply(s: Session, text: String) {
        s.out?.print(text + "\r\n")
        s.out?.flush()
    }

    private fun send(s: Session, text: String) {
        s.out?.print(text + "\r\n")
    }

    private fun relativeTo(file: File): String {
        val rootPath = rootDir.absolutePath
        return file.absolutePath.removePrefix(rootPath).trim('/')
    }

    /** 解析路径并阻止跳出根目录 */
    private fun resolve(s: Session, arg: String): File? {
        val clean = arg.trim().removePrefix("/")
        val base = File(rootDir, s.dir)
        val target = if (clean.isEmpty()) base else File(base, clean)
        val canonical = runCatching { target.canonicalFile }.getOrNull() ?: return null
        return if (canonical.absolutePath.startsWith(rootDir.canonicalFile.absolutePath)) canonical else null
    }

    /** 取一个 IPv4 本机地址：PASV 的 227 回复只认 IPv4，控制连接若走 IPv6 就退回局域网 IPv4 */
    private fun ipv4Local(s: Session): java.net.Inet4Address? {
        (s.current.localAddress as? java.net.Inet4Address)?.let { if (!it.isAnyLocalAddress) return it }
        return runCatching {
            java.net.NetworkInterface.getNetworkInterfaces().asSequence()
                .flatMap { it.inetAddresses.asSequence() }
                .filterIsInstance<java.net.Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }
        }.getOrNull()
    }

    private fun openPassive(s: Session) {
        runCatching { s.pasv?.close() }
        s.activeTarget = null
        val local = ipv4Local(s)
        if (local == null) {
            reply(s, "425 没有可用的 IPv4 地址，请使用 EPSV")
            return
        }
        val ps = ServerSocket(0, 2, local)
        s.pasv = ps
        val p = ps.localPort
        val host = local.hostAddress.replace('.', ',')
        reply(s, "227 Entering Passive Mode ($host,${p / 256},${p % 256})")
    }

    private fun openEpsv(s: Session) {
        runCatching { s.pasv?.close() }
        s.activeTarget = null
        val ps = ServerSocket(0, 2, s.current.localAddress)
        s.pasv = ps
        reply(s, "229 Entering Extended Passive Mode (|||${ps.localPort}|)")
    }

    /** PORT h1,h2,h3,h4,p1,p2 —— 主动模式：由服务端回连客户端给的地址 */
    private fun parsePort(s: Session, arg: String): java.net.InetSocketAddress? = runCatching {
        val n = arg.split(',').map { it.trim().toInt() }
        if (n.size != 6) return null
        if (n.any { it !in 0..255 }) return null
        val host = "${n[0]}.${n[1]}.${n[2]}.${n[3]}"
        val port = n[4] * 256 + n[5]
        if (port <= 0 || port > 65535) return null
        // 防 FTP 弹跳攻击：只回连控制连接的对端地址
        if (host != s.current.inetAddress.hostAddress) return null
        java.net.InetSocketAddress(java.net.InetAddress.getByName(host), port)
    }.getOrNull()

    /** EPRT |1|ipv4|port| 或 |2|ipv6|port| */
    private fun parseEprt(s: Session, arg: String): java.net.InetSocketAddress? = runCatching {
        if (arg.length < 7) return null
        val d = arg[0]
        val parts = arg.split(d).filter { it.isNotEmpty() }
        if (parts.size < 3) return null
        val host = parts[1]
        val port = parts[2].toInt()
        if (port <= 0 || port > 65535) return null
        val addr = java.net.InetAddress.getByName(host)
        if (addr.hostAddress != s.current.inetAddress.hostAddress) return null
        java.net.InetSocketAddress(addr, port)
    }.getOrNull()

    private fun acceptedData(s: Session): Socket? {
        val active = s.activeTarget
        if (active != null) {
            s.activeTarget = null
            val raw = runCatching {
                Socket().apply {
                    bind(java.net.InetSocketAddress(s.current.localAddress, 0))
                    soTimeout = 8000
                    connect(active, 5000)
                    soTimeout = 0
                }
            }.getOrNull() ?: return null
            return secureData(s, raw)
        }
        val ps = s.pasv ?: return null
        val raw = runCatching { ps.accept() }.getOrNull()
        runCatching { ps.close() }
        s.pasv = null
        if (raw == null) return null
        return secureData(s, raw)
    }

    /** PROT P 时把数据连接也包成 TLS；握手失败就退回明文，避免整个传输卡死 */
    private fun secureData(s: Session, raw: Socket): Socket {
        if (s.protP && sslContext != null) {
            return runCatching {
                (sslContext!!.socketFactory.createSocket(raw, raw.inetAddress.hostAddress, raw.port, true) as SSLSocket).apply {
                    useClientMode = false
                    startHandshake()
                }
            }.getOrNull() ?: raw
        }
        return raw
    }

    private fun sendListing(s: Session, arg: String, nlst: Boolean = false) {
        // LIST 后面可能跟 -a / -la / -al 之类的选项，去掉选项再当路径解析
        val cleanArg = arg.split(' ').filter { it.isNotBlank() && !it.startsWith("-") }.joinToString(" ")
        val target = if (cleanArg.isBlank()) {
            File(rootDir, s.dir)
        } else {
            resolve(s, cleanArg)
        } ?: run {
            reply(s, "550 路径不存在")
            return
        }
        if (!target.exists()) {
            reply(s, "550 路径不存在")
            return
        }
        reply(s, "150 开始传输目录列表")
        val data = acceptedData(s)
        if (data == null) {
            reply(s, "425 无法建立数据连接")
            return
        }
        try {
            data.getOutputStream().use { os ->
                val fmt = SimpleDateFormat("MMM dd HH:mm", Locale.US)
                val items = if (target.isDirectory) {
                    (target.listFiles() ?: emptyArray()).map { it as File? }.filterNotNull()
                } else {
                    listOf(target)
                }
                items.filter { it.name != "." && it.name != ".." }.forEach { f ->
                    val isDir = f.isDirectory
                    val perms = if (isDir) "drwxr-xr-x" else "-rw-r--r--"
                    val name = f.name
                    val line = if (nlst) "$name\r\n"
                    else "$perms 1 owner group ${f.length()} ${fmt.format(Date(f.lastModified()))} $name\r\n"
                    os.write(line.toByteArray(Charsets.UTF_8))
                }
                os.flush()
            }
            reply(s, "226 目录列表传输完毕")
        } catch (e: Exception) {
            reply(s, "426 传输中断")
        } finally {
            runCatching { data.close() }
        }
    }

    private fun sendFile(s: Session, arg: String) {
        illegalName(arg)?.let {
            reply(s, "550 文件名里有 Windows 不允许的字符「$it」，请把手机端升级到 v2.4 后再下载")
            return
        }
        val f = resolve(s, arg)
        if (f == null || !f.isFile) {
            reply(s, "550 文件不存在")
            return
        }
        if (!s.perm.download) {
            reply(s, "550 当前账号没有下载权限")
            return
        }
        if (!Perms.allows(perms, relativeTo(f), "download")) {
            reply(s, "550 该目录只允许上传，不能下载")
            return
        }
        reply(s, "150 文件大小 ${f.length()} 字节")
        val data = acceptedData(s)
        if (data == null) {
            reply(s, "425 无法建立数据连接")
            return
        }
        val skip = s.rest.also { s.rest = 0 }
        try {
            FileInputStream(f).use { input ->
                if (skip > 0) input.skip(skip)
                val out = data.getOutputStream()
                val throttle = Throttle(speedKBps)
                val buf = ByteArray(256 * 1024)
                var n: Int
                while (input.read(buf).also { n = it } > 0) {
                    out.write(buf, 0, n)
                    throttle.account(n)
                }
                out.flush()
            }
            reply(s, "226 传输完成")
        } catch (e: Exception) {
            reply(s, "426 传输中断")
        } finally {
            runCatching { data.close() }
        }
    }

    private fun receiveFile(s: Session, arg: String) {
        if (!requireAuth(s)) return
        illegalName(arg)?.let {
            reply(s, "550 文件名里有 Windows 不允许的字符「$it」，请把手机端升级到 v2.4 后再传")
            return
        }
        val f = resolve(s, arg)
        if (f == null) {
            reply(s, "550 路径不合法")
            return
        }
        if (!s.perm.upload) {
            reply(s, "550 当前账号没有上传权限")
            return
        }
        if (!Perms.allows(perms, relativeTo(f), "upload")) {
            reply(s, "550 该目录不允许上传")
            return
        }
        reply(s, "150 准备接收")
        val data = acceptedData(s)
        if (data == null) {
            reply(s, "425 无法建立数据连接")
            return
        }
        val throttle = Throttle(speedKBps)
        try {
            f.parentFile?.mkdirs()
            val skip = s.rest.also { s.rest = 0 }
            if (skip > 0) {
                java.io.RandomAccessFile(f, "rw").use { raf ->
                    raf.seek(skip)
                    data.getInputStream().use { input ->
                        val buf = ByteArray(256 * 1024)
                        var n: Int
                        while (input.read(buf).also { n = it } > 0) {
                            raf.write(buf, 0, n)
                            throttle.account(n)
                        }
                    }
                }
            } else {
                FileOutputStream(f).use { out ->
                    data.getInputStream().use { input ->
                        val buf = ByteArray(256 * 1024)
                        var n: Int
                        while (input.read(buf).also { n = it } > 0) {
                            out.write(buf, 0, n)
                            throttle.account(n)
                        }
                    }
                    out.flush()
                }
            }
            reply(s, "226 上传完成")
        } catch (e: Exception) {
            reply(s, "426 传输中断")
        } finally {
            runCatching { data.close() }
        }
    }

    private fun buildContext(): SSLContext {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val now = Date()
        val end = Date(now.time + 3650L * 24 * 3600 * 1000)
        val name = X500Name("CN=LanBox, O=LanBox, C=CN")
        val builder = JcaX509v3CertificateBuilder(
            name, BigInteger.valueOf(System.currentTimeMillis()), now, end, name, kp.public
        )
        val cert = JcaX509CertificateConverter()
            .getCertificate(builder.build(JcaContentSignerBuilder("SHA256WithRSA").build(kp.private)))
        val ks = KeyStore.getInstance("PKCS12").apply { load(null, null) }
        ks.setKeyEntry("lanbox", kp.private, PASS.toCharArray(), arrayOf(cert))
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, PASS.toCharArray())
        return SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
    }

    /** 记账式限速，超速短暂睡一下，不影响断点续传 */
    private class Throttle(kbPerSec: Int) {
        private val bps = kbPerSec.coerceAtLeast(0) * 1024L
        private val startNs = System.nanoTime()
        private var written = 0L

        fun account(n: Int) {
            if (bps <= 0L) return
            written += n
            val expectNs = written * 1_000_000_000L / bps
            val gap = expectNs - (System.nanoTime() - startNs)
            if (gap > 2_000_000L) runCatching { Thread.sleep((gap / 1_000_000L).coerceIn(1, 100)) }
        }
    }

    companion object {
        private const val PASS = "lanbox-tls"

        private val IPV4_REGEX = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")

        /** 从各家回显服务的返回文本里挑出第一个合法 IPv4（有的回 "当前 IP：x.x.x.x …"，有的只回一行 IP） */
        internal fun extractIpv4(body: String): String? =
            IPV4_REGEX.findAll(body).map { it.value }
                .firstOrNull { ip -> ip.split('.').all { (it.toIntOrNull() ?: 999) in 0..255 } }

        /**
         * 查本机公网出口 IP。
         * 同时问几个回显服务，谁先给出合法地址就用谁；全部超时或失败返回 null（界面会提示获取失败，不编造）。
         */
        fun publicAddress(timeoutMs: Int = 3000): String? {
            val urls = listOf(
                "https://myip.ipip.net",
                "https://4.ipw.cn",
                "https://ip.3322.net",
                "https://api.ipify.org",
                "https://ipinfo.io/ip",
                "https://ifconfig.me/ip"
            )
            val result = java.util.concurrent.atomic.AtomicReference<String?>(null)
            val latch = java.util.concurrent.CountDownLatch(1)
            urls.forEach { u ->
                Thread {
                    val ip = runCatching { fetchText(u, timeoutMs, insecure = false) }
                        .recoverCatching { fetchText(u, timeoutMs, insecure = true) } // 证书库缺失 / 过期时的兜底
                        .getOrNull()?.let { extractIpv4(it) }
                    if (ip != null && result.compareAndSet(null, ip)) latch.countDown()
                }.apply { isDaemon = true; name = "public-ip" }.start()
            }
            latch.await(timeoutMs.toLong() + 200L, java.util.concurrent.TimeUnit.MILLISECONDS)
            return result.get()
        }

        /**
         * 只用于读取「我自己的出口 IP」这一次性查询：不携带任何账号数据。
         * insecure = true 时不校验证书 —— 个别电脑的运行时证书库缺根证书会直接握手失败，
         * 这个查询即使被中间人截了也只是多看到一个假的 IP 数字，不涉及凭据；
         * 正式业务（FTP/FTPS、SMB）不走这条通道。
         */
        private fun fetchText(url: String, timeoutMs: Int, insecure: Boolean): String {
            val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "LanBox-Win/1.0")
            }
            if (insecure && conn is javax.net.ssl.HttpsURLConnection) {
                val ctx = javax.net.ssl.SSLContext.getInstance("TLS")
                ctx.init(null, arrayOf(object : javax.net.ssl.X509TrustManager {
                    override fun checkClientTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?) {}
                    override fun checkServerTrusted(c: Array<out java.security.cert.X509Certificate>?, a: String?) {}
                    override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
                }), java.security.SecureRandom())
                conn.sslSocketFactory = ctx.socketFactory
                conn.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
            }
            return conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        }

        fun localAddress(): String = runCatching {
            java.net.NetworkInterface.getNetworkInterfaces().asSequence()
                .flatMap { it.inetAddresses.asSequence() }
                .firstOrNull { it.isSiteLocalAddress && it.address.size == 4 }
                ?.hostAddress
        }.getOrNull() ?: "127.0.0.1"

        fun defaultRoot(baseDir: File): File = File(baseDir, "shared").apply { mkdirs() }
    }
}
