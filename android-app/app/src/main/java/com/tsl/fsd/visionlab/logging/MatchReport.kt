package com.tsl.fsd.visionlab.logging

import com.tsl.fsd.visionlab.model.CommandType
import org.json.JSONObject
import java.io.File

internal class MatchReport {
    private data class Point(val index: Int, val time: Double?, val command: String, val features: Int,
        var hits: Int = 0, var prompts: Int = 0, var peak: Double = 0.0)
    private val points = linkedMapOf<String, MutableMap<Int,Point>>()
    private val reasons = mutableMapOf<String, Int>()
    private val events = ArrayDeque<String>()
    private val latencies = mutableListOf<Double>()
    var frames = 0
    var compared = 0
    var hits = 0
    var commands = 0
    var dropped = 0
    var damaged = 0
    var chimes = 0
    var resets = 0
    var kind = ""
    private var sensors = ""
    private var last = 0L
    private var first = 0L
    private var segment = 0
    private fun readRow(row: JSONObject) {
        when (row.getString("type")) {
            "baseline" -> {
                kind = row.getString("kind")
                segment = row.getInt("part")
                val library = row.getJSONArray("library")
                for (i in 0 until library.length()) {
                    val pack = library.getJSONObject(i)
                    val list = pack.getJSONArray("points")
                    val map = linkedMapOf<Int, Point>()
                    points[pack.getString("pack")] = map
                    for (n in 0 until list.length()) {
                        val p = list.getJSONObject(n)
                        val index = p.getInt("index")
                        map[index] = Point(index, p.optDouble("video_s").takeIf { it.isFinite() },
                            p.getString("command"), p.getInt("orb"))
                    }
                }
            }
            "frame" -> {
                last = row.getLong("ms")
                if (frames++ == 0) first = last
                val reason = row.getString("reason")
                reasons[reason] = (reasons[reason] ?: 0) + 1
                if (row.has("match_ms")) {
                    compared++
                    latencies += row.getDouble("match_ms")
                }
                if (row.getBoolean("hit")) hits++
                val command = row.getString("command")
                if (command != "NONE") commands++
                if (row.has("chime")) chimes++
                if ((row.optJSONObject("before")?.optInt("index") ?: -1) >= 0 &&
                    row.optJSONObject("after")?.optInt("index") == -1) resets++
                sensors = if (row.getBoolean("pure")) "纯视觉" else
                    listOfNotNull("GPS", "Wi-Fi".takeIf { row.getBoolean("wifi") },
                        "蓝牙".takeIf { row.getBoolean("ble") }).joinToString(" + ")
                val attempts = row.getJSONArray("attempts")
                for (i in 0 until attempts.length()) {
                    val a = attempts.getJSONObject(i)
                    if (!a.has("index")) continue
                    val ref = a.getString("ref")
                    val point = points[ref.substringAfter('/')]?.get(a.getInt("index")) ?: continue
                    point.hits++
                    point.peak = maxOf(point.peak,a.getDouble("score"))
                    if (row.optString("used") == ref && command != "NONE") point.prompts++
                }
                if (command != "NONE" || row.has("chime") || row.getBoolean("conflict") ||
                    reason == "approach_mismatch") {
                    if (events.size == 24) events.removeFirst()
                    val text = when (row.optString("tts")) {
                        "queued" -> "语音已提交"
                        "muted" -> "语音关闭"
                        "rejected" -> "语音请求失败"
                        "not_ready" -> "语音未就绪"
                        else -> ""
                    }
                    val cue = if (row.has("chime")) "场景提示音 " else ""
                    events.add("%.2fs  ".format(last / 1000.0) + cue +
                        (if (command != "NONE") direction(command) else describe(reason)) + " " + text)
                }
            }
        }
        dropped += row.optInt("dropped")
    }

    fun overview(): String = buildString {
        append(when (kind) {
            "calibration" -> "标定成功 · 采集库快照"
            "build_failed" -> "标定失败 · 保留原库"
            "recognition" -> "识别记录 · 第 $segment 段 · ${(last-first)/1000} 秒 · $sensors"
            else -> "记录不完整"
        })
        if (frames > 0) {
            append("\n采样 $frames 帧 · 进入比对 $compared 帧 · 视觉命中 $hits 帧")
            append("\n场景提示 $chimes 次 · 方向指令 $commands 次 · 序列重置 $resets 次")
            if (latencies.isNotEmpty()) {
                val sorted = latencies.sorted()
                append("\n比对耗时 P95 %.1f ms".format(sorted[kotlin.math.ceil(sorted.size * 0.95).toInt() - 1]))
            }
            reasons.entries.sortedByDescending { it.value }.forEach { (reason, count) ->
                append("\n${describe(reason)} · $count 帧")
            }
        }
        if (dropped + damaged > 0) append("\n日志丢弃 $dropped 帧 · 损坏 $damaged 行")
    }

    fun rows(names: Map<String,String>) = points.map { (key,map) ->
        val heading = buildString {
            append(names[key] ?: "录像 ${key.take(6)}")
            append("\n${map.size} 个关键帧 · ${map.values.count { it.command != "NONE" }} 个方向点")
            val repeated = map.values.zipWithNext().count { (a,b) ->
                a.command != "NONE" && a.command == b.command && a.time != null && b.time != null &&
                    b.time - a.time in 0.0..1.0
            }
            if (repeated > 0) append("\n有 $repeated 对同向标记间隔 ≤ 1 秒，请核对是否为同一转向")
            if (map.size > 150) append("\n仅显示前 150 个标记，完整记录见诊断包")
        }
        val table = listOf(listOf("原片时间", "标记", "特征点", "命中帧", "指令", "最高分")) +
            map.values.take(150).map { p ->
                listOf(p.time?.let { "%.2fs".format(it) } ?: "#${p.index}", direction(p.command),
                    p.features.toString(), p.hits.toString(), p.prompts.toString(),
                    if (p.hits == 0) "—" else "%.2f".format(p.peak))
            }
        heading to table
    }

    fun timeline() = if (events.isEmpty()) null else "最近事件 · 本轮经过时间\n" + events.joinToString("\n")

    companion object {
        fun read(file: File) = MatchReport().apply {
            file.forEachLine { line -> runCatching { readRow(JSONObject(line)) }.onFailure { damaged++ } }
        }
        private fun direction(value: String) = if (value == "NONE") "地标"
            else CommandType.values().find { it.wireName == value }?.labelZh ?: value
        private fun describe(reason: String) = when (reason) {
            "empty_library" -> "尚无标定"
            "no_enabled_view" -> "没有启用的视角"
            "orb_unavailable" -> "ORB 未就绪"
            "camera_mismatch", "lens_mismatch", "lens_unverified" -> "摄像头或倍率不符"
            "out_of_fence" -> "围栏外"
            "gps_lost_unverified" -> "无有效定位依据"
            "garage_inherit_timeout" -> "地库续接超时"
            "no_landmark_match" -> "没有地标命中"
            "no_landmark_match_in_window" -> "暂时失配，保留进度"
            "non_trigger_landmark" -> "命中地标"
            "approach_mismatch" -> "序列反向"
            "ambiguous_conflict" -> "候选冲突"
            "awaiting_progress" -> "未向前推进"
            "insufficient_consecutive_frames" -> "连续命中不足"
            "cooldown_active", "already_announced" -> "重复提示拦截"
            "trigger" -> "触发方向指令"
            else -> reason
        }
    }
}
