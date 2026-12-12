package com.tsl.fsd.visionlab.engine

import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoFence
import com.tsl.fsd.visionlab.model.GeoState
import com.tsl.fsd.visionlab.model.LandmarkSpec
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.model.RouteDefinition
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class FrameInput(
    val timestampMs: Long,
    val signature: ByteArray,
    val lens: LensType,
    val lensVerified: Boolean,
    val gpsValid: Boolean,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val gpsAccuracyM: Float = 0f,
    val latencyMs: Double = 0.0
)

data class VisualMatchInput(
    val timestampMs: Long,
    val lens: LensType,
    val lensVerified: Boolean,
    val gpsValid: Boolean,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val bypassGeoFenceForIndoorTest: Boolean = false,
    val indoorBeaconMatched: Boolean = false,
    val routeId: String,
    val routeVersion: String,
    val approach: String,
    val allowGarageInherit: Boolean,
    val garageInheritTimeoutMs: Long = 90_000L,
    val requiredConsecutiveFrames: Int = 2,
    val cooldownMs: Long = 10_000L,
    val fence: GeoFence,
    val matchedLandmarkId: String?,
    val matchedSequenceIndex: Int,
    val confidence: Double,
    val isTriggerPoint: Boolean,
    val triggerCommand: CommandType,
    val leadTimeMs: Int,
    val latencyMs: Double = 0.0,
    val temporalWindowMs: Long = 5_000L,
    val maxMissedFramesInWindow: Int = 4
)

data class DecisionOutput(
    val command: CommandType = CommandType.NONE,
    val geoState: GeoState = GeoState.OUT_OF_FENCE,
    val confidence: Double = 0.0,
    val matchedFrames: Int = 0,
    val leadTimeMs: Int = 0,
    val routeId: String = "none",
    val routeVersion: String = "none",
    val approach: String = "unknown",
    val landmarkId: String? = null,
    val suppressReason: String = "",
    val latencyMs: Double = 0.0,
    val sceneId: String? = null
)

data class SelfCheckResult(
    val caseId: String,
    val title: String,
    val passed: Boolean,
    val detail: String
)

object FrameSignatureAnalyzer {
    /**
     * 从 CameraX Y 平面计算 8x8 紧凑灰度特征签名，供端侧快速匹配与跨平台同构验证。
     */
    fun computeSignature8x8(yPlane: ByteBuffer, width: Int, height: Int, rowStride: Int): ByteArray {
        val sig = ByteArray(64)
        if (width <= 0 || height <= 0 || rowStride < width) return sig

        val dup = yPlane.duplicate()
        val cellW = (width / 8).coerceAtLeast(1)
        val cellH = (height / 8).coerceAtLeast(1)
        val limit = dup.limit()

        for (gy in 0 until 8) {
            val yStart = gy * cellH
            val yEnd = if (gy == 7) height else ((gy + 1) * cellH).coerceAtMost(height)
            for (gx in 0 until 8) {
                val xStart = gx * cellW
                val xEnd = if (gx == 7) width else ((gx + 1) * cellW).coerceAtMost(width)
                var sum = 0L
                var count = 0L
                for (y in yStart until yEnd step 2) {
                    val rowBase = y * rowStride
                    for (x in xStart until xEnd step 2) {
                        val idx = rowBase + x
                        if (idx in 0 until limit) {
                            sum += (dup.get(idx).toInt() and 0xFF)
                            count++
                        }
                    }
                }
                sig[gy * 8 + gx] = if (count > 0) (sum / count).toInt().toByte() else 0
            }
        }
        return sig
    }

    fun signatureSimilarity(a: ByteArray, b: ByteArray): Double {
        if (a.isEmpty() || a.size != b.size) return 0.0
        var sumAbsDiff = 0.0
        for (i in a.indices) {
            val va = a[i].toInt() and 0xFF
            val vb = b[i].toInt() and 0xFF
            sumAbsDiff += abs(va - vb)
        }
        val meanDiff = sumAbsDiff / a.size.toDouble()
        return (1.0 - meanDiff / 255.0).coerceIn(0.0, 1.0)
    }

    fun makeSyntheticSignature(baseVal: Int, slope: Int): ByteArray =
        ByteArray(64) { i -> ((baseVal + i * slope) and 0xFF).toByte() }
}

