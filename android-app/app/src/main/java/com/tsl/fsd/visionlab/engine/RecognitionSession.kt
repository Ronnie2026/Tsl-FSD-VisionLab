package com.tsl.fsd.visionlab.engine

import com.tsl.fsd.visionlab.camera.CameraCalibration
import com.tsl.fsd.visionlab.model.GeoFence
import com.tsl.fsd.visionlab.model.IndoorBeaconFence
import com.tsl.fsd.visionlab.recorder.*

/** Group candidate votes by route, but never concatenate frame indices from separate videos. */
internal class RecognitionSession {
    private val announced = mutableSetOf<Triple<String, Int, String>>()

    private var lastCandidateAt: Long? = null

    @Synchronized fun reset() {
        announced.clear()
        lastCandidateAt = null
    }

    @Synchronized fun updatePresence(now: Long, present: Boolean) {
        val last = lastCandidateAt
        if (last != null && now - last >= 15_000L) reset()
        if (present) lastCandidateAt = now
    }

    // A view's local keyframe indices are not portable. Use the ordered turn number and direction.
    @Synchronized fun consume(item: ActiveCandidate, index: Int): Boolean {
        val turns = item.pack.keyframes.filter { it.isTriggerPoint }
        val number = turns.indexOfFirst { it.sequenceIndex == index }
        if (number < 0) return false
        return announced.add(Triple(item.logicalKey, number, turns[number].triggerCommand.wireName))
    }

    data class ActiveCandidate(
        val scene: SceneRecord,
        val pack: OrbRoutePack,
        val indoorFence: IndoorBeaconFence,
        val effectiveGeoFence: GeoFence
    ) {
        val logicalKey: String get() = "${scene.sceneId}::${pack.routeGroupId}"
        val sampleKey: String get() = "${scene.sceneId}::${pack.packId}"
    }


    companion object {
        fun eligible(pure: Boolean, fresh: Boolean, hasFence: Boolean, inside: Boolean,
                     beacon: Boolean, inherit: Boolean): Boolean = when {
            pure -> true
            fresh && hasFence -> inside
            else -> beacon || (!fresh && inherit)
        }
    }

    fun candidates(activeScenes: List<SceneRecord>, allPacksById: Map<String, OrbRoutePack>,
                   groups: List<BeaconGroup>, camera: CameraCalibration): List<ActiveCandidate> {
        return activeScenes.flatMap { scene ->
            val effectiveIndoor = RoutePackStore.resolveEffectiveIndoorFence(scene, groups)
            scene.datasetIds.mapNotNull { dsId ->
                val pack = allPacksById[dsId]
                if (pack != null && pack.enabled && camera.matches(pack.lens, pack.calibration)) {
                    val effectiveGeo = when {
                        scene.geoFence != null && scene.geoFence.radiusMeters > 0.0 -> scene.geoFence
                        pack.fence.radiusMeters > 0.0 -> pack.fence
                        else -> GeoFence(0.0, 0.0, 0.0)
                    }
                    ActiveCandidate(scene, pack, effectiveIndoor, effectiveGeo)
                } else {
                    null
                }
            }
        }
    }
}
