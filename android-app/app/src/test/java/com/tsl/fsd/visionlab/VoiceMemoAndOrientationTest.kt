package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.VoiceMemoEntry
import com.tsl.fsd.visionlab.recorder.VoiceMemoRecognizer
import com.tsl.fsd.visionlab.sensor.MountAttitudeSnapshot
import com.tsl.fsd.visionlab.sensor.OrientationSensorHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class VoiceMemoAndOrientationTest {

    // ---------- VoiceMemoRecognizer 口述指令推断 ----------

    @Test
    fun `inferSuggestedCommand detects left turn phrases`() {
        assertEquals(CommandType.LEFT_TURN, VoiceMemoRecognizer.inferSuggestedCommand("前方左转"))
        assertEquals(CommandType.LEFT_TURN, VoiceMemoRecognizer.inferSuggestedCommand("往左进小区东门"))
        assertEquals(CommandType.LEFT_TURN, VoiceMemoRecognizer.inferSuggestedCommand("这里向左拐进地库"))
    }

    @Test
    fun `inferSuggestedCommand detects right turn phrases`() {
        assertEquals(CommandType.RIGHT_TURN, VoiceMemoRecognizer.inferSuggestedCommand("前方右转"))
        assertEquals(CommandType.RIGHT_TURN, VoiceMemoRecognizer.inferSuggestedCommand("向右开出车库"))
    }

    @Test
    fun `inferSuggestedCommand detects straight phrases`() {
        assertEquals(CommandType.STRAIGHT, VoiceMemoRecognizer.inferSuggestedCommand("继续直行"))
        assertEquals(CommandType.STRAIGHT, VoiceMemoRecognizer.inferSuggestedCommand("往前开到闸机"))
    }

    @Test
    fun `inferSuggestedCommand returns none for plain landmark note`() {
        assertEquals(CommandType.NONE, VoiceMemoRecognizer.inferSuggestedCommand("进小区东门"))
        assertEquals(CommandType.NONE, VoiceMemoRecognizer.inferSuggestedCommand(""))
    }

    // ---------- VoiceMemoEntry JSON 序列化往返 ----------

    @Test
    fun `voice memo json round trip keeps timestamp text and command`() {
        val memos = listOf(
            VoiceMemoEntry(12.3, "进小区东门", CommandType.NONE.wireName),
            VoiceMemoEntry(45.8, "前方左转进地库", CommandType.LEFT_TURN.wireName)
        )
        val json = VoiceMemoEntry.toJsonArray(memos).toString()
        val parsed = VoiceMemoEntry.parseArray(json)
        assertEquals(2, parsed.size)
        assertEquals(12.3, parsed[0].videoSeconds, 0.001)
        assertEquals("进小区东门", parsed[0].text)
        assertEquals(CommandType.NONE.wireName, parsed[0].suggestedCommand)
        assertEquals(45.8, parsed[1].videoSeconds, 0.001)
        assertEquals("前方左转进地库", parsed[1].text)
        assertEquals(CommandType.LEFT_TURN.wireName, parsed[1].suggestedCommand)
    }

    @Test
    fun `voice memo parseArray tolerates invalid json`() {
        assertTrue(VoiceMemoEntry.parseArray("not-json").isEmpty())
        assertTrue(VoiceMemoEntry.parseArray("").isEmpty())
    }

    // ---------- OrientationSensorHelper 姿态计算 ----------

    @Test
    fun `portrait upright mount is level`() {
        // 竖屏正对前方：重力全部落在 -y（手机 y 轴朝上，重力沿 +y 读数取决于坐标约定，
        // 这里采用 ay 为主轴的分支，9.81 落在 y 上）
        val attitude = OrientationSensorHelper.computeMountAnglesDeg(0f, 9.81f, 0f)
        assertTrue(attitude.available)
        assertTrue(attitude.isLevel)
        assertEquals(0.0, attitude.rollDeg.toDouble(), 0.5)
    }

    @Test
    fun `tilted mount reports roll beyond tolerance`() {
        // 侧向倾斜约 10°：ax = g*sin(10°)
        val sin10 = 0.17365f
        val cos10 = sqrt(1f - sin10 * sin10)
        val attitude = OrientationSensorHelper.computeMountAnglesDeg(9.81f * sin10, 9.81f * cos10, 0f)
        assertTrue(
            "roll 绝对值应超出 3° 容差",
            kotlin.math.abs(attitude.rollDeg) > OrientationSensorHelper.LEVEL_ROLL_TOLERANCE_DEG
        )
        assertFalse(attitude.isLevel)
    }

    @Test
    fun `landscape mount uses x as gravity axis`() {
        // 横屏架设：重力落在 x 轴
        val attitude = OrientationSensorHelper.computeMountAnglesDeg(9.81f, 0f, 0f)
        assertTrue(attitude.available)
        assertTrue("横屏水平架设 roll 应在容差内", attitude.isLevel)
    }

    @Test
    fun `default snapshot unavailable until sensor fires`() {
        val snapshot = MountAttitudeSnapshot()
        assertFalse(snapshot.available)
    }
}
