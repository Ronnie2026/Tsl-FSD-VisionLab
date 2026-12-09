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
}
