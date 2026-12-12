package com.tsl.fsd.visionlab.sensor

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.tsl.fsd.visionlab.model.BeaconType
import com.tsl.fsd.visionlab.model.IndoorBeaconFence
import com.tsl.fsd.visionlab.model.ScannedSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

data class IndoorScanSnapshot(
    val wifiList: List<ScannedSignal> = emptyList(),
    val bleList: List<ScannedSignal> = emptyList(),
    val lastUpdatedMs: Long = 0L,
    val status: String = "未启动"
)

data class IndoorFenceMatchScore(
    val matched: Boolean,
    val totalScore: Double,
    val threshold: Double,
    val matchedSignals: List<ScannedSignal>,
    val summary: String
)

object IndoorBeaconMatcher {
    const val DEFAULT_ACTIVATION_THRESHOLD = 1.0

    fun scoreSignal(sig: ScannedSignal, minRssiDbm: Int): Double {
        if (sig.rssiDbm < minRssiDbm) return 0.0
        return when (sig.type) {
            BeaconType.BLE -> when {
                sig.rssiDbm >= -82 -> 1.0
                else -> 0.6
            }
            BeaconType.WIFI -> when {
                sig.rssiDbm >= -68 -> 1.0
                sig.rssiDbm >= -82 -> 0.6
                else -> 0.35
            }
        }
    }

    fun evaluateFence(
        fence: IndoorBeaconFence,
        snapshot: IndoorScanSnapshot,
        threshold: Double = DEFAULT_ACTIVATION_THRESHOLD
    ): IndoorFenceMatchScore {
        if (fence.isEmpty()) {
            return IndoorFenceMatchScore(false, 0.0, threshold, emptyList(), "未绑定信标")
        }
        val targetWifi = fence.wifiBssids.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
        val targetBle = fence.bleAddresses.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()

        val matchedWifi = snapshot.wifiList.filter { sig ->
            sig.rssiDbm >= fence.minRssiDbm && sig.id.trim().uppercase() in targetWifi
        }
        val matchedBle = snapshot.bleList.filter { sig ->
            sig.rssiDbm >= fence.minRssiDbm && sig.id.trim().uppercase() in targetBle
        }

        val allMatched = (matchedBle + matchedWifi).sortedByDescending { it.rssiDbm }
        val totalScore = allMatched.sumOf { scoreSignal(it, fence.minRssiDbm) }
        val matched = totalScore >= threshold
        val summary = if (allMatched.isEmpty()) {
            "0.00 分 (未扫到绑定信标)"
        } else {
            val top = allMatched.first()
            "得分 %.2f (命中 %d 个, 最强 %s:%s %ddBm)".format(
                totalScore,
                allMatched.size,
                top.type.name,
                top.name,
                top.rssiDbm
            )
        }
        return IndoorFenceMatchScore(
            matched = matched,
            totalScore = totalScore,
            threshold = threshold,
            matchedSignals = allMatched,
            summary = summary
        )
    }

    fun matchFence(fence: IndoorBeaconFence, snapshot: IndoorScanSnapshot): ScannedSignal? {
        val eval = evaluateFence(fence, snapshot)
        return if (eval.matched) eval.matchedSignals.firstOrNull() else null
    }
}

