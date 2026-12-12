package com.tsl.fsd.visionlab.logging

import com.tsl.fsd.visionlab.camera.CameraCalibration
import com.tsl.fsd.visionlab.engine.*
import com.tsl.fsd.visionlab.model.*
import com.tsl.fsd.visionlab.recorder.*
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import kotlin.math.round

private fun Double.metric() = if (isFinite()) round(this * 10000) / 10000 else null
private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
    .take(8).joinToString("") { "%02x".format(it) }

internal fun traceId(id: String) = hash(id.toByteArray())

/** All identifying fields stay in memory. Only allow-listed numerical telemetry reaches disk. */
internal class MatchCatalog(
    val scenes: List<SceneRecord>, val packs: List<OrbRoutePack>,
    val camera: CameraCalibration?, val defaultMode: VisionBackendMode
) {
    private val keys by lazy { packs.associate { it.packId to traceId(it.packId) } }
    private val links by lazy {
        scenes.flatMapIndexed { index, scene ->
            scene.datasetIds.map { id -> "${scene.sceneId}::$id" to "${index + 1}/${keys[id]}" }
        }.toMap()
    }
    fun ref(id: String?) = links[id]

    fun baseline(): JSONObject {
        val library = JSONArray()
        packs.forEach { pack ->
            val points = JSONArray()
            val fingerprint = MessageDigest.getInstance("SHA-256")
            pack.keyframes.forEach { k ->
                val point = JSONObject().put("index", k.sequenceIndex).put("video_s", k.videoSeconds)
                    .put("command", k.triggerCommand.wireName).put("trigger", k.isTriggerPoint)
                    .put("lead_ms", k.leadTimeMs).put("orb", k.descriptorRows)
                    .put("width", k.sourceWidth).put("height", k.sourceHeight).put("luma", k.sourceLuma?.metric())
                    .put("vpr_dim", k.dlFeatures?.vprEmbedding?.size ?: 0)
                    .put("xfeat", k.dlFeatures?.xfeatDescRows ?: 0)
                points.put(point)
                fingerprint.update(point.toString().toByteArray())
                fingerprint.update(k.descriptorBytes)
            }
            val calibrated = pack.calibration
            library.put(JSONObject().put("pack", keys[pack.packId]).put("route", traceId(pack.routeGroupId))
                .put("revision", hash(fingerprint.digest())).put("enabled", pack.enabled)
                .put("labels", pack.labels.size).put("lens", pack.lens.wireName)
                .put("zoom", calibrated?.zoomMilli).put("calibrated", calibrated != null)
                .put("compatible", camera?.matches(pack.lens, calibrated))
                .put("radius_m", pack.fence.radiusMeters).put("inherit", pack.allowGarageInherit)
                .put("reference_count", pack.routeReferenceSignals?.size).put("points", points))
        }
        val bindings = JSONArray()
        scenes.forEachIndexed { n, scene ->
            bindings.put(JSONObject().put("scene", n + 1).put("key", traceId(scene.sceneId))
                .put("enabled", scene.enabled).put("policy", (scene.policy ?: defaultMode).wireName)
                .put("radius_m", scene.geoFence?.radiusMeters)
                .put("packs", JSONArray(scene.datasetIds.mapNotNull { keys[it] })))
        }
        return JSONObject().put("type", "baseline").put("schema", 1)
            .put("scenes", bindings).put("library", library)
            .put("lens", camera?.lens?.wireName).put("zoom", camera?.zoomMilli)
            .put("orb_min", OrbFeatureEngine.MIN_INLIERS_VALID)
            .put("xfeat_min", OnnxVisualEngine.MIN_XFEAT_INLIERS_VALID)
            .put("vpr_normal", HybridVisualEngine.VPR_THRESH_NORMAL)
            .put("vpr_dark", HybridVisualEngine.VPR_THRESH_LOWLIGHT)
            .put("conflict_margin", HybridVisualEngine.CONFLICT_SCORE_MARGIN)
    }
}

internal data class GateTrace(val key: String, val inFence: Boolean, val beacon: Boolean,
    val score: Double, val eligible: Boolean, val policy: String?)

internal data class MatchFrame(
    val time: Long, val width: Int, val height: Int, val interval: Long, val gps: Boolean,
    val pure: Boolean, val gates: List<GateTrace>, val decision: DecisionOutput,
    val hybrid: HybridEngineResult? = null, val used: String? = null, val previous: String? = null,
    val before: SequenceProgress? = null, val after: SequenceProgress? = null,
    val chime: String? = null, val speech: String? = null, val heat: Int? = null,
    val wifi: Boolean = false, val ble: Boolean = false, val accuracy: Float? = null, val satellite: Boolean? = null
) {
    fun encode(catalog: MatchCatalog, start: Long): JSONObject {
        val scores = hybrid?.comparisons.orEmpty().associateBy { it.packId }
        val attempts = JSONArray()
        gates.forEach { gate ->
            val row = JSONObject().put("ref", catalog.ref(gate.key)).put("gps_inside", gate.inFence)
                .put("beacon", gate.beacon).put("beacon_score", gate.score.metric())
                .put("eligible", gate.eligible).put("policy", gate.policy)
            scores[gate.key]?.let { score ->
                row.put("index", score.bestSequenceIndex).put("score", score.fusedConfidence.metric())
                    .put("via", score.matchedBy).put("orb_index", score.closestOrbIndex)
                    .put("orb_inliers", score.orbInliers).put("orb_pairs", score.orbGoodMatches)
                    .put("vpr_peak", score.maxVpr?.metric()).put("vpr_index", score.maxVprIndex)
                    .put("xfeat_peak", score.maxXFeat).put("xfeat_index", score.maxXFeatIndex)
                    .put("yolo_boost", score.yoloBoost.metric())
            }
            attempts.put(row)
        }
        fun progress(s: SequenceProgress?) = s?.let {
            JSONObject().put("index", it.index).put("misses", it.misses).put("streak", it.streak)
                .put("advanced", it.progressed)
        }
        return JSONObject().put("type","frame").put("ms", time - start)
            .put("width",width).put("height",height).put("interval_ms",interval).put("heat",heat)
            .put("wifi",wifi).put("ble",ble).put("gps_accuracy_m",accuracy).put("satellite_fix",satellite)
            .put("pure",pure).put("gps_fresh",gps).put("geo",decision.geoState.name)
            .put("attempts",attempts).put("previous",catalog.ref(previous)).put("used",catalog.ref(used))
            .put("best",catalog.ref(hybrid?.bestPackId)).put("runner_up",catalog.ref(hybrid?.secondBestPackId))
            .put("before",progress(before)).put("after",progress(after))
            .put("luma",hybrid?.illumination?.meanLuma?.metric()).put("live_orb",hybrid?.orbKeypoints)
            .put("match_ms",hybrid?.latencyMs?.metric()).put("hit",hybrid?.bestDetail?.bestLandmarkId != null)
            .put("conflict",hybrid?.ambiguousConflict == true)
            .put("reason",decision.suppressReason.ifBlank { "trigger" })
            .put("command",decision.command.wireName).put("chime",chime).put("tts",speech)
    }
}
