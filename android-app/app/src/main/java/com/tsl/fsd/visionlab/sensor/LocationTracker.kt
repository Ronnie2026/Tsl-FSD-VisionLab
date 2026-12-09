package com.tsl.fsd.visionlab.sensor

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class GpsSnapshot(
    val valid: Boolean = false,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val accuracyM: Float = 999f,
    val provider: String = "none",
    val updatedAtMs: Long = 0L
)

class LocationTracker(context: Context) {
    private val appContext = context.applicationContext
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val _snapshot = MutableStateFlow(GpsSnapshot())
    val snapshot: StateFlow<GpsSnapshot> = _snapshot.asStateFlow()

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            _snapshot.value = GpsSnapshot(
                valid = true,
                lat = location.latitude,
                lon = location.longitude,
                accuracyM = location.accuracy,
                provider = location.provider ?: "gps",
                updatedAtMs = System.currentTimeMillis()
            )
        }

        @Deprecated("Deprecated in Android API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

        override fun onProviderDisabled(provider: String) {
            _snapshot.value = _snapshot.value.copy(valid = false, provider = "disabled")
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        val hasFine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            _snapshot.value = GpsSnapshot(valid = false, provider = "no_permission")
            return
        }

        val lm = locationManager ?: return
        runCatching {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1000L,
                    1f,
                    listener,
                    Looper.getMainLooper()
                )
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    2000L,
                    5f,
                    listener,
                    Looper.getMainLooper()
                )
            }
            val last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (last != null) {
                listener.onLocationChanged(last)
            }
        }
    }

    fun stop() {
        runCatching { locationManager?.removeUpdates(listener) }
    }
}