class IndoorBeaconScanner(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wifiManager = appContext.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    private val bleCache = ConcurrentHashMap<String, ScannedSignal>()
    private var bleScanner: BluetoothLeScanner? = null
    private var scanLoopJob: Job? = null
    @Volatile private var bleScanning = false
    @Volatile private var useWifi = false
    @Volatile private var useBle = false

    private val _snapshot = MutableStateFlow(IndoorScanSnapshot())
    val snapshot: StateFlow<IndoorScanSnapshot> = _snapshot.asStateFlow()

    private val bleCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (!useBle) return
            val addr = result.device?.address?.uppercase() ?: return
            val hasConnectPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            val deviceName = if (hasConnectPerm) {
                runCatching { result.device?.name }.getOrNull()
            } else {
                null
            } ?: result.scanRecord?.deviceName ?: "BLE 信标"

            bleCache[addr] = ScannedSignal(
                id = addr,
                name = deviceName,
                rssiDbm = result.rssi,
                type = BeaconType.BLE,
                lastSeenMs = System.currentTimeMillis()
            )
            publishSnapshot(status = "扫描中")
        }

        override fun onScanFailed(errorCode: Int) {
            bleScanning = false
            publishSnapshot(status = "BLE 扫描受限 ($errorCode)")
        }
    }

    @Synchronized
    fun start(wifi: Boolean, ble: Boolean) {
        stop()
        if (!wifi && !ble) return
        useWifi = wifi
        useBle = ble
        if (ble) startBleScanIfPermitted()
        scanLoopJob = scope.launch {
            while (isActive) {
                refreshNow()
                delay(8_000L)
            }
        }
    }

    @Synchronized
    private fun refreshNow() {
        if (!useWifi && !useBle) return
        val now = System.currentTimeMillis()
        // 清理 20 秒未再收到广播的过期 BLE 信号
        bleCache.entries.removeIf { (_, sig) -> (now - sig.lastSeenMs) > BLE_TTL_MS }
        if (useBle && !bleScanning) {
            startBleScanIfPermitted()
        }
        val wifiStatus = if (useWifi) readWifiScanResults(now) else "Wi-Fi 辅助已关闭"
        publishSnapshot(status = wifiStatus)
    }

    @SuppressLint("MissingPermission")
    private fun startBleScanIfPermitted() {
        val hasBleScanPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            hasLocationPermission()
        }
        if (!hasBleScanPerm) return

        val adapter = bluetoothManager?.adapter ?: return
        if (!adapter.isEnabled) return
        val scanner = adapter.bluetoothLeScanner ?: return
        bleScanner = scanner

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .build()
        runCatching {
            scanner.startScan(null, settings, bleCallback)
            bleScanning = true
        }
    }

    @SuppressLint("MissingPermission")
    private fun readWifiScanResults(now: Long): String {
        if (!hasLocationPermission()) {
            return "缺定位权限（Wi-Fi 扫描受限）"
        }
        val wm = wifiManager ?: return "无 Wi-Fi 模块"
        if (!wm.isWifiEnabled) {
            return "Wi-Fi 未开启"
        }
        runCatching {
            @Suppress("DEPRECATION")
            wm.startScan()
        }
        return runCatching {
            val list = wm.scanResults.orEmpty()
                .filter { !it.BSSID.isNullOrBlank() }
                .sortedByDescending { it.level }
                .distinctBy { it.BSSID.uppercase() }
                .take(30)
                .map { sr ->
                    val ssid = runCatching {
                        @Suppress("DEPRECATION")
                        sr.SSID
                    }.getOrDefault("").ifBlank { "<隐藏SSID>" }
                    ScannedSignal(
                        id = sr.BSSID.uppercase(),
                        name = ssid,
                        rssiDbm = sr.level,
                        type = BeaconType.WIFI,
                        lastSeenMs = now
                    )
                }
            _snapshot.value = _snapshot.value.copy(
                wifiList = list,
                lastUpdatedMs = now
            )
            "扫描中"
        }.getOrElse {
            "Wi-Fi 读取受限"
        }
    }

    private fun publishSnapshot(status: String) {
        val now = System.currentTimeMillis()
        val bleSorted = bleCache.values
            .filter { (now - it.lastSeenMs) <= BLE_TTL_MS }
            .sortedByDescending { it.rssiDbm }
            .take(30)
        _snapshot.value = _snapshot.value.copy(
            bleList = bleSorted,
            lastUpdatedMs = now,
            status = status
        )
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    @Synchronized
    fun stop() {
        useWifi = false
        useBle = false
        scanLoopJob?.cancel()
        scanLoopJob = null
        if (bleScanning) {
            runCatching { bleScanner?.stopScan(bleCallback) }
            bleScanning = false
        }
        bleCache.clear()
        _snapshot.value = IndoorScanSnapshot()
    }

    companion object {
        private const val BLE_TTL_MS = 20_000L
    }
}
