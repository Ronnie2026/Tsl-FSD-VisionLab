package com.tsl.fsd.visionlab.recorder

import org.json.JSONObject
import java.io.File

internal data class RadioReference(val source: String, val id: String, val dbm: Int) {
    val key: String get() = "$source:$id"
    val label: String get() = "${if (source == "ble") "蓝牙" else "Wi-Fi"} ${id.takeLast(6)}"
}

internal data class LocationReference(val latitude: Double, val longitude: Double)

internal class CaptureReferences private constructor(
    private val radios: Map<String, List<Pair<Long, RadioReference>>>,
    private val locations: List<Pair<Long, LocationReference>>,
    val gpsEnabled: Boolean,
    val wifiEnabled: Boolean,
    val bleEnabled: Boolean,
    val supportsRouteMatching: Boolean
) {
    val signals = radios.values.map { it.last().second }.sortedWith(compareBy({ it.source }, { it.id }))
    val startLocation: LocationReference? get() = locations.firstOrNull()?.second

    fun locationAt(milliseconds: Long): LocationReference? =
        locations.recent(milliseconds, 5_000)

    fun radiosAt(milliseconds: Long, excluded: Set<String>): List<RadioReference> =
        radios.mapNotNull { (key, values) ->
            if (key in excluded) null
            else values.recent(milliseconds, if (key.startsWith("wifi:")) 35_000 else 3_000)
        }.sortedByDescending { it.dbm }

    private fun <T> List<Pair<Long, T>>.recent(time: Long, maxAge: Long): T? {
        val index = binarySearchBy(time) { it.first }
        return getOrNull(if (index >= 0) index else -index - 2)
            ?.takeIf { time - it.first <= maxAge }?.second
    }

    companion object {
        fun load(directory: File): CaptureReferences {
            val manifest = JSONObject(File(directory, "manifest.json").readText())
            require(manifest.getString("clock") == "elapsed_realtime_ns")
            val zero = manifest.getLong("video_zero_elapsed_ns")
            val radios = mutableMapOf<String, MutableList<Pair<Long, RadioReference>>>()
            val locations = mutableListOf<Pair<Long, LocationReference>>()
            File(directory, "telemetry.jsonl").useLines { rows ->
                rows.forEach { line ->
                    val row = runCatching { JSONObject(line) }.getOrNull() ?: return@forEach
                    val elapsed = row.optLong("elapsed_ns")
                    if (elapsed <= 0) return@forEach
                    val time = Math.floorDiv(elapsed - zero, 1_000_000L)
                    when (val kind = row.optString("kind")) {
                        "location" -> {
                            val lat = row.optDouble("lat_deg")
                            val lon = row.optDouble("lon_deg")
                            if (lat.isFinite() && lon.isFinite()) locations += time to LocationReference(lat, lon)
                        }
                        "wifi", "ble" -> {
                            val id = row.optString("signal_id")
                            val rssi = row.optInt("rssi_dbm", Int.MIN_VALUE)
                            if (id.isNotBlank() && rssi != Int.MIN_VALUE) {
                                val signal = RadioReference(kind, id, rssi)
                                radios.getOrPut(signal.key) { mutableListOf() }.add(time to signal)
                            }
                        }
                    }
                }
            }
            return CaptureReferences(
                radios.mapValues { (_, rows) -> rows.sortedBy { it.first } },
                locations.sortedBy { it.first },
                manifest.optBoolean("gps_enabled", true),
                manifest.optBoolean("wifi_enabled"),
                manifest.optBoolean("ble_enabled"),
                manifest.optString("signal_id_scheme") == "install_hmac_sha256_v1"
            )
        }
    }
}
