package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.engine.FrameInput
import com.tsl.fsd.visionlab.engine.FrameSignatureAnalyzer
import com.tsl.fsd.visionlab.engine.VisionStateMachine
import com.tsl.fsd.visionlab.engine.VisualMatchInput
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoFence
import com.tsl.fsd.visionlab.model.GeoState
import com.tsl.fsd.visionlab.model.LensType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisionStateMachineTest {
    @Test
    fun acceptanceSelfCheckCoversAllSixScenarios() {
        val results = VisionStateMachine.runAcceptanceSelfCheck()
        assertEquals(6, results.size)
        results.forEach { r ->
            assertTrue("${r.caseId} failed: ${r.detail}", r.passed)
        }
    }

    @Test
    fun cooldownLockPreventsRepeatedTriggerWithinWindow() {
        val sm = VisionStateMachine()
        sm.processFrame(
            FrameInput(
                timestampMs = 1_000L,
                signature = FrameSignatureAnalyzer.makeSyntheticSignature(20, 2),
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = true,
                lat = 31.2304,
                lon = 121.4737
            )
        )
        val firstTrigger = sm.processFrame(
            FrameInput(
                timestampMs = 1_200L,
                signature = FrameSignatureAnalyzer.makeSyntheticSignature(100, 1),
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = true,
                lat = 31.2304,
                lon = 121.4737
            )
        )
        assertEquals(CommandType.LEFT_TURN, firstTrigger.command)
        assertEquals(GeoState.IN_FENCE, firstTrigger.geoState)

        val blockedInCooldown = sm.processFrame(
            FrameInput(
                timestampMs = 2_000L,
                signature = FrameSignatureAnalyzer.makeSyntheticSignature(100, 1),
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = true,
                lat = 31.2304,
                lon = 121.4737
            )
        )
        assertEquals(CommandType.NONE, blockedInCooldown.command)
        assertEquals("cooldown_active", blockedInCooldown.suppressReason)
    }

    @Test
    fun visualMatchTriggersForwardAndBlocksReverseApproach() {
        val sm = VisionStateMachine()
        val fence = GeoFence(31.2304, 121.4737, 150.0)

        val step1 = sm.processVisualMatch(
            VisualMatchInput(
                timestampMs = 1_000L,
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = false,
                bypassGeoFenceForIndoorTest = true,
                routeId = "orb_test",
                routeVersion = "v1.0-orb-local",
                approach = "南向北",
                allowGarageInherit = false,
                fence = fence,
                matchedLandmarkId = "entry_0",
                matchedSequenceIndex = 0,
                confidence = 0.85,
                isTriggerPoint = false,
                triggerCommand = CommandType.NONE,
                leadTimeMs = 0
            )
        )
        assertEquals(CommandType.NONE, step1.command)

        val step2 = sm.processVisualMatch(
            VisualMatchInput(
                timestampMs = 1_300L,
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = false,
                bypassGeoFenceForIndoorTest = true,
                routeId = "orb_test",
                routeVersion = "v1.0-orb-local",
                approach = "南向北",
                allowGarageInherit = false,
                fence = fence,
                matchedLandmarkId = "turn_1",
                matchedSequenceIndex = 1,
                confidence = 0.92,
                isTriggerPoint = true,
                triggerCommand = CommandType.RIGHT_TURN,
                leadTimeMs = 2500
            )
        )
        assertEquals(CommandType.RIGHT_TURN, step2.command)

        // 反方向逆序回到 entry_0 必须拦截
        sm.resetSession()
        sm.processVisualMatch(
            VisualMatchInput(
                timestampMs = 20_000L,
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = true,
                lat = 31.2304,
                lon = 121.4737,
                routeId = "orb_test",
                routeVersion = "v1.0-orb-local",
                approach = "南向北",
                allowGarageInherit = false,
                fence = fence,
                matchedLandmarkId = "turn_1",
                matchedSequenceIndex = 1,
                confidence = 0.92,
                isTriggerPoint = true,
                triggerCommand = CommandType.RIGHT_TURN,
                leadTimeMs = 2500
            )
        )
        val rev = sm.processVisualMatch(
            VisualMatchInput(
                timestampMs = 20_300L,
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = true,
                lat = 31.2304,
                lon = 121.4737,
                routeId = "orb_test",
                routeVersion = "v1.0-orb-local",
                approach = "南向北",
                allowGarageInherit = false,
                fence = fence,
                matchedLandmarkId = "entry_0",
                matchedSequenceIndex = 0,
                confidence = 0.85,
                isTriggerPoint = false,
                triggerCommand = CommandType.NONE,
                leadTimeMs = 0
            )
        )
        assertEquals(CommandType.NONE, rev.command)
        assertEquals("approach_mismatch", rev.suppressReason)
    }

    @Test
    fun indoorBeaconFenceActivatesWithoutGpsAndTriggersForwardTurn() {
        val sm = VisionStateMachine()
        val fence = GeoFence(31.2304, 121.4737, 150.0)

        val step1 = sm.processVisualMatch(
            VisualMatchInput(
                timestampMs = 1_000L,
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = false,
                indoorBeaconMatched = true,
                routeId = "garage_exit",
                routeVersion = "v1.0-orb-local",
                approach = "出地库",
                allowGarageInherit = false,
                fence = fence,
                matchedLandmarkId = "slot_0",
                matchedSequenceIndex = 0,
                confidence = 0.88,
                isTriggerPoint = false,
                triggerCommand = CommandType.NONE,
                leadTimeMs = 0
            )
        )
        assertEquals(GeoState.INDOOR_BEACON_FENCE, step1.geoState)
        assertEquals(CommandType.NONE, step1.command)

        val step2 = sm.processVisualMatch(
            VisualMatchInput(
                timestampMs = 1_400L,
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = false,
                indoorBeaconMatched = true,
                routeId = "garage_exit",
                routeVersion = "v1.0-orb-local",
                approach = "出地库",
                allowGarageInherit = false,
                fence = fence,
                matchedLandmarkId = "exit_turn",
                matchedSequenceIndex = 1,
                confidence = 0.93,
                isTriggerPoint = true,
                triggerCommand = CommandType.LEFT_TURN,
                leadTimeMs = 2400
            )
        )
        assertEquals(GeoState.INDOOR_BEACON_FENCE, step2.geoState)
        assertEquals(CommandType.LEFT_TURN, step2.command)
    }

    @Test
    fun temporalWindowToleratesBriefOcclusionAndResetsAfterExpiry() {
        val sm = VisionStateMachine()
        val fence = GeoFence(31.2304, 121.4737, 150.0)
        val logicalKey = "home_east::南向北"

        // 1. 命中入口 (seq=0)
        val s0 = sm.processVisualMatch(
            VisualMatchInput(
                timestampMs = 1_000L,
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = true,
                lat = 31.2304,
                lon = 121.4737,
                routeId = logicalKey,
                routeVersion = "v1.0-orb-local",
                approach = "南向北",
                allowGarageInherit = false,
                fence = fence,
                matchedLandmarkId = "entry_0",
                matchedSequenceIndex = 0,
                confidence = 0.9,
                isTriggerPoint = false,
                triggerCommand = CommandType.NONE,
                leadTimeMs = 0
            )
        )
        assertEquals(CommandType.NONE, s0.command)

        // 2. 中途被前车遮挡掉帧 2 次（5s 窗口内，不断链）
        for (missTs in listOf(1_500L, 2_000L)) {
            val miss = sm.processVisualMatch(
                VisualMatchInput(
                    timestampMs = missTs,
                    lens = LensType.LENS_1X,
                    lensVerified = true,
                    gpsValid = true,
                    lat = 31.2304,
                    lon = 121.4737,
                    routeId = logicalKey,
                    routeVersion = "v1.0-orb-local",
                    approach = "南向北",
                    allowGarageInherit = false,
                    fence = fence,
                    matchedLandmarkId = null,
                    matchedSequenceIndex = -1,
                    confidence = 0.0,
                    isTriggerPoint = false,
                    triggerCommand = CommandType.NONE,
                    leadTimeMs = 0
                )
            )
            assertEquals("no_landmark_match_in_window", miss.suppressReason)
        }

        // 3. 窗口内重新命中触发点 (seq=1) -> 仍能触发左转（白天/夜间共享同一 logicalKey 无缝接力）
        val s1 = sm.processVisualMatch(
            VisualMatchInput(
                timestampMs = 2_600L,
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = true,
                lat = 31.2304,
                lon = 121.4737,
                routeId = logicalKey,
                routeVersion = "v1.0-orb-local",
                approach = "南向北",
                allowGarageInherit = false,
                fence = fence,
                matchedLandmarkId = "turn_1_night",
                matchedSequenceIndex = 1,
                confidence = 0.91,
                isTriggerPoint = true,
                triggerCommand = CommandType.LEFT_TURN,
                leadTimeMs = 2500
            )
        )
        assertEquals(CommandType.LEFT_TURN, s1.command)
        assertEquals(2, s1.matchedFrames)

        // 4. 超过 5 秒未命中窗口后，旧进度必须清零，不能和远期单帧误串联
        sm.resetSession()
        sm.processVisualMatch(
            VisualMatchInput(
                timestampMs = 10_000L,
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = true,
                lat = 31.2304,
                lon = 121.4737,
                routeId = logicalKey,
                routeVersion = "v1.0-orb-local",
                approach = "南向北",
                allowGarageInherit = false,
                fence = fence,
                matchedLandmarkId = "entry_0",
                matchedSequenceIndex = 0,
                confidence = 0.9,
                isTriggerPoint = false,
                triggerCommand = CommandType.NONE,
                leadTimeMs = 0
            )
        )
        val expired = sm.processVisualMatch(
            VisualMatchInput(
                timestampMs = 16_500L, // > 5000ms
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = true,
                lat = 31.2304,
                lon = 121.4737,
                routeId = logicalKey,
                routeVersion = "v1.0-orb-local",
                approach = "南向北",
                allowGarageInherit = false,
                fence = fence,
                matchedLandmarkId = null,
                matchedSequenceIndex = -1,
                confidence = 0.0,
                isTriggerPoint = false,
                triggerCommand = CommandType.NONE,
                leadTimeMs = 0
            )
        )
        assertEquals("no_landmark_match", expired.suppressReason)
        assertEquals(0, expired.matchedFrames)
    }
}
