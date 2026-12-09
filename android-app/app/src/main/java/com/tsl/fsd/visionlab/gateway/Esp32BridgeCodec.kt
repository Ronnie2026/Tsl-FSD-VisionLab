package com.tsl.fsd.visionlab.gateway

import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.NavigationCommandEvent
import kotlin.math.roundToInt

/**
 * 严格遵循 protocol/esp32-bridge-frame.md 的 13 字节二进制帧编码器。
 * 帧布局：SOF(2B 0xAA55) | VER(1B) | TYPE(1B) | SEQ(2B LE) | CMD(1B) | FLAGS(1B) | CONF(1B) | LEAD_MS(2B LE) | CRC16(2B LE)
 */
object Esp32BridgeCodec {
    const val FRAME_LENGTH = 13
    const val PROTOCOL_VERSION: Byte = 0x01

    const val TYPE_CMD: Byte = 0x01
    const val TYPE_HEARTBEAT: Byte = 0x02
    const val TYPE_ACK: Byte = 0x03
    const val TYPE_ESTOP: Byte = 0xFF.toByte()

    fun commandToByte(cmd: CommandType): Byte = when (cmd) {
        CommandType.NONE -> 0x00
        CommandType.LEFT_TURN -> 0x01
        CommandType.RIGHT_TURN -> 0x02
        CommandType.STRAIGHT -> 0x03
        CommandType.CANCEL -> 0x04
    }

    fun encodeCommandFrame(event: NavigationCommandEvent, frameType: Byte = TYPE_CMD): ByteArray {
        val frame = ByteArray(FRAME_LENGTH)
        frame[0] = 0xAA.toByte()
        frame[1] = 0x55.toByte()
        frame[2] = PROTOCOL_VERSION
        frame[3] = frameType

        val seq16 = (event.seq and 0xFFFFL).toInt()
        frame[4] = (seq16 and 0xFF).toByte()
        frame[5] = ((seq16 ushr 8) and 0xFF).toByte()

        frame[6] = commandToByte(event.command)
        frame[7] = if (event.dryRun) 0x01 else 0x00
        frame[8] = (event.confidence.coerceIn(0.0, 1.0) * 100.0).roundToInt().coerceIn(0, 100).toByte()

        val leadMs = event.leadTimeMs.coerceIn(0, 65535)
        frame[9] = (leadMs and 0xFF).toByte()
        frame[10] = ((leadMs ushr 8) and 0xFF).toByte()

        val crc = crc16CcittFalse(frame, start = 2, endExclusive = 11)
        frame[11] = (crc and 0xFF).toByte()
        frame[12] = ((crc ushr 8) and 0xFF).toByte()
        return frame
    }

    fun encodeHeartbeat(seq: Long, dryRun: Boolean = true): ByteArray {
        val frame = ByteArray(FRAME_LENGTH)
        frame[0] = 0xAA.toByte()
        frame[1] = 0x55.toByte()
        frame[2] = PROTOCOL_VERSION
        frame[3] = TYPE_HEARTBEAT
        val seq16 = (seq and 0xFFFFL).toInt()
        frame[4] = (seq16 and 0xFF).toByte()
        frame[5] = ((seq16 ushr 8) and 0xFF).toByte()
        frame[6] = 0x00
        frame[7] = if (dryRun) 0x01 else 0x00
        frame[8] = 0x00
        frame[9] = 0x00
        frame[10] = 0x00
        val crc = crc16CcittFalse(frame, start = 2, endExclusive = 11)
        frame[11] = (crc and 0xFF).toByte()
        frame[12] = ((crc ushr 8) and 0xFF).toByte()
        return frame
    }

    fun crc16CcittFalse(data: ByteArray, start: Int = 0, endExclusive: Int = data.size): Int {
        var crc = 0xFFFF
        for (idx in start until endExclusive) {
            crc = crc xor ((data[idx].toInt() and 0xFF) shl 8)
            for (bit in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) {
                    ((crc shl 1) xor 0x1021) and 0xFFFF
                } else {
                    (crc shl 1) and 0xFFFF
                }
            }
        }
        return crc and 0xFFFF
    }

    fun toHexString(frame: ByteArray): String =
        frame.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
}
