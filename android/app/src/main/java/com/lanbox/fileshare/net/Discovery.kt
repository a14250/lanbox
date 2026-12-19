package com.lanbox.fileshare.net

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * 局域网自动发现：共享开启后每 3 秒广播一次自己，客户端监听同一端口即可列出「附近设备」。
 * 报文很短：LANBOX1|名称|FTP端口|网页端口|加密标记
 */
object Discovery {

    const val PORT = 45871
    private const val MAGIC = "LANBOX1"

    data class Peer(
        val name: String,
        val host: String,
        val port: Int,
        val webPort: Int,
        val tls: Boolean,
        val seenAt: Long
    )

    /** 发现的设备，key 为 host */
    val peers = ConcurrentHashMap<String, Peer>()

    private var beacon: Thread? = null
    private var listener: Thread? = null
    private var beaconSocket: DatagramSocket? = null
    private var listenSocket: DatagramSocket? = null

    /** 本机当前 IPv4 地址（优先 192.168 / 10. / 172.16-31） */
    fun localIp(): String {
        val all = runCatching {
            Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { it.isUp && !it.isLoopback }
                .flatMap { nif -> Collections.list(nif.inetAddresses) }
                .filterIsInstance<java.net.Inet4Address>()
                .filter { !it.isLoopbackAddress }
                .map { it.hostAddress ?: "" }
        }.getOrDefault(emptyList())
        return all.firstOrNull { it.startsWith("192.168.") }
            ?: all.firstOrNull { it.startsWith("10.") }
            ?: all.firstOrNull { a -> a.startsWith("172.") && a.split('.').getOrNull(1)?.toIntOrNull() in 16..31 }
            ?: all.firstOrNull()
            ?: "127.0.0.1"
    }

    fun broadcastAddresses(): List<InetAddress> {
        val list = mutableListOf<InetAddress>()
        runCatching {
            Collections.list(NetworkInterface.getNetworkInterfaces())
                .filter { it.isUp && !it.isLoopback }
                .forEach { nif ->
                    nif.interfaceAddresses.forEach { ia ->
                        ia.broadcast?.let { list.add(it) }
                    }
                }
        }
        runCatching { list.add(InetAddress.getByName("255.255.255.255")) }
        return list.distinct()
    }

    /** 开始广播自己（共享开 → 开，共享关 → 关） */
    fun startBeacon(name: String, ftpPort: Int, webPort: Int, tls: Boolean) {
        stopBeacon()
        val socket = runCatching {
            DatagramSocket().apply { broadcast = true }
        }.getOrNull() ?: return
        beaconSocket = socket
        val payload = "$MAGIC|$name|$ftpPort|$webPort|${if (tls) 1 else 0}".toByteArray(Charsets.UTF_8)
        beacon = thread(isDaemon = true, name = "lanbox-beacon") {
            while (beaconSocket === socket && !socket.isClosed) {
                broadcastAddresses().forEach { addr ->
                    runCatching {
                        socket.send(DatagramPacket(payload, payload.size, addr, PORT))
                    }
                }
                runCatching { Thread.sleep(3000) }
            }
        }
    }

    fun stopBeacon() {
        runCatching { beaconSocket?.close() }
        beaconSocket = null
        beacon = null
    }

    /** 开始监听，结果写进 peers */
    fun startListen() {
        if (listenSocket != null) return
        val socket = runCatching {
            DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(PORT))
            }
        }.getOrNull() ?: return
        listenSocket = socket
        listener = thread(isDaemon = true, name = "lanbox-discovery") {
            val buf = ByteArray(512)
            while (listenSocket === socket && !socket.isClosed) {
                val packet = DatagramPacket(buf, buf.size)
                val ok = runCatching { socket.receive(packet); true }.getOrDefault(false)
                if (!ok) break
                runCatching {
                    val text = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    val parts = text.split('|')
                    if (parts.size >= 5 && parts[0] == MAGIC) {
                        val host = packet.address.hostAddress ?: return@runCatching
                        peers[host] = Peer(
                            name = parts[1].ifBlank { host },
                            host = host,
                            port = parts[2].toIntOrNull() ?: 2121,
                            webPort = parts[3].toIntOrNull() ?: 8080,
                            tls = parts[4] == "1",
                            seenAt = System.currentTimeMillis()
                        )
                    }
                }
            }
        }
    }

    fun stopListen() {
        runCatching { listenSocket?.close() }
        listenSocket = null
        listener = null
        peers.clear()
    }

    /** 本机所有在用 IPv4，用来把「自己」从发现结果里排掉 */
    fun localIps(): Set<String> = runCatching {
        Collections.list(NetworkInterface.getNetworkInterfaces())
            .filter { it.isUp }
            .flatMap { nif -> Collections.list(nif.inetAddresses) }
            .filterIsInstance<java.net.Inet4Address>()
            .mapNotNull { it.hostAddress }
            .toSet()
    }.getOrDefault(emptySet())

    /** 手动扫描：清空旧结果，听 [millis] 毫秒广播，只返回别人（不含本机） */
    fun scanOnce(millis: Long = 4000): List<Peer> {
        peers.clear()
        startListen()
        Thread.sleep(millis)
        val mine = localIps()
        val now = System.currentTimeMillis()
        val list = peers.values
            .filter { it.host !in mine && now - it.seenAt < millis + 2000 }
            .sortedBy { it.name }
        peers.keys.retainAll(list.map { it.host }.toSet())
        return list
    }

    /** 最近的设备（15 秒内有广播），按名称排序 */
    fun freshPeers(): List<Peer> {
        val now = System.currentTimeMillis()
        peers.entries.removeIf { now - it.value.seenAt > 15000 }
        return peers.values.sortedBy { it.name }
    }
}
