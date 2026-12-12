package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.engine.*
import com.tsl.fsd.visionlab.gateway.SceneChimePlayer
import com.tsl.fsd.visionlab.model.GeoState
import com.tsl.fsd.visionlab.ui.theme.AppTheme
import org.junit.Assert.*
import org.junit.Test

class SceneAlertsTest {
    private val alerts = SceneAlerts()
    private val hit = DecisionOutput(landmarkId = "pillar", geoState = GeoState.IN_FENCE)

    @Test fun themeDefaultsAndRoundTrip() {
        assertEquals(AppTheme.NIGHT, AppTheme.fromKey(null))
        assertEquals(AppTheme.NIGHT, AppTheme.fromKey("unknown"))
        AppTheme.entries.forEach { assertEquals(it, AppTheme.fromKey(it.key)) }
    }

    @Test fun noVisualOrWrongDirectionIsSilent() {
        assertNull(alerts.onMatch("a", hit.copy(landmarkId = null), false, 0))
        assertNull(alerts.onMatch("a", hit.copy(suppressReason = "approach_mismatch"), false, 1))
        assertNull(alerts.onMatch("a", DecisionOutput(), false, 2))
        assertEquals(SceneChime.ASSISTED, alerts.onMatch("a", hit, false, 3))
    }

    @Test fun distinguishActualSensorsFromBypassAndInheritance() {
        assertEquals(SceneChime.VISUAL, alerts.onMatch("a", hit, true, 0))
        assertEquals(SceneChime.VISUAL, alerts.onMatch("b", hit.copy(geoState = GeoState.GARAGE_INHERITED), false, 0))
        assertEquals(SceneChime.ASSISTED, alerts.onMatch("c", hit.copy(geoState = GeoState.INDOOR_BEACON_FENCE), false, 0))
    }

    @Test fun noRepeatedChimeAcrossViewsOrBriefDropouts() {
        assertNotNull(alerts.onMatch("a", hit, false, 0))
        assertNull(alerts.onMatch("a", hit.copy(routeId = "second"), false, 14000))
        assertNull(alerts.onMatch("a", hit, false, 16000))
        assertNotNull(alerts.onMatch("a", hit, false, 31000))
    }

    @Test fun cuesAreDistinctAndFadeOut() {
        val one = SceneChimePlayer.synthesize(SceneChime.VISUAL)
        val two = SceneChimePlayer.synthesize(SceneChime.ASSISTED)
        assertTrue(one.size < two.size)
        assertTrue(two.size < 24000)
        assertTrue(two.sliceArray(4800..6000).max() > 4000)
        for (pcm in listOf(one, two)) {
            assertTrue(pcm.max() > 8000)
            assertEquals(0, pcm.last().toInt())
        }
    }
}
