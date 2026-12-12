package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.engine.*
import com.tsl.fsd.visionlab.model.*
import org.junit.Assert.*
import org.junit.Test

class RouteSelectionTest {
    private fun view(id: String, route: String, score: Double, cmd: CommandType = CommandType.LEFT_TURN) =
        MultiPackMatchInput(id, emptyList(), route) to HybridMatchDetail(
            id, 16, 21, 0, 0.0, 0.0, score, "column", 2, true, cmd, 2500, "ORB")

    @Test fun multipleViewsVoteOnce() {
        val views = listOf(view("east","garage",0.8), view("south","garage",0.82), view("west","exit",0.53))
        assertEquals(listOf("south","west"), RouteSelection.rank(views).map { it.first.packId })
        assertFalse(RouteSelection.conflicts(views, 0.08))
    }

    @Test fun incompatibleDirectionsStaySilentEvenWithinOneRoute() {
        val views = listOf(view("a","g",0.8), view("b","g",0.82,CommandType.RIGHT_TURN))
        assertTrue(RouteSelection.conflicts(views, 0.08))
        assertTrue(RouteSelection.conflicts(listOf(view("a","g",0.8),view("b","h",0.81)),0.08))
    }

    private fun input(index: Int, ms: Long, trigger: Boolean = true, route: String = "a") =
        VisualMatchInput(timestampMs = ms, lens = LensType.LENS_1X, lensVerified = true,
            gpsValid = true, routeId = route, routeVersion = "1", approach = "in", allowGarageInherit = false,
            fence = GeoFence(0.0,0.0,150.0), matchedLandmarkId = "same note", matchedSequenceIndex = index,
            confidence = 0.9, isTriggerPoint = trigger, triggerCommand = CommandType.LEFT_TURN, leadTimeMs = 0)

    @Test fun stationaryFramesAndCrossViewIndicesDoNotAdvance() {
        val machine = VisionStateMachine()
        repeat(20) { assertEquals(CommandType.NONE, machine.processVisualMatch(input(2, it * 250L)).command) }
        assertEquals(CommandType.NONE, machine.processVisualMatch(input(3, 5100, route = "b")).command)
    }

    @Test fun separateTurnsAreIndependentAndConsumedUntilExit() {
        val machine = VisionStateMachine()
        machine.processVisualMatch(input(0, 0, false))
        assertEquals(CommandType.LEFT_TURN, machine.processVisualMatch(input(1, 300)).command)
        assertEquals(CommandType.LEFT_TURN, machine.processVisualMatch(input(2, 600)).command)
        assertEquals(CommandType.NONE, machine.processVisualMatch(input(2, 12500)).command)
    }

    @Test fun keepActiveViewOnlyForCloseCompatibleMatches() {
        val current = view("east","garage",0.8)
        val near = view("north","garage",0.82)
        val far = view("north","garage",0.9)
        assertEquals(current, RouteSelection.stableWinner(listOf(current, near), near, "east"))
        assertEquals(far, RouteSelection.stableWinner(listOf(current, far), far, "east"))
        val rival = view("north","exit",0.82)
        assertEquals(rival, RouteSelection.stableWinner(listOf(current, rival), rival, "east"))
    }

    @Test fun thermalBudgetCapsHighPowerModes() {
        val high = VisionBackendMode.DL_PRIMARY
        assertEquals(high, InferenceBudget().mode(high))
        assertEquals(130L, InferenceBudget().interval(high))
        assertFalse(InferenceBudget(moderate = true).allowDetection)
        assertEquals(400L, InferenceBudget(moderate = true).interval(high))
        assertEquals(VisionBackendMode.ORB_ONLY, InferenceBudget(severe = true).mode(high))
        assertEquals(650L, InferenceBudget(severe = true).interval(high))
    }

    @Test fun sameSceneCanBeRecognizedByDifferentRoutes() {
        fun plan(id: String, cmd: CommandType) = view(id, id, 0.88, cmd).let {
            it.first.copy(sceneKey = "home") to it.second
        }
        val east = plan("east", CommandType.LEFT_TURN)
        val south = plan("south", CommandType.LEFT_TURN)
        assertEquals(1, RouteSelection.rank(listOf(east, south)).size)
        assertFalse(RouteSelection.conflicts(listOf(east, south), 0.08))
        assertTrue(RouteSelection.conflicts(listOf(east, plan("west", CommandType.RIGHT_TURN)), 0.08))
        assertTrue(RouteSelection.conflicts(listOf(east, view("other","other",0.86)), 0.08))
    }
}
