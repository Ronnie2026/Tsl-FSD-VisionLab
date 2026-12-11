package com.tsl.fsd.visionlab.recorder

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.tsl.fsd.visionlab.sensor.OrientationSensorHelper
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI

@SuppressLint("MissingPermission")
internal class CaptureSensors(
    context: Context,
    private val handler: Handler,
    private val startNs: Long,
    private val wifiEnabled: Boolean,
    private val bleEnabled: Boolean,
    private val gpsEnabled: Boolean,
    private val sample: (String, Long, JSONObject) -> Unit
) : SensorEventListener {
    private val app = context.applicationContext
    private val sensors = app.getSystemService(SensorManager::class.java)
    private val locations = app.getSystemService(LocationManager::class.java)
    private val wifi = app.getSystemService(WifiManager::class.java)
    private val bluetooth = app.getSystemService(BluetoothManager::class.java)
    private var signalIds: CaptureSignalIds? = null
    private var running = false
    private var rotationRegistered = false
    private var lastGpsFixNs = 0L
    private var gpsActive = false
    private var gpsTimeout = false
    private var bleScanner: BluetoothLeScanner? = null
    private var lastWifiRequestNs: Long? = null
    private val radioTimes = LinkedHashMap<String, Long>()
    private val lastStatus = mutableMapOf<String, String>()
    private val rotation = FloatArray(9)
    private val angles = FloatArray(3)

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (!running || location.elapsedRealtimeNanos < startNs) return
            val provider = location.provider ?: return
            if (provider == LocationManager.GPS_PROVIDER) {
                lastGpsFixNs = location.elapsedRealtimeNanos
                gpsTimeout = false
            }
            status(provider, "fix")
            sample("location", location.elapsedRealtimeNanos, JSONObject().apply {
                put("provider", provider)
                put("lat_deg", location.latitude)
                put("lon_deg", location.longitude)
                if (location.hasAccuracy()) put("accuracy_m", location.accuracy)
                if (location.hasAltitude()) put("altitude_m", location.altitude)
                if (location.hasSpeed()) put("speed_mps", location.speed)
                if (location.hasBearing()) put("bearing_deg", location.bearing)
            })
        }

        override fun onProviderEnabled(provider: String) = status(provider, "waiting_for_fix")
        override fun onProviderDisabled(provider: String) = status(provider, "disabled")
        @Deprecated("Deprecated in Android API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private val bleCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val address = runCatching { result.device.address }.getOrNull() ?: return
            val seen = result.timestampNanos
            val rssi = result.rssi
            handler.post {
                val ids = signalIds ?: return@post
                if (running && acceptRadio("ble", address, seen, 1_000_000_000L)) {
                    sample("ble", seen, JSONObject().put("signal_id", ids.identify("ble", address)).put("rssi_dbm", rssi))
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            handler.post { if (running) status("ble", "scan_failed_$errorCode") }
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.elapsedRealtimeNanos()
            if (gpsActive && !gpsTimeout && now - maxOf(startNs, lastGpsFixNs) >= 10_000_000_000L &&
                lastStatus["gps"] != "disabled"
            ) {
                gpsTimeout = true
                status("gps", "no_recent_fix")
            }
            if (wifiEnabled) pollWifi(now)
            handler.postDelayed(this, 2_000)
        }
    }

    fun start() {
        running = true
        if (wifiEnabled || bleEnabled) signalIds = runCatching {
            CaptureSignalIds.load(app.noBackupFilesDir)
        }.getOrNull()
        register(Sensor.TYPE_ACCELEROMETER, "accelerometer", 20_000)
        register(Sensor.TYPE_GYROSCOPE, "gyroscope", 20_000)
        rotationRegistered = register(Sensor.TYPE_ROTATION_VECTOR, "attitude", 20_000)
        if (!rotationRegistered && sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null) {
            status("attitude", "accelerometer_fallback")
        }
        register(Sensor.TYPE_MAGNETIC_FIELD, "magnetometer", 100_000)
        register(Sensor.TYPE_PRESSURE, "pressure", 200_000)
        if (gpsEnabled) startLocation() else status("gps", "off")
        if (!bleEnabled) status("ble", "off")
        else if (signalIds == null) status("ble", "signal_id_unavailable")
        else startBle()
        if (!wifiEnabled) status("wifi", "off")
        else if (signalIds == null) status("wifi", "signal_id_unavailable")
        handler.post(poll)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(poll)
        sensors?.unregisterListener(this)
        runCatching { locations?.removeUpdates(locationListener) }
        runCatching { bleScanner?.stopScan(bleCallback) }
        bleScanner = null
    }

    private fun register(type: Int, channel: String, periodUs: Int): Boolean {
        val sensor = sensors?.getDefaultSensor(type)
        val registered = sensor != null && runCatching {
            sensors.registerListener(this, sensor, periodUs, handler)
        }.getOrDefault(false)
        status(channel, if (registered) "listening" else if (sensor == null) "unavailable" else "registration_failed")
        return registered
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!running || event.timestamp < startNs) return
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                sensorSample("accelerometer", event, 3)
                if (!rotationRegistered && event.values.size >= 3 && event.values.take(3).all(Float::isFinite)) {
                    val a = OrientationSensorHelper.computeMountAnglesDeg(event.values[0], event.values[1], event.values[2])
                    sample("attitude", event.timestamp, JSONObject().put("method", "accelerometer")
                        .put("roll_deg", a.rollDeg).put("pitch_deg", a.pitchDeg))
                }
            }
            Sensor.TYPE_GYROSCOPE -> sensorSample("gyroscope", event, 3)
            Sensor.TYPE_MAGNETIC_FIELD -> sensorSample("magnetometer", event, 3)
            Sensor.TYPE_PRESSURE -> sensorSample("pressure", event, 1)
            Sensor.TYPE_ROTATION_VECTOR -> {
                if (event.values.size < 3 || !event.values.all(Float::isFinite)) return
                SensorManager.getRotationMatrixFromVector(rotation, event.values)
                SensorManager.getOrientation(rotation, angles)
                if (angles.all(Float::isFinite)) {
                    sample("attitude", event.timestamp, JSONObject().put("method", "rotation_vector")
                        .put("azimuth_deg", angles[0] * 180 / PI)
                        .put("pitch_deg", angles[1] * 180 / PI)
                        .put("roll_deg", angles[2] * 180 / PI)
                        .put("accuracy", event.accuracy))
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun sensorSample(channel: String, event: SensorEvent, count: Int) {
        val values = event.values.take(count)
        if (values.size == count && values.all(Float::isFinite)) {
            sample(channel, event.timestamp, JSONObject().put("values", JSONArray(values)).put("accuracy", event.accuracy))
        }
    }

    private fun startLocation() {
        val manager = locations
        val precise = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            val allowed = precise || (provider == LocationManager.NETWORK_PROVIDER &&
                granted(Manifest.permission.ACCESS_COARSE_LOCATION))
            val initial = when {
                !allowed -> "permission_missing"
                manager == null || provider !in manager.allProviders -> "unavailable"
                !manager.isProviderEnabled(provider) -> "disabled"
                else -> runCatching {
                    manager.requestLocationUpdates(provider, 1_000L, 0f, locationListener, handler.looper)
                    if (provider == LocationManager.GPS_PROVIDER) gpsActive = true
                    "waiting_for_fix"
                }.getOrDefault("listen_failed")
            }
            status(provider, initial)
        }
    }

    @Suppress("DEPRECATION")
    private fun pollWifi(now: Long) {
        val ids = signalIds ?: return
        val manager = wifi
        if (!granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            status("wifi", "permission_missing")
            return
        }
        if (manager == null || !manager.isWifiEnabled) {
            status("wifi", if (manager == null) "unavailable" else "disabled")
            return
        }
        if (lastWifiRequestNs?.let { now - it < 30_000_000_000L } != true) {
            lastWifiRequestNs = now
            val requested = runCatching { manager.startScan() }.getOrDefault(false)
            status("wifi", if (requested) "scanning" else "scan_not_started")
        }
        val results = runCatching { manager.scanResults }.getOrElse {
            status("wifi", "read_failed")
            return
        }
        for (result in results.sortedByDescending { it.level }.take(40)) {
            val address = result.BSSID ?: continue
            val timestamp = result.timestamp * 1_000L
            if (acceptRadio("wifi", address, timestamp, 1L)) {
                sample("wifi", timestamp, JSONObject().put("signal_id", ids.identify("wifi", address))
                    .put("rssi_dbm", result.level).put("frequency_mhz", result.frequency))
            }
        }
    }

    private fun startBle() {
        val allowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            granted(Manifest.permission.BLUETOOTH_SCAN) && granted(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            granted(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (!allowed) {
            status("ble", "permission_missing")
            return
        }
        val result = runCatching {
            val adapter = bluetooth?.adapter ?: return@runCatching "unavailable"
            if (!adapter.isEnabled) return@runCatching "disabled"
            val scanner = adapter.bluetoothLeScanner ?: return@runCatching "unavailable"
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build(), bleCallback)
            bleScanner = scanner
            "scanning"
        }.getOrDefault("scan_failed")
        status("ble", result)
    }

    private fun acceptRadio(channel: String, address: String, ns: Long, gapNs: Long): Boolean {
        if (address.isBlank() || ns < startNs || ns > SystemClock.elapsedRealtimeNanos()) return false
        val key = "$channel:$address"
        if (radioTimes[key]?.let { ns - it < gapNs } == true) return false
        radioTimes.remove(key)
        radioTimes[key] = ns
        if (radioTimes.size > 256) radioTimes.remove(radioTimes.keys.first())
        return true
    }

    private fun status(channel: String, value: String) {
        if (lastStatus.put(channel, value) == value) return
        sample("status", SystemClock.elapsedRealtimeNanos(), JSONObject().put("source", channel).put("state", value))
    }

    private fun granted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED
}
