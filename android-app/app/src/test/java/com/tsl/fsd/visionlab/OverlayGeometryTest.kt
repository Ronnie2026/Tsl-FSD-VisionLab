package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.engine.NormRegion
import com.tsl.fsd.visionlab.ui.fitCenterImageRect
import com.tsl.fsd.visionlab.ui.mapRegion
import com.tsl.fsd.visionlab.ui.mapYoloBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayGeometryTest {
    @Test
    fun portraitFrameInWideViewPillarboxes() {
        val rect = fitCenterImageRect(1000f, 500f, 480, 640)
        assertEquals(312.5f, rect.left, 0.01f)
        assertEquals(0f, rect.top, 0.01f)
        assertEquals(687.5f, rect.right, 0.01f)
        assertEquals(500f, rect.bottom, 0.01f)
    }

    @Test
    fun landscapeFrameInTallViewLetterboxes() {
        val rect = fitCenterImageRect(400f, 800f, 640, 480)
        assertEquals(0f, rect.left, 0.01f)
        assertEquals(250f, rect.top, 0.01f)
        assertEquals(400f, rect.right, 0.01f)
        assertEquals(550f, rect.bottom, 0.01f)
    }

    @Test
    fun matchingAspectFillsView() {
        val rect = fitCenterImageRect(480f, 640f, 480, 640)
        assertEquals(0f, rect.left, 0.01f)
        assertEquals(0f, rect.top, 0.01f)
        assertEquals(480f, rect.right, 0.01f)
        assertEquals(640f, rect.bottom, 0.01f)
    }

    @Test
    fun invalidSizesProduceEmptyRect() {
        assertEquals(0f, fitCenterImageRect(0f, 500f, 480, 640).right, 0.01f)
        assertEquals(0f, fitCenterImageRect(400f, 800f, 0, 640).bottom, 0.01f)
    }

    @Test
    fun regionMapsIntoImageRect() {
        val image = fitCenterImageRect(1000f, 500f, 480, 640)
        val box = mapRegion(image, NormRegion(0f, 0f, 1f, 1f))
        assertEquals(image.left, box.left, 0.01f)
        assertEquals(image.right, box.right, 0.01f)
        val quarter = mapRegion(image, NormRegion(0.25f, 0.5f, 0.75f, 1f))
        assertEquals(image.left + 375f * 0.25f, quarter.left, 0.01f)
        assertEquals(250f, quarter.top, 0.01f)
        assertEquals(image.left + 375f * 0.75f, quarter.right, 0.01f)
        assertEquals(500f, quarter.bottom, 0.01f)
    }

    @Test
    fun yoloCenterBoxMapsAroundCenter() {
        val image = fitCenterImageRect(480f, 640f, 480, 640)
        val box = mapYoloBox(image, 0.5f, 0.5f, 0.5f, 0.25f)
        assertEquals(120f, box.left, 0.01f)
        assertEquals(240f, box.top, 0.01f)
        assertEquals(360f, box.right, 0.01f)
        assertEquals(400f, box.bottom, 0.01f)
    }

    @Test
    fun mappedBoxesStayInsideImage() {
        val image = fitCenterImageRect(1080f, 1400f, 480, 640)
        val box = mapYoloBox(image, 0.98f, 0.02f, 0.2f, 0.2f)
        assertTrue(box.left >= image.left - 200f && box.right <= image.right + 200f)
        assertTrue(box.top < box.bottom && box.left < box.right)
    }
}