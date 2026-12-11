package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.recorder.CaptureReferences
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CaptureReferencesTest {
    @get:Rule val folders = TemporaryFolder()

    @Test
    fun replayUsesVideoTimeAndStopsShowingRemovedOrExpiredReferences() {
        val capture = folders.newFolder()
        File(capture, "manifest.json").writeText(
            """{"clock":"elapsed_realtime_ns","video_zero_elapsed_ns":5000000000,"gps_enabled":true,"wifi_enabled":true,"ble_enabled":true}"""
        )
        File(capture, "telemetry.jsonl").writeText(
            """
            {"kind":"ble","elapsed_ns":8000000000,"signal_id":"known","rssi_dbm":-62}
            {"kind":"location","elapsed_ns":6500000000,"lat_deg":31.2,"lon_deg":121.3}
            {"kind":"wifi","elapsed_ns":7000000000,"signal_id":"known","rssi_dbm":-70}
            {"kind":"ble","elapsed_ns":6000000000,"signal_id":"known","rssi_dbm":-80}
            """.trimIndent()
        )
        val references = CaptureReferences.load(capture)

        assertNull(references.locationAt(1_000))
        assertEquals(31.2, references.locationAt(1_500)?.latitude ?: 0.0, 0.0001)
        assertNull(references.locationAt(6_501))

        assertEquals(listOf(-80), references.radiosAt(1_000, emptySet()).map { it.dbm })
        assertEquals(listOf(-62, -70), references.radiosAt(3_000, emptySet()).map { it.dbm })
        assertEquals(listOf("wifi:known"), references.radiosAt(3_000, setOf("ble:known")).map { it.key })
        assertEquals(listOf("wifi:known"), references.radiosAt(6_001, emptySet()).map { it.key })
        assertTrue(references.radiosAt(37_001, emptySet()).isEmpty())
    }
}
