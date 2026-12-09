package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoState
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.model.NavigationCommandEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandEventJsonTest {
    @Test
    fun serializedJsonContainsAllSchemaRequiredFields() {
        val event = NavigationCommandEvent(
            seq = 1024L,
            timestampMs = 1765267200123L,
            routeId = "company_b2_east",
            routeVersion = "v1.2-verified",
            approach = "south_to_north",
            lens = LensType.LENS_1X,
            command = CommandType.LEFT_TURN,
            confidence = 0.94,
            matchedFrames = 6,
            leadTimeMs = 2500,
            dryRun = true,
            geoState = GeoState.IN_FENCE,
            landmarkId = "east_gate_b2",
            latencyMs = 24.6,
            sourceDevice = "android-test"
        )

        val json = event.toJsonObject()
        val requiredKeys = listOf(
            "protocol_version",
            "seq",
            "timestamp_ms",
            "route_id",
            "route_version",
            "approach",
            "lens",
            "command",
            "confidence",
            "matched_frames",
            "lead_time_ms",
            "dry_run"
        )
        requiredKeys.forEach { key ->
            assertTrue("Missing required key: $key", json.has(key))
        }
        assertEquals("1.0", json.getString("protocol_version"))
        assertEquals("1x", json.getString("lens"))
        assertEquals("LEFT_TURN", json.getString("command"))
        assertEquals("L", json.getString("command_code"))
        assertEquals(true, json.getBoolean("dry_run"))
        assertEquals("IN_FENCE", json.getString("geo_state"))
    }
}
