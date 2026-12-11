package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.recorder.CaptureSignalIds
import com.tsl.fsd.visionlab.recorder.CaptureTimeline
import com.tsl.fsd.visionlab.recorder.DatasetCapture
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class DatasetCaptureTest {
    @get:Rule
    val folders = TemporaryFolder()

    @Test
    fun manifestContainsPlaybackClockAndSignalScheme() {
        val timeline = CaptureTimeline(1_000).apply { recordProgress(1_900, 400) }
        val manifest = DatasetCapture.buildManifest(timeline, 1_000, 2_500, 800, "original", true, false)

        assertEquals(1, manifest.getInt("schema_version"))
        assertEquals("elapsed_realtime_ns", manifest.getString("clock"))
        assertEquals("video.mp4", manifest.getString("video_file"))
        assertEquals("telemetry.jsonl", manifest.getString("telemetry_file"))
        assertEquals(1_500L, manifest.getLong("video_zero_elapsed_ns"))
        assertEquals(800L, manifest.getLong("video_duration_ns"))
        assertEquals(1, manifest.getInt("anchor_count"))
        assertTrue(manifest.getBoolean("alignment_approximate"))
        assertEquals("install_hmac_sha256_v1", manifest.getString("signal_id_scheme"))
        assertTrue(manifest.getBoolean("wifi_enabled"))
        assertFalse(manifest.getBoolean("ble_enabled"))
    }

    @Test
    fun exportIncludesOnlyTheThreeCaptureFilesAndPreservesTheirBytes() {
        val session = folders.newFolder()
        val capture = mapOf(
            "manifest.json" to "{}".toByteArray(),
            "telemetry.jsonl" to "{\"kind\":\"wifi\"}\n".toByteArray(),
            "video.mp4" to byteArrayOf(0, 1, -1)
        )
        capture.forEach { (name, bytes) -> File(session, name).writeBytes(bytes) }
        File(session, "capture_signal_key").writeText("excluded")
        val output = folders.newFile("capture.zip")

        DatasetCapture.writeBundle(session, output.outputStream())

        ZipFile(output).use { zip ->
            assertEquals(capture.keys, zip.entries().toList().map { it.name }.toSet())
            capture.forEach { (name, expected) ->
                assertArrayEquals(expected, zip.getInputStream(zip.getEntry(name)).use { it.readBytes() })
            }
        }
    }

    @Test
    fun signalIdsAreStableAcrossSessionsAndScopedToInstallationAndRadio() {
        val firstInstallation = folders.newFolder()
        val otherInstallation = folders.newFolder()
        val address = "A0:00:00:00:00:B1"
        val first = CaptureSignalIds.load(firstInstallation)
        val firstWifi = first.identify("wifi", address)

        assertTrue(firstWifi.matches(Regex("[0-9a-f]{24}")))
        assertEquals(firstWifi, CaptureSignalIds.load(firstInstallation).identify("wifi", address.lowercase()))
        assertNotEquals(firstWifi, first.identify("ble", address))
        assertNotEquals(firstWifi, CaptureSignalIds.load(otherInstallation).identify("wifi", address))
    }
}
