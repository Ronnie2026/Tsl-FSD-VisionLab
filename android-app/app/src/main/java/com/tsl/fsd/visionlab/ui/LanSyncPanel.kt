package com.tsl.fsd.visionlab.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.ui.theme.*
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.net.Proxy
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private suspend fun syncToPc(context: Context, container: AppContainer, pair: String): String {
    val host = pair.substringBefore('#')
    val key = Base64.getUrlDecoder().decode(pair.substringAfter('#'))
    val ip = host.substringBefore(':').split('.').map { it.toInt() }
    require(key.size == 32 && ip.size == 4 && ip.all { it in 0..255 } &&
        (ip[0] == 10 || ip[0] == 192 && ip[1] == 168 || ip[0] == 172 && ip[1] in 16..31))
    require(host == ip.joinToString(".") + ":8787")
    val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        updateAAD("visionlab-sync-v1".toByteArray())
    }
    val file = File.createTempFile("vl-sync", ".bin", context.cacheDir)
    try {
        file.outputStream().use {
            it.write(nonce)
            container.journal.export(CipherOutputStream(it, cipher), container.currentCatalog())
        }
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val client = OkHttpClient.Builder().apply {
            @Suppress("DEPRECATION")
            manager.allNetworks.firstOrNull {
                manager.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }?.let { socketFactory(it.socketFactory) }
        }.proxy(Proxy.NO_PROXY).followRedirects(false).callTimeout(60, TimeUnit.SECONDS).build()
        val req = Request.Builder().url("http://$host/api/sync").post(file.asRequestBody()).build()
        client.newCall(req).execute().use { response ->
            if (response.code == 422) error("请先开启诊断日志并完成一次识别")
            if (response.code == 403) error("配对失效，请重新连接电脑配对")
            val body = checkNotNull(response.body)
            check(response.isSuccessful && body.contentLength() in 1..256)
            val reply = body.string()
            val id = reply.substringBefore('.')
            val mac = Mac.getInstance("HmacSHA256").apply {
                init(SecretKeySpec(key, "HmacSHA256"))
                update(nonce)
            }
            check(id.matches(Regex("[a-f0-9]{48}")) && MessageDigest.isEqual(
                mac.doFinal(id.toByteArray()), Base64.getUrlDecoder().decode(reply.substringAfter('.'))))
            return "http://$host/r/$id"
        }
    } finally {
        file.delete()
    }
}

@Composable
internal fun LanSyncPanel(container: AppContainer) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pair = remember { runCatching { File(ctx.noBackupFilesDir, "lan-pair").readText().trim() }.getOrDefault("") }
    val last = remember { File(ctx.noBackupFilesDir, "lan-last") }
    var link by remember { mutableStateOf(runCatching { last.readText() }.getOrNull()
        ?.takeIf { it.startsWith("http://${pair.substringBefore('#')}/r/") }) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    if (pair.isBlank()) {
        Text("电脑智能分析 · 请先通过 USB 配对", color = TextSecondary, fontSize = 12.sp)
        return
    }
    Text("电脑智能分析 · ${pair.substringBefore('#')} · 仅手动同步", color = TextSecondary, fontSize = 12.sp)
    Row {
        Button(enabled = !busy, onClick = {
            busy = true
            note = ""
            scope.launch {
                try {
                    link = withContext(Dispatchers.IO) {
                        syncToPc(ctx, container, pair).also { last.writeText(it) }
                    }
                    note = "同步成功，已生成报告"
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    note = e.message?.takeIf { it.startsWith("请先开启") || it.startsWith("配对失效") }
                        ?: "同步失败，请检查同一 Wi-Fi 和电脑服务后重试"
                } finally {
                    busy = false
                }
            }
        }) { Text(if (busy) "同步中…" else "同步到电脑") }
        link?.let { url ->
            TextButton(onClick = {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    .onFailure { note = "请复制链接到浏览器打开" }
            }) { Text("上次报告") }
            TextButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("VisionLab", url))
                Toast.makeText(ctx, "已复制局域网链接", Toast.LENGTH_SHORT).show()
            }) { Text("复制链接") }
        }
    }
    if (note.isNotBlank()) Text(note, color = TextPrimary, fontSize = 13.sp)
}
