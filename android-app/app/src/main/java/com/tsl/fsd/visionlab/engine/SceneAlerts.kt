package com.tsl.fsd.visionlab.engine

import com.tsl.fsd.visionlab.model.GeoState

internal enum class SceneChime { VISUAL, ASSISTED }

/** One cue per scene visit. Switching samples or dropping a few frames does not start a visit. */
internal class SceneAlerts {
    private val lastSeen = mutableMapOf<String, Long>()

    fun reset() = lastSeen.clear()

    fun onMatch(sceneId: String, decision: DecisionOutput, pureVisual: Boolean, nowMs: Long): SceneChime? {
        if (decision.landmarkId == null || decision.suppressReason == "approach_mismatch") return null
        val cue = when (decision.geoState) {
            GeoState.INDOOR_BEACON_FENCE, GeoState.IN_FENCE ->
                if (pureVisual) SceneChime.VISUAL else SceneChime.ASSISTED
            GeoState.GARAGE_INHERITED -> SceneChime.VISUAL
            else -> return null
        }
        val previous = lastSeen.put(sceneId, nowMs)
        return if (previous == null || nowMs - previous >= 15_000L) cue else null
    }
}
