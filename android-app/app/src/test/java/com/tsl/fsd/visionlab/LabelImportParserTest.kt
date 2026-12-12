package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.model.LabelEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class LabelImportParserTest {
    @Test
    fun parsesPrelabelJsonArrayProducedByImportDatasetScript() {
        val sampleJson = """
            [
              {
                "version": 1,
                "session_id": "imported_yolo_yolo_road_demo",
                "route_id": "home_east",
                "scenario": "road_dataset_import",
                "lens": "1x",
                "approach": "南向北",
                "videoSeconds": 6.0,
                "replayStep": null,
                "direction": "左转",
                "command": "LEFT_TURN",
                "lead_time_ms": 2500,
                "landmark_note": "向左转弯 + 小汽车",
                "state": "candidate"
              }
            ]
        """.trimIndent()

        val parsed = LabelEntry.parseFromJsonString(sampleJson)
        assertEquals(1, parsed.size)
        val first = parsed[0]
        assertEquals("home_east", first.routeId)
        assertEquals("南向北", first.approach)
        assertEquals(6.0, first.videoSeconds ?: 0.0, 0.01)
        assertEquals("LEFT_TURN", first.command)
        assertEquals("向左转弯 + 小汽车", first.landmarkNote)
        assertEquals("candidate", first.state)
    }

    @Test
    fun parsesSpeechCueBackfillLabelsFromPcStudio() {
        val sampleJson = """
            [
              {
                "version": 1,
                "session_id": "speech_review_1797000000000",
                "route_id": "home_east",
                "scenario": "speech_cue_backfill",
                "lens": "1x",
                "approach": "南向北",
                "lighting": "地库暗光",
                "videoSeconds": 0.94,
                "replayStep": null,
                "direction": "不提示",
                "command": "NONE",
                "lead_time_ms": 2500,
                "landmark_note": "口令「一二三」· 转写确认",
                "state": "candidate"
              },
              {
                "version": 1,
                "session_id": "speech_review_1797000000000",
                "route_id": "home_east",
                "scenario": "speech_cue_backfill",
                "lens": "1x",
                "approach": "南向北",
                "videoSeconds": 9.5,
                "replayStep": null,
                "direction": "右转",
                "command": "RIGHT_TURN",
                "lead_time_ms": 2500,
                "landmark_note": "口令「一二三」· 漏检补记",
                "state": "candidate"
              }
            ]
        """.trimIndent()

        val parsed = LabelEntry.parseFromJsonString(sampleJson)
        assertEquals(2, parsed.size)
        assertEquals("speech_cue_backfill", parsed[0].scenario)
        assertEquals(0.94, parsed[0].videoSeconds ?: 0.0, 0.001)
        assertEquals("NONE", parsed[0].command)
        assertEquals("口令「一二三」· 转写确认", parsed[0].landmarkNote)
        assertEquals(9.5, parsed[1].videoSeconds ?: 0.0, 0.001)
        assertEquals("RIGHT_TURN", parsed[1].command)
        assertEquals("candidate", parsed[1].state)
    }
}
