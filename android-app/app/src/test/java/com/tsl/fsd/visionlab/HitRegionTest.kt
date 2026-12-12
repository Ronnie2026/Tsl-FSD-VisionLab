package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.engine.inlierRegion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HitRegionTest {
    private val points = listOf(
        100f to 200f,
        200f to 100f,
        300f to 400f,
        400f to 300f,
        470f to 630f
    )

    @Test
    fun boundingBoxUsesOnlyInliers() {
        val mask = byteArrayOf(1, 1, 1, 1, 0)
        val region = inlierRegion(points, mask, 480, 640)!!
        assertEquals(100f / 480f, region.left, 1e-4f)
        assertEquals(100f / 640f, region.top, 1e-4f)
        assertEquals(400f / 480f, region.right, 1e-4f)
        assertEquals(400f / 640f, region.bottom, 1e-4f)
    }

    @Test
    fun tooFewInliersGivesNoRegion() {
        assertNull(inlierRegion(points, byteArrayOf(1, 1, 1, 0, 0), 480, 640))
        assertNull(inlierRegion(points, ByteArray(5), 480, 640))
    }

    @Test
    fun invalidFrameGivesNoRegion() {
        assertNull(inlierRegion(points, byteArrayOf(1, 1, 1, 1, 1), 0, 640))
        assertNull(inlierRegion(points, byteArrayOf(1, 1, 1, 1, 1), 480, 0))
    }

    @Test
    fun coordinatesClampToUnitRange() {
        val region = inlierRegion(
            listOf(-50f to -20f, 0f to 0f, 500f to 700f, 480f to 640f),
            byteArrayOf(1, 1, 1, 1),
            480,
            640
        )!!
        assertEquals(0f, region.left, 1e-4f)
        assertEquals(0f, region.top, 1e-4f)
        assertEquals(1f, region.right, 1e-4f)
        assertEquals(1f, region.bottom, 1e-4f)
    }

    @Test
    fun shortMaskIsTolerated() {
        val region = inlierRegion(points, byteArrayOf(1, 1, 1, 1), 480, 640)!!
        assertEquals(400f / 480f, region.right, 1e-4f)
    }
}