package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.gateway.Esp32BridgeCodec
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.model.NavigationCommandEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class Esp32BridgeCodecTest {
    @Test
    fun encodes13ByteFrameWithSofDryRunAndValidCrc() {
        val event = NavigationCommandEvent(
            seq = 0x0402L, // 1026
            timestampMs = 1765267200123L,
            routeId = "company_b2_east",
            routeVersion = "v1.2-verified",
            approach = "south_to_north",
            lens = LensType.LENS_1X,
            command = CommandType.LEFT_TURN,
            confidence = 0.94,
            matchedFrames = 6,
            leadTimeMs = 2500,
            dryRun = true
        )

        val frame = Esp32BridgeCodec.encodeCommandFrame(event)
        assertEquals(13, frame.size)
        assertEquals(0xAA.toByte(), frame[0])
        assertEquals(0x55.toByte(), frame[1])
        assertEquals(0x01.toByte(), frame[2]) // VER
        assertEquals(Esp32BridgeCodec.TYPE_CMD, frame[3])
        assertEquals(0x02.toByte(), frame[4]) // SEQ low
        assertEquals(0x04.toByte(), frame[5]) // SEQ high
        assertEquals(0x01.toByte(), frame[6]) // LEFT_TURN
        assertEquals(0x01.toByte(), frame[7]) // FLAGS bit0 DRY_RUN = 1
        assertEquals(94.toByte(), frame[8]) // CONF = 94%
        assertEquals(0xC4.toByte(), frame[9]) // 2500 = 0x09C4 low
        assertEquals(0x09.toByte(), frame[10]) // 2500 high

        val expectedCrc = Esp32BridgeCodec.crc16CcittFalse(frame, start = 2, endExclusive = 11)
        val actualCrc = (frame[11].toInt() and 0xFF) or ((frame[12].toInt() and 0xFF) shl 8)
        assertEquals(expectedCrc, actualCrc)
    }

    @Test
    fun dryRunFalseClearsBitZero() {
        val event = NavigationCommandEvent(
            seq = 10L,
            timestampMs = 1000L,
            routeId = "home_east",
            routeVersion = "v1.0-verified",
            approach = "south_to_north",
            lens = LensType.LENS_1X,
            command = CommandType.RIGHT_TURN,
            confidence = 0.88,
            matchedFrames = 4,
            leadTimeMs = 2000,
            dryRun = false
        )
        val frame = Esp32BridgeCodec.encodeCommandFrame(event)
        assertEquals(0x00.toByte(), frame[7])
        assertEquals(0x02.toByte(), frame[6])
    }
}