object BuiltInRoutes {
    val homeEast = RouteDefinition(
        routeId = "home_east",
        displayName = "小区东门（地面固定入口）",
        routeVersion = "v1.0-verified",
        state = "verified",
        approach = "south_to_north",
        verifiedLenses = setOf(LensType.LENS_1X),
        allowGarageInherit = false,
        requiredConsecutiveFrames = 2,
        cooldownMs = 10_000L,
        fence = GeoFence(centerLat = 31.2304, centerLon = 121.4737, radiusMeters = 150.0),
        landmarks = listOf(
            LandmarkSpec(
                id = "home_entry",
                sequenceIndex = 0,
                signature = FrameSignatureAnalyzer.makeSyntheticSignature(20, 2)
            ),
            LandmarkSpec(
                id = "home_east_gate",
                sequenceIndex = 1,
                signature = FrameSignatureAnalyzer.makeSyntheticSignature(100, 1),
                isTriggerPoint = true,
                triggerCommand = CommandType.LEFT_TURN,
                leadTimeMs = 2500
            )
        )
    )

    val companyB2East = RouteDefinition(
        routeId = "company_b2_east",
        displayName = "公司 B2 地库（入口继承失锁）",
        routeVersion = "v1.2-verified",
        state = "verified",
        approach = "garage_entry",
        verifiedLenses = setOf(LensType.LENS_1X),
        allowGarageInherit = true,
        garageInheritTimeoutMs = 90_000L,
        requiredConsecutiveFrames = 3,
        cooldownMs = 10_000L,
        fence = GeoFence(centerLat = 31.2400, centerLon = 121.4800, radiusMeters = 150.0),
        landmarks = listOf(
            LandmarkSpec(
                id = "gate_entry",
                sequenceIndex = 0,
                signature = FrameSignatureAnalyzer.makeSyntheticSignature(10, 3)
            ),
            LandmarkSpec(
                id = "ramp_down",
                sequenceIndex = 1,
                signature = FrameSignatureAnalyzer.makeSyntheticSignature(70, 2)
            ),
            LandmarkSpec(
                id = "b2_a12",
                sequenceIndex = 2,
                signature = FrameSignatureAnalyzer.makeSyntheticSignature(150, 1),
                isTriggerPoint = true,
                triggerCommand = CommandType.RIGHT_TURN,
                leadTimeMs = 2200
            )
        )
    )

    fun all(): List<RouteDefinition> = listOf(homeEast, companyB2East)
}

