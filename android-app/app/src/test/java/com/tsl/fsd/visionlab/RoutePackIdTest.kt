package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.recorder.RoutePackStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class RoutePackIdTest {
    @Test
    fun sameRouteWithDifferentApproachesProducesDistinctPackIds() {
        val southToNorth = RoutePackStore.buildPackId("home_east", "南向北", LensType.LENS_1X)
        val northToSouth = RoutePackStore.buildPackId("home_east", "北向南", LensType.LENS_1X)
        val southNight = RoutePackStore.buildPackId("home_east", "南向北", LensType.LENS_1X, "夜间")
        val ultraWide = RoutePackStore.buildPackId("home_east", "南向北", LensType.LENS_0_5X)

        assertNotEquals(southToNorth, northToSouth)
        assertNotEquals(southToNorth, southNight)
        assertNotEquals(southToNorth, ultraWide)
    }

    @Test
    fun identicalRouteApproachAndLensProducesDeterministicPackId() {
        val a = RoutePackStore.buildPackId("company_b2", "进地库", LensType.LENS_1X)
        val b = RoutePackStore.buildPackId("company_b2", "进地库", LensType.LENS_1X)
        assertEquals(a, b)
    }
}
