package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.camera.LensCandidate
import com.tsl.fsd.visionlab.camera.UltraWideChoice
import com.tsl.fsd.visionlab.camera.chooseUltraWide
import com.tsl.fsd.visionlab.camera.horizontalFovOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LensCameraResolverTest {
    @Test
    fun prefersLogicalZoomWhenCameraSupportsBelow1x() {
        val choice = chooseUltraWide(
            minZoomRatio = 0.6f,
            baselineFov = 1.2,
            candidates = listOf(LensCandidate(2.0, logicalCameraId = "2"))
        )
        assertEquals(UltraWideChoice.Zoom(0.6f), choice)
    }

    @Test
    fun zoomClampsToHalfWhenMinZoomIsLower() {
        val choice = chooseUltraWide(0.3f, null, emptyList())
        assertEquals(UltraWideChoice.Zoom(0.5f), choice)
    }

    @Test
    fun picksWidestAuxLogicalCamera() {
        val choice = chooseUltraWide(
            minZoomRatio = 1f,
            baselineFov = 1.0,
            candidates = listOf(
                LensCandidate(1.1, logicalCameraId = "tele"),
                LensCandidate(1.9, logicalCameraId = "ultrawide")
            )
        )
        assertEquals(UltraWideChoice.AuxCamera("ultrawide", null), choice)
    }

    @Test
    fun picksPhysicalUltraWideWhenNoAuxLogicalCamera() {
        val choice = chooseUltraWide(
            minZoomRatio = 1f,
            baselineFov = 1.0,
            candidates = listOf(LensCandidate(1.8, physicalCameraId = "3"))
        )
        assertEquals(UltraWideChoice.AuxCamera(null, "3"), choice)
    }

    @Test
    fun rejectsCandidateOnlyMarginallyWider() {
        val choice = chooseUltraWide(1f, 1.0, listOf(LensCandidate(1.1, logicalCameraId = "2")))
        assertEquals(UltraWideChoice.Unavailable, choice)
    }

    @Test
    fun unavailableWithoutCandidatesOrBaseline() {
        assertEquals(UltraWideChoice.Unavailable, chooseUltraWide(1f, 1.0, emptyList()))
        assertEquals(UltraWideChoice.Unavailable, chooseUltraWide(1f, null, listOf(LensCandidate(2.0, logicalCameraId = "2"))))
    }

    @Test
    fun fovWidensWithShorterFocalLength() {
        val wide = horizontalFovOf(floatArrayOf(2.0f), 6.0f)
        val ultraWide = horizontalFovOf(floatArrayOf(1.0f), 6.0f)
        assertTrue(wide != null && ultraWide != null && ultraWide > wide)
    }

    @Test
    fun fovRejectsInvalidInputs() {
        assertNull(horizontalFovOf(null, 6.0f))
        assertNull(horizontalFovOf(floatArrayOf(0f), 6.0f))
        assertNull(horizontalFovOf(floatArrayOf(2.0f), 0f))
    }
}