class VisionStateMachine(
    routes: List<RouteDefinition> = BuiltInRoutes.all()
) {
    private data class ActiveState(
        var routeId: String = "",
        var entryConfirmed: Boolean = false,
        var garageInherited: Boolean = false,
        var gpsLostSinceMs: Long = -1L,
        var lastSequenceIndex: Int = -1,
        var forwardStreak: Int = 0,
        var reverseStreak: Int = 0,
        val consumed: MutableMap<Int, Long> = mutableMapOf(),
        var progressed: Boolean = false,
        var lastMatchedTimestampMs: Long = -1L,
        var missedFramesSinceMatch: Int = 0
    )

    private var routes: List<RouteDefinition> = routes
    private var state = ActiveState()

    @Synchronized
    fun setRoutes(newRoutes: List<RouteDefinition>) {
        routes = newRoutes
        resetSession()
    }

    @Synchronized
    fun getRoutes(): List<RouteDefinition> = routes

    @Synchronized
    fun currentActiveRouteId(): String = state.routeId

    @Synchronized
    internal fun traceProgress() = SequenceProgress(state.lastSequenceIndex, state.missedFramesSinceMatch,
        state.forwardStreak, state.progressed)

    @Synchronized
    fun resetSession() {
        state = ActiveState()
    }

    @Synchronized
    fun processFrame(frame: FrameInput): DecisionOutput {
        // 1. TC-06: 镜头样本未验证一律静默
        if (!frame.lensVerified) {
            return DecisionOutput(
                command = CommandType.NONE,
                geoState = if (frame.gpsValid) GeoState.OUT_OF_FENCE else GeoState.GPS_LOST_UNVERIFIED,
                suppressReason = "lens_unverified",
                latencyMs = frame.latencyMs
            )
        }

        val activeRoute: RouteDefinition?
        val currentGeoState: GeoState

        if (frame.gpsValid) {
            activeRoute = findMatchingFenceRoute(frame.lat, frame.lon, frame.lens)
            if (activeRoute == null) {
                resetSession()
                return DecisionOutput(
                    command = CommandType.NONE,
                    geoState = GeoState.OUT_OF_FENCE,
                    suppressReason = "out_of_fence",
                    latencyMs = frame.latencyMs
                )
            }
            if (state.routeId != activeRoute.routeId) {
                state = ActiveState(routeId = activeRoute.routeId)
            }
            state.garageInherited = false
            state.gpsLostSinceMs = -1L
            currentGeoState = GeoState.IN_FENCE
        } else {
            val prevRoute = routes.firstOrNull { it.routeId == state.routeId }
            if (prevRoute == null ||
                !state.entryConfirmed ||
                !prevRoute.allowGarageInherit ||
                frame.lens !in prevRoute.verifiedLenses
            ) {
                return DecisionOutput(
                    command = CommandType.NONE,
                    geoState = GeoState.GPS_LOST_UNVERIFIED,
                    suppressReason = "gps_lost_unverified",
                    latencyMs = frame.latencyMs
                )
            }
            if (state.gpsLostSinceMs < 0L) {
                state.gpsLostSinceMs = frame.timestampMs
            }
            if ((frame.timestampMs - state.gpsLostSinceMs) > prevRoute.garageInheritTimeoutMs) {
                resetSession()
                return DecisionOutput(
                    command = CommandType.NONE,
                    geoState = GeoState.GPS_LOST_UNVERIFIED,
                    suppressReason = "garage_inherit_timeout",
                    latencyMs = frame.latencyMs
                )
            }
            activeRoute = prevRoute
            state.garageInherited = true
            currentGeoState = GeoState.GARAGE_INHERITED
        }

        if (frame.signature.isEmpty()) {
            return DecisionOutput(
                command = CommandType.NONE,
                geoState = currentGeoState,
                routeId = activeRoute.routeId,
                routeVersion = activeRoute.routeVersion,
                approach = activeRoute.approach,
                suppressReason = "empty_frame",
                latencyMs = frame.latencyMs
            )
        }

        var bestLandmark: LandmarkSpec? = null
        var bestSim = 0.0
        for (lm in activeRoute.landmarks) {
            val sim = FrameSignatureAnalyzer.signatureSimilarity(frame.signature, lm.signature)
            if (sim > bestSim) {
                bestSim = sim
                bestLandmark = lm
            }
        }

        if (bestLandmark == null || bestSim < MIN_MATCH_SIMILARITY) {
            return DecisionOutput(
                command = CommandType.NONE,
                geoState = currentGeoState,
                confidence = bestSim,
                routeId = activeRoute.routeId,
                routeVersion = activeRoute.routeVersion,
                approach = activeRoute.approach,
                suppressReason = "no_landmark_match",
                latencyMs = frame.latencyMs
            )
        }

        // 序列一致性与正反来向检验（TC-03）
        return evaluateMatchedLandmark(
            timestampMs = frame.timestampMs,
            currentGeoState = currentGeoState,
            routeId = activeRoute.routeId,
            routeVersion = activeRoute.routeVersion,
            approach = activeRoute.approach,
            requiredConsecutiveFrames = activeRoute.requiredConsecutiveFrames,
            cooldownMs = activeRoute.cooldownMs,
            landmarkId = bestLandmark.id,
            sequenceIndex = bestLandmark.sequenceIndex,
            confidence = bestSim,
            isTriggerPoint = bestLandmark.isTriggerPoint,
            triggerCommand = bestLandmark.triggerCommand,
            leadTimeMs = bestLandmark.leadTimeMs,
            latencyMs = frame.latencyMs
        )
    }

    /**
     * 供 OpenCV ORB / XFeat 等真实视觉匹配引擎调用的状态机判定入口。
     */
    @Synchronized
    fun processVisualMatch(input: VisualMatchInput): DecisionOutput {
        if (!input.lensVerified) {
            return DecisionOutput(
                command = CommandType.NONE,
                geoState = if (input.gpsValid) GeoState.OUT_OF_FENCE else GeoState.GPS_LOST_UNVERIFIED,
                suppressReason = "lens_unverified",
                latencyMs = input.latencyMs
            )
        }

        val currentGeoState: GeoState
        if (input.bypassGeoFenceForIndoorTest) {
            if (state.routeId != input.routeId) {
                state = ActiveState(routeId = input.routeId)
            }
            state.garageInherited = false
            state.gpsLostSinceMs = -1L
            currentGeoState = GeoState.IN_FENCE
        } else if (input.gpsValid) {
            val dist = haversineDistanceMeters(input.lat, input.lon, input.fence.centerLat, input.fence.centerLon)
            if (dist <= input.fence.radiusMeters) {
                if (state.routeId != input.routeId) {
                    state = ActiveState(routeId = input.routeId)
                }
                state.garageInherited = false
                state.gpsLostSinceMs = -1L
                currentGeoState = GeoState.IN_FENCE
            } else if (input.indoorBeaconMatched) {
                if (state.routeId != input.routeId) {
                    state = ActiveState(routeId = input.routeId)
                }
                state.garageInherited = false
                state.gpsLostSinceMs = -1L
                currentGeoState = GeoState.INDOOR_BEACON_FENCE
            } else {
                resetSession()
                return DecisionOutput(
                    command = CommandType.NONE,
                    geoState = GeoState.OUT_OF_FENCE,
                    suppressReason = "out_of_fence",
                    latencyMs = input.latencyMs
                )
            }
        } else if (input.indoorBeaconMatched) {
            if (state.routeId != input.routeId) {
                state = ActiveState(routeId = input.routeId)
            }
            state.garageInherited = false
            state.gpsLostSinceMs = -1L
            currentGeoState = GeoState.INDOOR_BEACON_FENCE
        } else {
            if (state.routeId != input.routeId || !state.entryConfirmed || !input.allowGarageInherit) {
                return DecisionOutput(
                    command = CommandType.NONE,
                    geoState = GeoState.GPS_LOST_UNVERIFIED,
                    suppressReason = "gps_lost_unverified",
                    latencyMs = input.latencyMs
                )
            }
            if (state.gpsLostSinceMs < 0L) {
                state.gpsLostSinceMs = input.timestampMs
            }
            if ((input.timestampMs - state.gpsLostSinceMs) > input.garageInheritTimeoutMs) {
                resetSession()
                return DecisionOutput(
                    command = CommandType.NONE,
                    geoState = GeoState.GPS_LOST_UNVERIFIED,
                    suppressReason = "garage_inherit_timeout",
                    latencyMs = input.latencyMs
                )
            }
            state.garageInherited = true
            currentGeoState = GeoState.GARAGE_INHERITED
        }

        if (input.matchedLandmarkId == null || input.matchedSequenceIndex < 0) {
            val inTemporalWindow = state.lastSequenceIndex >= 0 &&
                state.lastMatchedTimestampMs >= 0L &&
                (input.timestampMs - state.lastMatchedTimestampMs) <= input.temporalWindowMs &&
                state.missedFramesSinceMatch < input.maxMissedFramesInWindow

            if (inTemporalWindow) {
                state.missedFramesSinceMatch += 1
                return DecisionOutput(
                    command = CommandType.NONE,
                    geoState = currentGeoState,
                    confidence = input.confidence,
                    matchedFrames = state.forwardStreak,
                    routeId = input.routeId,
                    routeVersion = input.routeVersion,
                    approach = input.approach,
                    suppressReason = "no_landmark_match_in_window",
                    latencyMs = input.latencyMs
                )
            }

            // 超出时序容错窗口或连续掉帧过多：重置局部序列进度，避免远期旧帧误串联
            state.progressed = false
            state.lastSequenceIndex = -1
            state.forwardStreak = 0
            state.reverseStreak = 0
            state.missedFramesSinceMatch = 0
            state.lastMatchedTimestampMs = -1L
            return DecisionOutput(
                command = CommandType.NONE,
                geoState = currentGeoState,
                confidence = input.confidence,
                routeId = input.routeId,
                routeVersion = input.routeVersion,
                approach = input.approach,
                suppressReason = "no_landmark_match",
                latencyMs = input.latencyMs
            )
        }

        return evaluateMatchedLandmark(
            timestampMs = input.timestampMs,
            currentGeoState = currentGeoState,
            routeId = input.routeId,
            routeVersion = input.routeVersion,
            approach = input.approach,
            requiredConsecutiveFrames = input.requiredConsecutiveFrames,
            cooldownMs = input.cooldownMs,
            landmarkId = input.matchedLandmarkId,
            sequenceIndex = input.matchedSequenceIndex,
            confidence = input.confidence,
            isTriggerPoint = input.isTriggerPoint,
            triggerCommand = input.triggerCommand,
            leadTimeMs = input.leadTimeMs,
            latencyMs = input.latencyMs
        )
    }

    private fun evaluateMatchedLandmark(
        timestampMs: Long,
        currentGeoState: GeoState,
        routeId: String,
        routeVersion: String,
        approach: String,
        requiredConsecutiveFrames: Int,
        cooldownMs: Long,
        landmarkId: String,
        sequenceIndex: Int,
        confidence: Double,
        isTriggerPoint: Boolean,
        triggerCommand: CommandType,
        leadTimeMs: Int,
        latencyMs: Double
    ): DecisionOutput {
        state.missedFramesSinceMatch = 0
        state.lastMatchedTimestampMs = timestampMs
        when {
            state.lastSequenceIndex < 0 -> {
                state.lastSequenceIndex = sequenceIndex
                state.forwardStreak = 1
                state.reverseStreak = 0
                if (sequenceIndex == 0) {
                    state.entryConfirmed = true
                }
            }
            sequenceIndex > state.lastSequenceIndex -> {
                state.progressed = true
                state.lastSequenceIndex = sequenceIndex
                state.forwardStreak += 1
                state.reverseStreak = 0
                if (state.forwardStreak >= 2) {
                    state.entryConfirmed = true
                }
            }
            sequenceIndex == state.lastSequenceIndex -> {
                state.forwardStreak += 1
            }
            else -> {
                state.lastSequenceIndex = sequenceIndex
                state.progressed = false
                state.reverseStreak += 1
                state.forwardStreak = 0
                state.entryConfirmed = false
                return DecisionOutput(
                    command = CommandType.NONE,
                    geoState = currentGeoState,
                    confidence = confidence,
                    routeId = routeId,
                    routeVersion = routeVersion,
                    approach = approach,
                    landmarkId = landmarkId,
                    suppressReason = "approach_mismatch",
                    latencyMs = latencyMs
                )
            }
        }

        if (state.reverseStreak > 0) {
            return DecisionOutput(
                command = CommandType.NONE,
                geoState = currentGeoState,
                confidence = confidence,
                routeId = routeId,
                routeVersion = routeVersion,
                approach = approach,
                landmarkId = landmarkId,
                suppressReason = "approach_mismatch",
                latencyMs = latencyMs
            )
        }

        if (!isTriggerPoint || triggerCommand == CommandType.NONE) {
            return DecisionOutput(
                command = CommandType.NONE,
                geoState = currentGeoState,
                confidence = confidence,
                matchedFrames = state.forwardStreak,
                routeId = routeId,
                routeVersion = routeVersion,
                approach = approach,
                landmarkId = landmarkId,
                suppressReason = "non_trigger_landmark",
                latencyMs = latencyMs
            )
        }

        if (state.forwardStreak < requiredConsecutiveFrames) {
            return DecisionOutput(
                command = CommandType.NONE,
                geoState = currentGeoState,
                confidence = confidence,
                matchedFrames = state.forwardStreak,
                routeId = routeId,
                routeVersion = routeVersion,
                approach = approach,
                landmarkId = landmarkId,
                suppressReason = "insufficient_consecutive_frames",
                latencyMs = latencyMs
            )
        }

        if (!state.progressed) {
            return DecisionOutput(geoState = currentGeoState, suppressReason = "awaiting_progress")
        }
        val consumedAt = state.consumed[sequenceIndex]
        if (consumedAt != null) {
            return DecisionOutput(
                command = CommandType.NONE,
                geoState = currentGeoState,
                confidence = confidence,
                matchedFrames = state.forwardStreak,
                routeId = routeId,
                routeVersion = routeVersion,
                approach = approach,
                landmarkId = landmarkId,
                suppressReason = if (timestampMs - consumedAt < cooldownMs) "cooldown_active" else "already_announced",
                latencyMs = latencyMs
            )
        }

        state.consumed[sequenceIndex] = timestampMs
        return DecisionOutput(
            command = triggerCommand,
            geoState = currentGeoState,
            confidence = confidence,
            matchedFrames = state.forwardStreak,
            leadTimeMs = leadTimeMs,
            routeId = routeId,
            routeVersion = routeVersion,
            approach = approach,
            landmarkId = landmarkId,
            suppressReason = "",
            latencyMs = latencyMs
        )
    }

    private fun findMatchingFenceRoute(lat: Double, lon: Double, lens: LensType): RouteDefinition? {
        var bestRoute: RouteDefinition? = null
        var bestDist = Double.MAX_VALUE
        for (route in routes) {
            if (lens !in route.verifiedLenses) continue
            val dist = haversineDistanceMeters(lat, lon, route.fence.centerLat, route.fence.centerLon)
            if (dist <= route.fence.radiusMeters && dist < bestDist) {
                bestDist = dist
                bestRoute = route
            }
        }
        return bestRoute
    }

    companion object {
        private const val EARTH_RADIUS_METERS = 6_371_000.0
        private const val MIN_MATCH_SIMILARITY = 0.78

        fun haversineDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return EARTH_RADIUS_METERS * c
        }

        fun runAcceptanceSelfCheck(): List<SelfCheckResult> {
            val sm = VisionStateMachine()
            val results = mutableListOf<SelfCheckResult>()

            // TC-01
            sm.resetSession()
            sm.processFrame(FrameInput(1000L, FrameSignatureAnalyzer.makeSyntheticSignature(20, 2), LensType.LENS_1X, true, true, 31.2304, 121.4737))
            val tc01 = sm.processFrame(FrameInput(1200L, FrameSignatureAnalyzer.makeSyntheticSignature(100, 1), LensType.LENS_1X, true, true, 31.2304, 121.4737))
            results += SelfCheckResult(
                "TC-01",
                "熟悉入口正常进入（小区东门）",
                tc01.command == CommandType.LEFT_TURN && tc01.geoState == GeoState.IN_FENCE,
                "输出=${tc01.command.wireName}, 地理=${tc01.geoState.labelZh}, 帧数=${tc01.matchedFrames}"
            )

            // TC-02
            sm.resetSession()
            sm.processFrame(FrameInput(10_000L, FrameSignatureAnalyzer.makeSyntheticSignature(10, 3), LensType.LENS_1X, true, true, 31.2400, 121.4800))
            sm.processFrame(FrameInput(10_500L, FrameSignatureAnalyzer.makeSyntheticSignature(70, 2), LensType.LENS_1X, true, true, 31.2400, 121.4800))
            val tc02 = sm.processFrame(FrameInput(12_000L, FrameSignatureAnalyzer.makeSyntheticSignature(150, 1), LensType.LENS_1X, true, false))
            results += SelfCheckResult(
                "TC-02",
                "入库后 GPS 失锁继承",
                tc02.command == CommandType.RIGHT_TURN && tc02.geoState == GeoState.GARAGE_INHERITED,
                "输出=${tc02.command.wireName}, 地理=${tc02.geoState.labelZh}"
            )

            // TC-03
            sm.resetSession()
            sm.processFrame(FrameInput(20_000L, FrameSignatureAnalyzer.makeSyntheticSignature(100, 1), LensType.LENS_1X, true, true, 31.2304, 121.4737))
            val tc03 = sm.processFrame(FrameInput(20_500L, FrameSignatureAnalyzer.makeSyntheticSignature(20, 2), LensType.LENS_1X, true, true, 31.2304, 121.4737))
            results += SelfCheckResult(
                "TC-03",
                "反方向经过同一入口",
                tc03.command == CommandType.NONE && tc03.suppressReason == "approach_mismatch",
                "输出=${tc03.command.wireName}, 拦截=${tc03.suppressReason}"
            )

            // TC-04
            sm.resetSession()
            val tc04 = sm.processFrame(FrameInput(30_000L, FrameSignatureAnalyzer.makeSyntheticSignature(150, 1), LensType.LENS_1X, true, true, 31.5000, 121.9000))
            results += SelfCheckResult(
                "TC-04",
                "围栏外相似柱号",
                tc04.command == CommandType.NONE && tc04.suppressReason == "out_of_fence",
                "输出=${tc04.command.wireName}, 拦截=${tc04.suppressReason}"
            )

            // TC-05
            sm.resetSession()
            val tc05 = sm.processFrame(FrameInput(40_000L, FrameSignatureAnalyzer.makeSyntheticSignature(150, 1), LensType.LENS_1X, true, false))
            results += SelfCheckResult(
                "TC-05",
                "地库未知点冷启动",
                tc05.command == CommandType.NONE && tc05.suppressReason == "gps_lost_unverified",
                "输出=${tc05.command.wireName}, 拦截=${tc05.suppressReason}"
            )

            // TC-06
            sm.resetSession()
            val tc06 = sm.processFrame(FrameInput(50_000L, FrameSignatureAnalyzer.makeSyntheticSignature(100, 1), LensType.LENS_0_5X, false, true, 31.2304, 121.4737))
            results += SelfCheckResult(
                "TC-06",
                "切换到未验证镜头 (0.5x)",
                tc06.command == CommandType.NONE && tc06.suppressReason == "lens_unverified",
                "输出=${tc06.command.wireName}, 拦截=${tc06.suppressReason}"
            )

            return results
        }
    }
}


internal data class SequenceProgress(val index: Int, val misses: Int, val streak: Int, val progressed: Boolean)
