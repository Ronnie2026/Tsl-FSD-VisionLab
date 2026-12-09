package com.tsl.fsd.visionlab.gateway

import kotlinx.coroutines.Dispatchers
import com.tsl.fsd.visionlab.logging.AppLogManager
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.TimeUnit

data class DiscoveredPcServer(
    val appName: String,
    val lanIp: String,
    val port: Int,
    val subnet: String,
    val latestCount: Int,
    val labelsUrl: String,
    val sameLan: Boolean
) {
    val baseUrl: String get() = "http://$lanIp:$port"
}

data class QrSyncTarget(
    val baseUrl: String,
    val labelsUrl: String,
    val host: String,
    val port: Int
)

data class LanCheckResult(
    val reachable: Boolean,
    val sameLan: Boolean,
    val phoneIp: String?,
    val pcHost: String,
    val latencyMs: Long,
    val latestCount: Int,
    val labelsUrl: String,
    val message: String
)

object PcLanSyncClient {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(2000, TimeUnit.MILLISECONDS)
        .readTimeout(3000, TimeUnit.MILLISECONDS)
        .build()

    fun getLocalWifiIpv4(): String? {
        val candidates = mutableListOf<Pair<Int, String>>()
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (iface in ifaces) {
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        val priority = when {
                            name.startsWith("wlan") || name.startsWith("en") -> 3
                            ip.startsWith("192.168.") || ip.startsWith("10.") -> 2
                            else -> 1
                        }
                        candidates += priority to ip
                    }
                }
            }
        }
        return candidates.maxByOrNull { it.first }?.second
    }

    fun isSameLanSubnet(phoneIp: String?, pcHost: String): Boolean {
        if (phoneIp.isNullOrBlank() || pcHost.isBlank()) return false
        val pParts = phoneIp.trim().split(".")
        val cParts = pcHost.trim().split(".")
        if (pParts.size != 4 || cParts.size != 4) return false
        val p0 = pParts[0].toIntOrNull() ?: return false
        val p1 = pParts[1].toIntOrNull() ?: return false
        val c0 = cParts[0].toIntOrNull() ?: return false
        val c1 = cParts[1].toIntOrNull() ?: return false
        return when {
            p0 == 192 && p1 == 168 -> p0 == c0 && p1 == c1 && pParts[2] == cParts[2]
            p0 == 10 || (p0 == 172 && p1 in 16..31) -> p0 == c0 && p1 == c1
            else -> pParts[0] == cParts[0] && pParts[1] == cParts[1] && pParts[2] == cParts[2]
        }
    }

    fun parseQrSyncTarget(rawText: String): QrSyncTarget? {
        val text = rawText.trim()
        if (text.isEmpty()) return null
        val normalized = if (text.startsWith("http://") || text.startsWith("https://")) text else "http://$text"
        return runCatching {
            val uri = URI(normalized)
            val host = uri.host ?: return null
            val port = if (uri.port > 0) uri.port else 8765
            val scheme = uri.scheme ?: "http"
            val baseUrl = "$scheme://$host:$port"
            val path = uri.path.orEmpty()
            val labelsUrl = if (path.isNotBlank() && path != "/") "$baseUrl$path" else "$baseUrl/api/latest-labels"
            QrSyncTarget(baseUrl = baseUrl, labelsUrl = labelsUrl, host = host, port = port)
        }.getOrNull()
    }

    suspend fun discoverPcOnLan(udpPort: Int = 8766, timeoutMs: Int = 1800): List<DiscoveredPcServer> =
        withContext(Dispatchers.IO) {
            val phoneIp = getLocalWifiIpv4()
            val found = linkedMapOf<String, DiscoveredPcServer>()
            val socket = DatagramSocket()
            try {
                socket.broadcast = true
                socket.soTimeout = 450
                val payload = "TSL_DISCOVER_PC".toByteArray(Charsets.UTF_8)

                // 同时向全局广播与当前 /24 子网广播发送，提高部分路由器兼容性
                val targets = mutableListOf(InetAddress.getByName("255.255.255.255"))
                if (phoneIp != null) {
                    val parts = phoneIp.split(".")
                    if (parts.size == 4) {
                        runCatching {
                            targets += InetAddress.getByName("${parts[0]}.${parts[1]}.${parts[2]}.255")
                        }
                    }
                }
                targets.distinctBy { it.hostAddress }.forEach { addr ->
                    runCatching {
                        socket.send(DatagramPacket(payload, payload.size, addr, udpPort))
                    }
                }

                val deadline = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(pkt)
                        val jsonStr = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        val obj = JSONObject(jsonStr)
                        val ip = obj.optString("lan_ip", pkt.address.hostAddress ?: "")
                        val port = obj.optInt("port", 8765)
                        val key = "$ip:$port"
                        found[key] = DiscoveredPcServer(
                            appName = obj.optString("app", "Tsl-FSD-VisionLab-PC"),
                            lanIp = ip,
                            port = port,
                            subnet = obj.optString("subnet", ""),
                            latestCount = obj.optInt("latest_count", 0),
                            labelsUrl = obj.optString("labels_url", "http://$ip:$port/api/latest-labels"),
                            sameLan = isSameLanSubnet(phoneIp, ip)
                        )
                    } catch (_: SocketTimeoutException) {
                        // continue until deadline
                    }
                }
            } catch (_: Throwable) {
                // ignore socket errors
            } finally {
                runCatching { socket.close() }
            }
            found.values.toList()
        }

    suspend fun checkPcConnection(rawInput: String): LanCheckResult = withContext(Dispatchers.IO) {
        val phoneIp = getLocalWifiIpv4()
        val target = parseQrSyncTarget(rawInput)
            ?: return@withContext LanCheckResult(
                reachable = false,
                sameLan = false,
                phoneIp = phoneIp,
                pcHost = rawInput,
                latencyMs = -1L,
                latestCount = 0,
                labelsUrl = rawInput,
                message = "地址格式无效（示例: 192.168.1.10:8765）"
            )

        val sameLan = isSameLanSubnet(phoneIp, target.host)
        val t0 = System.currentTimeMillis()
        val infoUrl = "${target.baseUrl}/api/info"
        runCatching {
            val req = Request.Builder().url(infoUrl).get().build()
            httpClient.newCall(req).execute().use { resp ->
                val latency = System.currentTimeMillis() - t0
                if (!resp.isSuccessful) {
                    return@use LanCheckResult(
                        reachable = false,
                        sameLan = sameLan,
                        phoneIp = phoneIp,
                        pcHost = target.host,
                        latencyMs = latency,
                        latestCount = 0,
                        labelsUrl = target.labelsUrl,
                        message = "HTTP ${resp.code} 无法访问工作台"
                    )
                }
                val body = resp.body?.string().orEmpty()
                val obj = JSONObject(body)
                val count = obj.optInt("latest_count", 0)
                val labelsUrl = obj.optString("labels_url", target.labelsUrl)
                val lanStatus = if (sameLan) "同局域网(${phoneIp})" else "跨网段(手机 ${phoneIp ?: "未知"})"
                LanCheckResult(
                    reachable = true,
                    sameLan = sameLan,
                    phoneIp = phoneIp,
                    pcHost = target.host,
                    latencyMs = latency,
                    latestCount = count,
                    labelsUrl = labelsUrl,
                    message = "连通正常 (${latency}ms) · $lanStatus · PC 已发布 $count 条"
                )
            }
        }.getOrElse { err ->
            AppLogManager.w("PcLanSyncClient", "PC 局域网检测失败 (${target.baseUrl}): ${err.message}", err)
            LanCheckResult(
                reachable = false,
                sameLan = sameLan,
                phoneIp = phoneIp,
                pcHost = target.host,
                latencyMs = -1L,
                latestCount = 0,
                labelsUrl = target.labelsUrl,
                message = if (!sameLan) {
                    "不在同一局域网或无法连接（手机IP: ${phoneIp ?: "未连Wi-Fi"} -> PC: ${target.host}）"
                } else {
                    "同网段连接超时，请确认 PC 已运行 server.py (${err.message})"
                }
            )
        }
    }

    suspend fun fetchLatestLabels(labelsUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(labelsUrl).get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code}")
                }
                resp.body?.string() ?: error("空响应")
            }
        }.onSuccess {
            AppLogManager.i("PcLanSyncClient", "从 PC 端拉取预标注成功: $labelsUrl (${it.length} chars)")
        }.onFailure { err ->
            AppLogManager.e("PcLanSyncClient", "从 PC 端拉取预标注失败: $labelsUrl", err)
        }
    }
}
