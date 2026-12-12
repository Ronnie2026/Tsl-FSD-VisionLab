package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.recorder.CalibrationPlan
import com.tsl.fsd.visionlab.recorder.VideoIdentity
import org.junit.Assert.*
import org.junit.Test

class CalibrationPlanTest {
    @Test fun pcFingerprintMatchesEvenAcrossChunkBoundary() {
        val bytes = ByteArray(4 * 1024 * 1024 + 1)
        bytes[bytes.lastIndex] = 120
        assertEquals("vl1:5d090738d3950a5454a2f643223c44136d6c42662ef3cf8c62511faae3a059b5",
            VideoIdentity.fingerprint(bytes.inputStream()))
    }

    @Test fun duplicateNotesKeepIndependentTimesAndIds() {
        val mark = LabelEntry.parseFromJsonString("""[{"videoSeconds":3,"direction":"左转","landmark_note":"柱","video_fingerprint":"vl1:test"}]""").single()
        val frames = CalibrationPlan.frames(listOf(mark.copy(videoSeconds = 8.0), mark))
        assertEquals(listOf(1.0, 3.0, 6.0, 8.0), frames.map { it.videoSeconds })
        assertEquals(4, frames.map { CalibrationPlan.id("p", it.videoSeconds!!) }.distinct().size)
        assertEquals("vl1:test", LabelEntry.parseFromJsonString(LabelEntry.listToJsonString(frames)).first().videoFingerprint)
        assertTrue(runCatching { CalibrationPlan.frames(listOf(mark, mark)) }.isFailure)
    }
}
