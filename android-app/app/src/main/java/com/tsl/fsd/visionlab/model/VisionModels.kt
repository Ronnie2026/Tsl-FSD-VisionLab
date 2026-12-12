package com.tsl.fsd.visionlab.model

import com.tsl.fsd.visionlab.engine.VisionBackendMode
import org.json.JSONArray
import org.json.JSONObject

enum class CommandType(
    val wireName: String,
    val shortCode: String,
    val labelZh: String,
    val ttsText: String,
    val verifySpeechText: String
) {
    LEFT_TURN("LEFT_TURN", "L", "左转", "左转", "左转指令"),
    RIGHT_TURN("RIGHT_TURN", "R", "右转", "右转", "右转指令"),
    STRAIGHT("STRAIGHT", "S", "直行", "直行", "直行指令"),
    CANCEL("CANCEL", "C", "取消", "已取消", "取消指令"),
    NONE("NONE", "N", "不提示", "", "无动作静默");

    companion object {
        fun fromLabelZh(label: String): CommandType = when (label.trim()) {
            "左转" -> LEFT_TURN
            "右转" -> RIGHT_TURN
            "直行" -> STRAIGHT
            "取消" -> CANCEL
            else -> NONE
        }
    }
}

/**
 * 录制阶段口述语音备注（自动识别）：记录视频时间点 + 备注文本 + 建议转向指令，
 * 回放标定时作为语音书签一键跳转，长视频无需逐帧回看。
 */
data class VoiceMemoEntry(
    val videoSeconds: Double,
    val text: String,
    val suggestedCommand: String = CommandType.NONE.wireName
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("video_seconds", videoSeconds)
        put("text", text)
        put("suggested_command", suggestedCommand)
    }

    companion object {
        fun fromJson(obj: JSONObject): VoiceMemoEntry = VoiceMemoEntry(
            videoSeconds = obj.optDouble("video_seconds", 0.0),
            text = obj.optString("text"),
            suggestedCommand = obj.optString("suggested_command", CommandType.NONE.wireName)
        )

        fun toJsonArray(memos: List<VoiceMemoEntry>): JSONArray = JSONArray().apply {
            memos.forEach { put(it.toJsonObject()) }
        }

        fun parseArray(jsonText: String): List<VoiceMemoEntry> = runCatching {
            val arr = JSONArray(jsonText)
            (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }
}

enum class GeoState(val wireName: String, val labelZh: String) {
    OUT_OF_FENCE("OUT_OF_FENCE", "围栏外"),
    IN_FENCE("IN_FENCE", "已进入围栏"),
    GARAGE_INHERITED("GARAGE_INHERITED", "地库失锁继承中"),
    INDOOR_BEACON_FENCE("INDOOR_BEACON_FENCE", "室内信标围栏已激活"),
    GPS_LOST_UNVERIFIED("GPS_LOST_UNVERIFIED", "GPS 不可用且未确认入口")
}

enum class BeaconType {
    WIFI,
    BLE
}

data class ScannedSignal(
    val id: String,       // Wi-Fi BSSID 或 BLE MAC（大写规范化）
    val name: String,     // Wi-Fi SSID 或 BLE 设备名
    val rssiDbm: Int,
    val type: BeaconType,
    val lastSeenMs: Long
)

data class IndoorBeaconFence(
    val wifiBssids: Set<String> = emptySet(),
    val bleAddresses: Set<String> = emptySet(),
    val minRssiDbm: Int = -88
) {
    fun isEmpty(): Boolean = wifiBssids.isEmpty() && bleAddresses.isEmpty()
    fun totalCount(): Int = wifiBssids.size + bleAddresses.size
}

enum class LensType(val wireName: String, val zoomRatio: Float) {
    LENS_1X("1x", 1.0f),
    LENS_0_5X("0.5x", 0.5f);

    companion object {
        fun fromWireName(value: String): LensType =
            if (value == "0.5x") LENS_0_5X else LENS_1X
    }
}

data class NavigationCommandEvent(
    val protocolVersion: String = "1.0",
    val seq: Long,
    val timestampMs: Long,
    val routeId: String,
    val routeVersion: String,
    val approach: String,
    val lens: LensType,
    val command: CommandType,
    val confidence: Double,
    val matchedFrames: Int,
    val leadTimeMs: Int,
    val dryRun: Boolean = true,
    val geoState: GeoState? = null,
    val landmarkId: String? = null,
    val latencyMs: Double? = null,
    val sourceDevice: String? = null
) {
    fun toJsonObject(): JSONObject {
        val obj = JSONObject()
        obj.put("protocol_version", protocolVersion)
        obj.put("seq", seq)
        obj.put("timestamp_ms", timestampMs)
        obj.put("route_id", routeId)
        obj.put("route_version", routeVersion)
        obj.put("approach", approach)
        obj.put("lens", lens.wireName)
        obj.put("command", command.wireName)
        obj.put("command_code", command.shortCode)
        obj.put("confidence", confidence.coerceIn(0.0, 1.0))
        obj.put("matched_frames", matchedFrames.coerceAtLeast(0))
        obj.put("lead_time_ms", leadTimeMs.coerceAtLeast(0))
        obj.put("dry_run", dryRun)
        geoState?.let { obj.put("geo_state", it.wireName) }
        landmarkId?.takeIf { it.isNotBlank() }?.let { obj.put("landmark_id", it) }
        latencyMs?.let { obj.put("latency_ms", it) }
        sourceDevice?.takeIf { it.isNotBlank() }?.let { obj.put("source_device", it) }
        return obj
    }

    fun toJsonString(indentSpaces: Int = 0): String =
        if (indentSpaces > 0) toJsonObject().toString(indentSpaces) else toJsonObject().toString()
}

data class GeoFence(
    val centerLat: Double,
    val centerLon: Double,
    val radiusMeters: Double = 150.0
)

data class LandmarkSpec(
    val id: String,
    val sequenceIndex: Int,
    val signature: ByteArray,
    val isTriggerPoint: Boolean = false,
    val triggerCommand: CommandType = CommandType.NONE,
    val leadTimeMs: Int = 2500
)

data class RouteDefinition(
    val routeId: String,
    val displayName: String,
    val routeVersion: String,
    val state: String, // "verified" or "candidate"
    val approach: String,
    val verifiedLenses: Set<LensType>,
    val allowGarageInherit: Boolean,
    val garageInheritTimeoutMs: Long = 90_000L,
    val requiredConsecutiveFrames: Int = 2,
    val cooldownMs: Long = 10_000L,
    val fence: GeoFence,
    val landmarks: List<LandmarkSpec>
)

data class LabelEntry(
    val version: Int = 1,
    val sessionId: String,
    val routeId: String,
    val scenario: String,
    val lens: String,
    val approach: String,
    val videoSeconds: Double?,
    val replayStep: Int?,
    val direction: String,
    val command: String,
    val leadTimeMs: Int = 2500,
    val landmarkNote: String = "",
    val state: String = "candidate",
    val videoFingerprint: String? = null
) {
    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("version", version)
        put("session_id", sessionId)
        put("route_id", routeId)
        put("scenario", scenario)
        put("lens", lens)
        put("approach", approach)
        if (videoSeconds != null) put("videoSeconds", videoSeconds) else put("videoSeconds", JSONObject.NULL)
        if (replayStep != null) put("replayStep", replayStep) else put("replayStep", JSONObject.NULL)
        put("direction", direction)
        put("command", command)
        put("lead_time_ms", leadTimeMs)
        put("landmark_note", landmarkNote)
        videoFingerprint?.let { put("video_fingerprint", it) }
        put("state", state)
    }

    companion object {
        fun listToJsonString(entries: List<LabelEntry>): String {
            val arr = JSONArray()
            entries.forEach { arr.put(it.toJsonObject()) }
            return arr.toString(2)
        }

        fun parseFromJsonString(jsonText: String): List<LabelEntry> {
            val trimmed = jsonText.trim()
            if (trimmed.isEmpty()) return emptyList()
            val arr: JSONArray = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val obj = JSONObject(trimmed)
                obj.optJSONArray("labels")
                    ?: obj.optJSONArray("annotations")
                    ?: throw IllegalArgumentException("JSON 中未找到标注数组")
            }

            val result = mutableListOf<LabelEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val direction = o.optString("direction", "").ifBlank { "不提示" }
                val rawCmd = o.optString("command", "")
                val command = if (rawCmd.isNotBlank()) rawCmd else CommandType.fromLabelZh(direction).wireName
                val videoSeconds = if (o.has("videoSeconds") && !o.isNull("videoSeconds")) {
                    o.optDouble("videoSeconds")
                } else {
                    null
                }
                val replayStep = if (o.has("replayStep") && !o.isNull("replayStep")) {
                    o.optInt("replayStep")
                } else {
                    null
                }
                result += LabelEntry(
                    version = o.optInt("version", 1),
                    sessionId = o.optString("session_id", "imported"),
                    routeId = o.optString("route_id", "home_east"),
                    scenario = o.optString("scenario", "road_dataset_import"),
                    lens = o.optString("lens", "1x"),
                    approach = o.optString("approach", "南向北"),
                    videoSeconds = videoSeconds,
                    replayStep = replayStep,
                    direction = direction,
                    command = command,
                    leadTimeMs = o.optInt("lead_time_ms", 2500),
                    landmarkNote = o.optString("landmark_note", ""),
                    videoFingerprint = o.optString("video_fingerprint", "").takeIf { it.isNotBlank() },
                    state = "candidate"
                )
            }
            return result
        }
    }
}

