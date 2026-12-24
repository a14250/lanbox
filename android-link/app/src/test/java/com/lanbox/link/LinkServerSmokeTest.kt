package com.lanbox.link

import com.lanbox.link.net.LinkShareServer
import com.lanbox.link.net.LinkStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files

/** 纯 JVM 冒烟：服务端逻辑与安卓共用的同一份 LinkShare.kt */
class LinkServerSmokeTest {

    private val port = 19334

    private fun tmp(): File = Files.createTempDirectory("lbt").toFile()

    private class R(val code: Int, val body: ByteArray, val headers: Map<String, List<String>>) {
        val text: String get() = String(body, Charsets.UTF_8)
        fun h(k: String): String? =
            headers.entries.firstOrNull { it.key.equals(k, true) }?.value?.firstOrNull()
    }

    private fun get(path: String, cookie: String? = null, range: String? = null, follow: Boolean = false): R {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        c.instanceFollowRedirects = follow
        c.connectTimeout = 4000
        c.readTimeout = 8000
        cookie?.let { c.setRequestProperty("Cookie", it) }
        range?.let { c.setRequestProperty("Range", it) }
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream)?.readBytes() ?: ByteArray(0)
        val h = c.headerFields.filterKeys { it != null }
        c.disconnect()
        return R(code, body, h)
    }

    private fun post(path: String, form: String): R {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        c.instanceFollowRedirects = false
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.connectTimeout = 4000
        c.readTimeout = 8000
        c.outputStream.use { it.write(form.toByteArray()) }
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream)?.readBytes() ?: ByteArray(0)
        val h = c.headerFields.filterKeys { it != null }
        c.disconnect()
        return R(code, body, h)
    }

    @Test
    fun wholeFlow() {
        LinkStore.rootOverride = tmp()
        val root = tmp()
        val data = "直链测试内容 abcdefghij".toByteArray()
        val f = File(root, "报告.txt").apply { writeBytes(data) }
        val dir = File(root, "相册").apply { mkdirs() }
        File(dir, "a.jpg").writeBytes(ByteArray(2048) { (it % 251).toByte() })
        File(dir, "b.jpg").writeBytes(ByteArray(1024) { (it % 97).toByte() })

        val srv = LinkShareServer(port)
        assertTrue("服务应答启动", srv.start())
        try {
            // 1. ping
            assertTrue(get("/ping").text.contains("\"ok\":true"))

            // 2. 无码文件直链
            val plain = srv.create(f, "", 24 * 3600_000L)
            val entry = get("/s/${plain.token}")
            assertEquals(200, entry.code)
            // 文件直链的入口本身就是文件内容（点开即下载）
            assertArrayEqualsBytes(data, entry.body)
            val dl = get("/s/${plain.token}/dl")
            assertEquals(200, dl.code)
            assertArrayEqualsBytes(data, dl.body)
            assertTrue("带文件名", dl.h("content-disposition")?.contains("filename") == true)

            // 3. Range
            val part = get("/s/${plain.token}/dl", range = "bytes=2-5")
            assertEquals(206, part.code)
            assertEquals(4, part.body.size)

            // 4. 提取码
            val locked = srv.create(f, "1234", 3600_000L)
            val needCode = get("/s/${locked.token}/dl")
            assertEquals(200, needCode.code)
            assertTrue(needCode.text.contains("提取码"))
            assertEquals(403, post("/s/${locked.token}", "code=9999").code)
            val ok = post("/s/${locked.token}", "code=1234")
            assertEquals(303, ok.code)
            val setCookie = ok.h("set-cookie")
            assertTrue("种了 cookie", setCookie != null && setCookie.contains("lbx_"))
            val cookie = setCookie!!.substringBefore(';')
            assertArrayEqualsBytes(data, get("/s/${locked.token}/dl", cookie = cookie).body)

            // 5. 关掉局域网这一路 → 本机 127.0.0.1 应被 403
            plain.openLan = false
            assertEquals(403, get("/s/${plain.token}").code)
            plain.openLan = true

            // 6. 关闭任务
            plain.enabled = false
            assertEquals(403, get("/s/${plain.token}").code)
            plain.enabled = true

            // 7. 过期
            plain.expireAt = System.currentTimeMillis() - 1000
            assertEquals(410, get("/s/${plain.token}").code)
            plain.expireAt = 0

            // 8. 文件夹列表 + 打包下载
            val folder = srv.create(dir, "", 0L)
            val list = get("/s/${folder.token}")
            assertEquals(200, list.code)
            assertTrue(list.text.contains("a.jpg"))
            val zip = get("/s/${folder.token}/z?p=")
            assertEquals(200, zip.code)
            assertTrue("是 zip", zip.body.size > 100 && zip.body[0] == 'P'.code.toByte() && zip.body[1] == 'K'.code.toByte())
            val one = get("/s/${folder.token}/f?p=a.jpg")
            assertEquals(200, one.code)
            assertEquals(2048, one.body.size)
            // 9. 越界路径
            assertEquals(404, get("/s/${folder.token}/f?p=../报告.txt").code)

            // 10. 存档往返
            val saved = srv.list()
            LinkStore.save(saved)
            val back = LinkStore.load()
            assertEquals(saved.size, back.size)
            assertEquals(saved[0].token, back[0].token)
            assertEquals(saved[0].code, back[0].code)

            // 11. 下载记录：文件与打包各留痕，带 IP / 通道 / UA / 字节数
            val recs = srv.downloads(plain)
            assertTrue("有下载记录", recs.size >= 3)
            val newest = recs.first()
            assertEquals("127.0.0.1", newest.ip)
            assertEquals(com.lanbox.link.net.Channel.LAN, newest.channel)
            assertTrue("记了 UA", newest.ua.isNotEmpty())
            assertTrue("分片请求被标记", recs.any { it.partial })
            assertTrue("打包也记了", srv.downloads(folder).any { it.kind == "打包" })
            assertTrue("字节数和文件对得上", recs.any { it.bytes == data.size.toLong() && it.name == "报告.txt" })
            // 落盘 + 重读
            val onDisk = LinkStore.loadDownloads()
            assertTrue("downloads.dat 里有这条直链", onDisk.containsKey(plain.token))
            val srv2 = LinkShareServer(port + 1)
            srv2.loadDls(onDisk)
            assertTrue("重启后记录还在", srv2.downloads(plain).isNotEmpty())
            // 清空
            srv.clearDownloads(plain)
            assertTrue("清空后没了", srv.downloads(plain).isEmpty())

            // 12. 地址枚举（vm 上有 IPv4；IPv6 可能没有）
            val urls = srv.linksOf(plain, includeLocals = true)
            assertTrue("至少有局域网地址", urls.any { it.channel.name == "LAN" })

            // 13. 可达性探测：经该地址真发一次 HTTP /ping，200 算可达；没人听的端口算不可达
            val probe = com.lanbox.link.net.Reach.ping("http://127.0.0.1:$port/s/${plain.token}")
            assertTrue("本机 IPv4 地址探测可达", probe.ok)
            val probe6 = com.lanbox.link.net.Reach.ping("http://[::1]:$port/s/${plain.token}")
            assertTrue("IPv6 地址（[::1]）探测可达: " + probe6.note, probe6.ok)
            val dead = com.lanbox.link.net.Reach.ping("http://127.0.0.1:1/s/x", timeoutMs = 800)
            assertTrue("没人听的端口判不可达", !dead.ok)
            assertEquals("http://[::1]:9334/ping", com.lanbox.link.net.Reach.pingUrl("http://[::1]:9334/s/tok"))
            assertEquals(
                "240e:44d:d0a:e2be:e8eb:e8ff:fef2:b8c8",
                com.lanbox.link.net.Reach.hostOf("http://[240e:44d:d0a:e2be:e8eb:e8ff:fef2:b8c8]:9334/s/x")
            )
            assertEquals("127.0.0.1", com.lanbox.link.net.Reach.hostOf("http://127.0.0.1:$port/s/x"))
            // 14. 候选地址枚举：IPv4 / IPv6 / 局域网都在，出口标记最多一条
            val rows = srv.allUrls(plain)
            assertTrue("有局域网 IPv4 行", rows.any { it.channel.name == "LAN" })
            assertTrue("有公网 IPv4 行（vm 有 IPv4 出口）", rows.any { it.channel.name == "V4" })
            assertTrue("出口标记最多一条", rows.count { it.tag.endsWith("出口") } <= 1)
            assertTrue("每条都是能直接点的 http 链接", rows.all { it.url.startsWith("http://") && it.url.contains("/s/${plain.token}") })
            // 每一行都能用 Reach 探测；/ping 探测不受令牌影响
            assertTrue("局域网行探测可达", com.lanbox.link.net.Reach.ping(rows.first { it.channel.name == "LAN" }.url).ok)
        } finally {
            srv.stop()
        }
    }

    private fun assertArrayEqualsBytes(a: ByteArray, b: ByteArray) {
        assertEquals("长度 ${a.size} vs ${b.size}", a.size, b.size)
        for (i in a.indices) if (a[i] != b[i]) throw AssertionError("第 $i 字节不同")
    }
}
