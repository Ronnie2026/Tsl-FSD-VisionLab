package com.tsl.fsd.visionlab.gateway

import android.content.Context
import android.os.Build
import android.speech.tts.TextToSpeech
import com.tsl.fsd.visionlab.engine.VisionBackendMode
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.DispatchLogEntry
import com.tsl.fsd.visionlab.model.GatewayConfig
import com.tsl.fsd.visionlab.model.GeoState
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.model.NavigationCommandEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class CommandDispatcher(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val seqCounter = AtomicLong(1000L)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(800, TimeUnit.MILLISECONDS)
        .writeTimeout(800, TimeUnit.MILLISECONDS)
        .readTimeout(800, TimeUnit.MILLISECONDS)
        .build()

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<GatewayConfig> = _config.asStateFlow()

    private val _logs = MutableStateFlow<List<DispatchLogEntry>>(emptyList())
    val logs: StateFlow<List<DispatchLogEntry>> = _logs.asStateFlow()

    private val _lastEsp32Hex = MutableStateFlow("等待指令帧...")
    val lastEsp32Hex: StateFlow<String> = _lastEsp32Hex.asStateFlow()

    private val _wsState = MutableStateFlow("未连接")
    val wsState: StateFlow<String> = _wsState.asStateFlow()

    private var webSocket: WebSocket? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
    }

    fun updateConfig(transform: (GatewayConfig) -> GatewayConfig) {
        val next = transform(_config.value)
        _config.value = next
        saveConfig(next)
    }

    private fun loadConfig(): GatewayConfig {
        val defaults = GatewayConfig()
        return GatewayConfig(
            externalDispatchEnabled = prefs.getBoolean("external_dispatch", defaults.externalDispatchEnabled),
            dryRun = prefs.getBoolean("dry_run", defaults.dryRun),
            ttsEnabled = prefs.getBoolean("tts_enabled", defaults.ttsEnabled),
            gpsFenceActivationVoiceEnabled = prefs.getBoolean("voice_gps", defaults.gpsFenceActivationVoiceEnabled),
            garageInheritActivationVoiceEnabled = prefs.getBoolean("voice_garage", defaults.garageInheritActivationVoiceEnabled),
            visualActivationVoiceEnabled = prefs.getBoolean("voice_visual", defaults.visualActivationVoiceEnabled),
            indoorBeaconActivationVoiceEnabled = prefs.getBoolean("voice_beacon", defaults.indoorBeaconActivationVoiceEnabled),
            webhookEnabled = prefs.getBoolean("webhook_enabled", defaults.webhookEnabled),
            webhookUrl = prefs.getString("webhook_url", defaults.webhookUrl) ?: defaults.webhookUrl,
            webSocketEnabled = prefs.getBoolean("ws_enabled", defaults.webSocketEnabled),
            webSocketUrl = prefs.getString("ws_url", defaults.webSocketUrl) ?: defaults.webSocketUrl,
            esp32PreviewEnabled = prefs.getBoolean("esp32_preview", defaults.esp32PreviewEnabled),
            visionBackendMode = VisionBackendMode.fromWireName(
                prefs.getString("vision_backend_mode", defaults.visionBackendMode.wireName)
            ),
            adaptiveLowLightEnabled = prefs.getBoolean("adaptive_low_light", defaults.adaptiveLowLightEnabled),
            nnapiEnabled = prefs.getBoolean("nnapi_enabled", defaults.nnapiEnabled),
            yoloAssistEnabled = prefs.getBoolean("yolo_assist_enabled", defaults.yoloAssistEnabled),
            yoloTt100kEnabled = prefs.getBoolean("yolo_tt100k_enabled", defaults.yoloTt100kEnabled)
        )
    }

    private fun saveConfig(cfg: GatewayConfig) {
        prefs.edit()
            .putBoolean("external_dispatch", cfg.externalDispatchEnabled)
            .putBoolean("dry_run", cfg.dryRun)
            .putBoolean("tts_enabled", cfg.ttsEnabled)
            .putBoolean("voice_gps", cfg.gpsFenceActivationVoiceEnabled)
            .putBoolean("voice_garage", cfg.garageInheritActivationVoiceEnabled)
            .putBoolean("voice_visual", cfg.visualActivationVoiceEnabled)
            .putBoolean("voice_beacon", cfg.indoorBeaconActivationVoiceEnabled)
            .putBoolean("webhook_enabled", cfg.webhookEnabled)
            .putString("webhook_url", cfg.webhookUrl)
            .putBoolean("ws_enabled", cfg.webSocketEnabled)
            .putString("ws_url", cfg.webSocketUrl)
            .putBoolean("esp32_preview", cfg.esp32PreviewEnabled)
            .putString("vision_backend_mode", cfg.visionBackendMode.wireName)
            .putBoolean("adaptive_low_light", cfg.adaptiveLowLightEnabled)
            .putBoolean("nnapi_enabled", cfg.nnapiEnabled)
            .putBoolean("yolo_assist_enabled", cfg.yoloAssistEnabled)
            .putBoolean("yolo_tt100k_enabled", cfg.yoloTt100kEnabled)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "tsl_fsd_gateway_cfg"
    }

    fun connectWebSocket() {
        val url = _config.value.webSocketUrl.trim()
        if (url.isEmpty()) {
            _wsState.value = "URL 为空"
            return
        }
        webSocket?.close(1000, "reconnect")
        _wsState.value = "连接中..."
        val req = Request.Builder().url(url).build()
        webSocket = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _wsState.value = "已连接"
                AppLogManager.i("CommandDispatcher", "WebSocket 已连接: $url")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                _wsState.value = "失败: ${t.message ?: "未知错误"}"
                AppLogManager.e("CommandDispatcher", "WebSocket 连接失败: $url", t)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _wsState.value = "已关闭 ($code)"
                AppLogManager.i("CommandDispatcher", "WebSocket 已关闭 ($code): $reason")
            }
        })
    }

    fun disconnectWebSocket() {
        webSocket?.close(1000, "user_disconnect")
        webSocket = null
        _wsState.value = "未连接"
    }

    fun speakActivationNotice(category: String, text: String) {
        val cfg = _config.value
        val seq = seqCounter.incrementAndGet()
        val now = System.currentTimeMillis()
        if (!cfg.ttsEnabled) {
            appendLog(seq, now, "ACTIVATE-TTS", CommandType.NONE, cfg.dryRun, "MUTED", "$category: $text")
            return
        }
        if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "act_$seq")
            appendLog(seq, now, "ACTIVATE-TTS", CommandType.NONE, cfg.dryRun, "OK", "$category -> $text")
        } else {
            appendLog(seq, now, "ACTIVATE-TTS", CommandType.NONE, cfg.dryRun, "SKIP", "TTS 引擎未就绪 ($text)")
        }
    }

    fun verifyVoiceCommand(cmd: CommandType): NavigationCommandEvent {
        val cfg = _config.value
        val seq = seqCounter.incrementAndGet()
        val now = System.currentTimeMillis()
        val event = NavigationCommandEvent(
            seq = seq,
            timestampMs = now,
            routeId = "voice_verify",
            routeVersion = "v1.0-verify",
            approach = "manual_verify",
            lens = LensType.LENS_1X,
            command = cmd,
            confidence = 1.0,
            matchedFrames = 1,
            leadTimeMs = 0,
            dryRun = true,
            geoState = GeoState.IN_FENCE,
            landmarkId = "verify_${cmd.shortCode}",
            latencyMs = 1.0,
            sourceDevice = "android-${Build.MODEL.replace(" ", "_")}"
        )

        if (cfg.ttsEnabled) {
            if (ttsReady) {
                tts?.speak(cmd.verifySpeechText, TextToSpeech.QUEUE_FLUSH, null, "verify_$seq")
                appendLog(seq, now, "TTS-VERIFY", cmd, true, "OK", "${cmd.shortCode} -> ${cmd.verifySpeechText}")
            } else {
                appendLog(seq, now, "TTS-VERIFY", cmd, true, "SKIP", "TTS 引擎未就绪 (${cmd.shortCode})")
            }
        }

        if (cfg.esp32PreviewEnabled) {
            val frame = Esp32BridgeCodec.encodeCommandFrame(event)
            val hex = Esp32BridgeCodec.toHexString(frame)
            _lastEsp32Hex.value = hex
            appendLog(seq, now, "ESP32-13B", cmd, true, "VOICE_VERIFY_ONLY", hex)
        }
        return event
    }

    fun dispatch(
        command: CommandType,
        routeId: String,
        routeVersion: String,
        approach: String,
        lens: LensType,
        confidence: Double,
        matchedFrames: Int,
        leadTimeMs: Int,
        geoState: GeoState? = null,
        landmarkId: String? = null,
        latencyMs: Double? = null
    ): NavigationCommandEvent {
        val cfg = _config.value
        val seq = seqCounter.incrementAndGet()
        val now = System.currentTimeMillis()
        val event = NavigationCommandEvent(
            seq = seq,
            timestampMs = now,
            routeId = routeId,
            routeVersion = routeVersion,
            approach = approach,
            lens = lens,
            command = command,
            confidence = confidence,
            matchedFrames = matchedFrames,
            leadTimeMs = leadTimeMs,
            dryRun = cfg.dryRun,
            geoState = geoState,
            landmarkId = landmarkId,
            latencyMs = latencyMs,
            sourceDevice = "android-${Build.MODEL.replace(" ", "_")}"
        )

        // 1. LocalVoiceHudSink
        if (cfg.ttsEnabled && command.ttsText.isNotEmpty()) {
            if (ttsReady) {
                tts?.speak(command.ttsText, TextToSpeech.QUEUE_FLUSH, null, "cmd_$seq")
                appendLog(seq, now, "TTS", command, cfg.dryRun, "OK", command.ttsText)
            } else {
                appendLog(seq, now, "TTS", command, cfg.dryRun, "SKIP", "TTS 引擎未就绪")
            }
        }

        // 2. Esp32PreviewSink (13-byte binary frame preview)
        if (cfg.esp32PreviewEnabled) {
            val frame = Esp32BridgeCodec.encodeCommandFrame(event)
            val hex = Esp32BridgeCodec.toHexString(frame)
            _lastEsp32Hex.value = hex
            val status = when {
                !cfg.externalDispatchEnabled -> "VOICE_VERIFY_ONLY"
                cfg.dryRun -> "DRY_RUN_ONLY"
                else -> "FRAME_READY"
            }
            appendLog(seq, now, "ESP32-13B", command, cfg.dryRun, status, hex)
        }

        // 语音验证阶段：阻断外部 HTTP / WebSocket / BLE 下发
        if (!cfg.externalDispatchEnabled) {
            if (cfg.webhookEnabled || cfg.webSocketEnabled) {
                appendLog(
                    seq,
                    now,
                    "GATE",
                    command,
                    cfg.dryRun,
                    "VOICE_VERIFY_ONLY",
                    "当前处于语音验证阶段，已阻断外部通信下发"
                )
            }
            return event
        }

        // 3. HttpWebhookSink
        if (cfg.webhookEnabled && cfg.webhookUrl.isNotBlank()) {
            val jsonPayload = event.toJsonString()
            val url = cfg.webhookUrl.trim()
            scope.launch {
                runCatching {
                    val body = jsonPayload.toRequestBody("application/json; charset=utf-8".toMediaType())
                    val req = Request.Builder().url(url).post(body).build()
                    httpClient.newCall(req).execute().use { resp ->
                        appendLog(
                            seq,
                            System.currentTimeMillis(),
                            "HTTP",
                            command,
                            cfg.dryRun,
                            if (resp.isSuccessful) "HTTP ${resp.code}" else "ERR ${resp.code}",
                            url
                        )
                    }
                }.onFailure { err ->
                    AppLogManager.e("CommandDispatcher", "Webhook 请求失败 ($url)", err)
                    appendLog(
                        seq,
                        System.currentTimeMillis(),
                        "HTTP",
                        command,
                        cfg.dryRun,
                        "FAIL",
                        err.message ?: "请求失败"
                    )
                }
            }
        }

        // 4. WebSocketSink
        if (cfg.webSocketEnabled) {
            val sent = webSocket?.send(event.toJsonString()) ?: false
            appendLog(
                seq,
                now,
                "WebSocket",
                command,
                cfg.dryRun,
                if (sent) "SENT" else "NOT_CONNECTED",
                _wsState.value
            )
        }

        return event
    }

    private fun appendLog(
        seq: Long,
        ts: Long,
        channel: String,
        cmd: CommandType,
        dryRun: Boolean,
        status: String,
        detail: String
    ) {
        val entry = DispatchLogEntry(seq, ts, channel, cmd, dryRun, status, detail)
        _logs.value = (listOf(entry) + _logs.value).take(40)
    }

    fun release() {
        disconnectWebSocket()
        tts?.stop()
        tts?.shutdown()
    }
}