data class SessionInfo(
    val sessionId: String,
    val dirPath: String,
    val videoPath: String?,
    val labelFilePath: String,
    val lens: String,
    val routeId: String,
    val createdAtMs: Long,
    val labelCount: Int
)

data class GatewayConfig(
    val externalDispatchEnabled: Boolean = false,
    val dryRun: Boolean = true,
    val ttsEnabled: Boolean = true,
    val gpsFenceActivationVoiceEnabled: Boolean = true,
    val garageInheritActivationVoiceEnabled: Boolean = true,
    val visualActivationVoiceEnabled: Boolean = true,
    val indoorBeaconActivationVoiceEnabled: Boolean = true,
    val webhookEnabled: Boolean = false,
    val webhookUrl: String = "http://192.168.1.100:8080/api/vision-command",
    val webSocketEnabled: Boolean = false,
    val webSocketUrl: String = "ws://192.168.1.100:8080/ws/vision",
    val esp32PreviewEnabled: Boolean = true,
    val visionBackendMode: VisionBackendMode = VisionBackendMode.HYBRID_AUTO,
    val adaptiveLowLightEnabled: Boolean = true,
    val nnapiEnabled: Boolean = true,
    val yoloAssistEnabled: Boolean = true,
    val yoloTt100kEnabled: Boolean = false
)

data class DispatchLogEntry(
    val seq: Long,
    val timestampMs: Long,
    val channel: String,
    val command: CommandType,
    val dryRun: Boolean,
    val status: String,
    val detail: String
)
