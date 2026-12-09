package com.tsl.fsd.visionlab.recorder

import android.content.Context
import android.os.Build
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.model.SessionInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SessionRecorder(context: Context) {
    private val sessionsRoot = File(context.filesDir, "sessions").apply { mkdirs() }
    private var activeSessionDir: File? = null
    private var telemetryFile: File? = null

    fun startSession(routeId: String, lens: LensType): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeRoute = routeId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val sessionId = "${stamp}_${safeRoute}_${lens.wireName}"
        val dir = File(sessionsRoot, sessionId).apply { mkdirs() }
        File(dir, "keyframes").mkdirs()

        val manifest = JSONObject().apply {
            put("session_id", sessionId)
            put("route_id", routeId)
            put("lens", lens.wireName)
            put("device_model", Build.MODEL)
            put("created_at_ms", System.currentTimeMillis())
            put("video_file", "video.mp4")
        }
        File(dir, "manifest.json").writeText(manifest.toString(2))
        val tel = File(dir, "telemetry.jsonl")
        if (!tel.exists()) tel.createNewFile()

        activeSessionDir = dir
        telemetryFile = tel
        return dir
    }

    fun getVideoOutputFile(sessionDir: File): File = File(sessionDir, "video.mp4")

    fun appendTelemetry(
        timestampMs: Long,
        lens: LensType,
        gpsValid: Boolean,
        lat: Double,
        lon: Double,
        accuracyM: Float
    ) {
        val tel = telemetryFile ?: return
        val line = JSONObject().apply {
            put("timestamp_ms", timestampMs)
            put("lens", lens.wireName)
            put("gps_valid", gpsValid)
            put("lat", lat)
            put("lon", lon)
            put("accuracy_m", accuracyM)
        }.toString()
        runCatching { tel.appendText(line + "\n") }
    }

    fun stopSession() {
        activeSessionDir = null
        telemetryFile = null
    }

    fun saveCandidateLabels(sessionDir: File, entries: List<LabelEntry>): File {
        val outFile = File(sessionDir, "labels.candidate.json")
        outFile.writeText(LabelEntry.listToJsonString(entries))
        return outFile
    }

    fun saveStandaloneLabels(entries: List<LabelEntry>, name: String = "manual_import"): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val dir = File(sessionsRoot, "${stamp}_$name").apply { mkdirs() }
        val manifest = JSONObject().apply {
            put("session_id", dir.name)
            put("route_id", entries.firstOrNull()?.routeId ?: "custom_route")
            put("lens", entries.firstOrNull()?.lens ?: "1x")
            put("device_model", Build.MODEL)
            put("created_at_ms", System.currentTimeMillis())
        }
        File(dir, "manifest.json").writeText(manifest.toString(2))
        return saveCandidateLabels(dir, entries)
    }

    fun listSessions(): List<SessionInfo> {
        val dirs = sessionsRoot.listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.sortedByDescending { it.name }.map { dir ->
            val manifestFile = File(dir, "manifest.json")
            val manifest = runCatching { JSONObject(manifestFile.readText()) }.getOrNull()
            val videoFile = File(dir, "video.mp4").takeIf { it.exists() }
            val labelFile = File(dir, "labels.candidate.json")
            val labelCount = runCatching {
                if (labelFile.exists()) JSONArray(labelFile.readText()).length() else 0
            }.getOrDefault(0)

            SessionInfo(
                sessionId = manifest?.optString("session_id", dir.name) ?: dir.name,
                dirPath = dir.absolutePath,
                videoPath = videoFile?.absolutePath,
                labelFilePath = labelFile.absolutePath,
                lens = manifest?.optString("lens", "1x") ?: "1x",
                routeId = manifest?.optString("route_id", "unknown") ?: "unknown",
                createdAtMs = manifest?.optLong("created_at_ms", dir.lastModified()) ?: dir.lastModified(),
                labelCount = labelCount
            )
        }
    }
}
