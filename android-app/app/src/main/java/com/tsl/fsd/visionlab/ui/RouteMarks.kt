package com.tsl.fsd.visionlab.ui

import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.LabelEntry
import kotlin.math.abs

internal fun LabelEntry.withDirection(type: CommandType) =
    copy(direction = type.labelZh, command = type.wireName)

internal fun mergeRouteMarks(existing: List<LabelEntry>, incoming: List<LabelEntry>): List<LabelEntry> {
    val merged = existing.toMutableList()
    for (mark in incoming) {
        val time = mark.videoSeconds
        require(time != null && time.isFinite() && time >= 0) { "标注缺少有效的视频时间" }
        // PC Studio skips cues within 250 ms of another mark. Keep local edits on reimport.
        if (mark.scenario == "speech_cue_backfill" && merged.any {
                it.videoSeconds?.let { seconds -> abs(seconds - time) < 0.25 } == true
            }) continue
        if (mark !in merged) merged.add(mark)
    }
    return merged.sortedBy { it.videoSeconds }
}
