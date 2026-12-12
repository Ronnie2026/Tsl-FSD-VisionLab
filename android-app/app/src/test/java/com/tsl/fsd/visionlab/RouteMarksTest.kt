package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.ui.mergeRouteMarks
import com.tsl.fsd.visionlab.ui.withDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class RouteMarksTest {
    private val cue = LabelEntry.parseFromJsonString(
        """[{"scenario":"speech_cue_backfill","videoSeconds":2.5,"landmark_note":"口令「一二三」· 转写确认"}]"""
    ).single()

    @Test fun editAndReimportPreservesLocalDirectionAndNote() {
        val edited = cue.withDirection(CommandType.RIGHT_TURN)
        val saved = LabelEntry.parseFromJsonString(LabelEntry.listToJsonString(listOf(edited)))
        assertEquals(listOf(cue.copy(direction = "右转", command = "RIGHT_TURN")),
            mergeRouteMarks(saved, listOf(cue.copy(sessionId = "new_export"))))
        assertEquals(cue, saved.single().withDirection(CommandType.NONE))
    }

    @Test fun respectsStudioWindowAndSortsByTime() {
        val manual = cue.copy(scenario = "road_recording", videoSeconds = 2.7)
        val first = cue.copy(videoSeconds = 1.0)
        val next = cue.copy(videoSeconds = 1.25)
        assertEquals(listOf(first, next, manual),
            mergeRouteMarks(listOf(manual), listOf(cue, next, first, first, manual)))
    }

    @Test fun retainsSeparateManualMarks() {
        val manual = cue.copy(scenario = "road_recording")
        val second = manual.copy(videoSeconds = 2.65)
        assertEquals(listOf(manual, second), mergeRouteMarks(listOf(manual), listOf(second)))
    }

    @Test fun invalidTimesRejectWholeBatch() {
        val original = mutableListOf(cue)
        for (time in listOf(null, Double.NaN, Double.POSITIVE_INFINITY, -1.0)) {
            val result = runCatching {
                mergeRouteMarks(original, listOf(cue.copy(videoSeconds = 1.0), cue.copy(videoSeconds = time)))
            }
            assertEquals(true, result.exceptionOrNull() is IllegalArgumentException)
            assertEquals(listOf(cue), original)
        }
    }
}
