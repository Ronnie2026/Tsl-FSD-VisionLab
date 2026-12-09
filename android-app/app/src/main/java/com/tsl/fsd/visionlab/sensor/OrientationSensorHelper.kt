package com.tsl.fsd.visionlab.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class MountAttitudeSnapshot(
    val rollDeg: Float = 0f,      // 左右水平倾角 (°)，0° 表示完全水平
    val pitchDeg: Float = 0f,     // 前后垂直俯仰角 (°)，0° 表示完全竖直正对前方
    val isLevel: Boolean = true,  // |rollDeg| <= 3° 且 |pitchDeg| <= 12°
    val available: Boolean = false
)

/**
 * 采集端水平/垂直姿态传感器监听器：
 * 供录制前调平校准与录制中中心十字参考线实时显示使用。
 */
class OrientationSensorHelper(context: Context) : SensorEventListener {
    private val sensorManager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val _attitude = MutableStateFlow(MountAttitudeSnapshot(available = accelSensor != null))
    val attitude: StateFlow<MountAttitudeSnapshot> = _attitude.asStateFlow()

    private var smoothX = 0f
    private var smoothY = 9.81f
    private var smoothZ = 0f
    private var hasSample = false

    fun start() {
        val sm = sensorManager ?: return
        val sensor = accelSensor ?: return
        hasSample = false
        sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val ax = event.values.getOrNull(0) ?: return
        val ay = event.values.getOrNull(1) ?: return
        val az = event.values.getOrNull(2) ?: return
        if (!hasSample) {
            smoothX = ax
            smoothY = ay
            smoothZ = az
            hasSample = true
        } else {
            val alpha = 0.22f
            smoothX += alpha * (ax - smoothX)
            smoothY += alpha * (ay - smoothY)
            smoothZ += alpha * (az - smoothZ)
        }
        _attitude.value = computeMountAnglesDeg(smoothX, smoothY, smoothZ).copy(available = true)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        const val LEVEL_ROLL_TOLERANCE_DEG = 3.0f
        const val LEVEL_PITCH_TOLERANCE_DEG = 12.0f

        /**
         * 自适应横竖屏计算采集端相对水平倾角 (rollDeg) 与垂直俯仰角 (pitchDeg)。
         */
        fun computeMountAnglesDeg(ax: Float, ay: Float, az: Float): MountAttitudeSnapshot {
            val rollRad: Double
            val pitchRad: Double
            if (abs(ay) >= abs(ax)) {
                // 竖屏架设：y 为重力主轴
                rollRad = atan2(-ax.toDouble(), hypot(ay.toDouble(), az.toDouble()))
                pitchRad = atan2(az.toDouble(), hypot(ax.toDouble(), ay.toDouble()))
            } else {
                // 横屏架设：x 为重力主轴
                rollRad = atan2(ay.toDouble(), hypot(ax.toDouble(), az.toDouble()))
                pitchRad = atan2(az.toDouble(), hypot(ax.toDouble(), ay.toDouble()))
            }
            val rollDeg = Math.toDegrees(rollRad).toFloat()
            val pitchDeg = Math.toDegrees(pitchRad).toFloat()
            val isLevel = abs(rollDeg) <= LEVEL_ROLL_TOLERANCE_DEG &&
                abs(pitchDeg) <= LEVEL_PITCH_TOLERANCE_DEG
            return MountAttitudeSnapshot(
                rollDeg = rollDeg,
                pitchDeg = pitchDeg,
                isLevel = isLevel,
                available = true
            )
        }
    }
}
