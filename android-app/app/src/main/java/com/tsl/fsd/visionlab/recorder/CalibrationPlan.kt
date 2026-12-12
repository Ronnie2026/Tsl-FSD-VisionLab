package com.tsl.fsd.visionlab.recorder

import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.LabelEntry

/** Explicit anchors and automatic lead-ins share one deterministic video timeline. */
internal object CalibrationPlan {
    fun id(packId: String, seconds: Double) = "${packId}_t${(seconds * 1_000_000).toLong()}"

    fun frames(labels: List<LabelEntry>): List<LabelEntry> {
        val ordered = labels.sortedBy { it.videoSeconds }
        val frames = mutableListOf<LabelEntry>()
        for (mark in ordered) {
            val time = requireNotNull(mark.videoSeconds)
            require(time.isFinite() && time >= 0) { "无效标注时间" }
            val previous = frames.lastOrNull()?.videoSeconds
            require(previous == null || time - previous >= 0.001) { "同一时刻存在多个标注，请先核对" }
            if (mark.command != CommandType.NONE.wireName && time >= 0.7 &&
                (previous == null || time - previous >= 3.0)) {
                frames.add(mark.copy(videoSeconds = (time - 2.0).coerceAtLeast(0.1),
                    command = CommandType.NONE.wireName, direction = CommandType.NONE.labelZh,
                    leadTimeMs = 0, landmarkNote = ""))
            }
            frames.add(mark)
        }
        return frames
    }
}
