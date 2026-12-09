package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.model.BeaconType
import com.tsl.fsd.visionlab.model.IndoorBeaconFence
import com.tsl.fsd.visionlab.model.ScannedSignal
import com.tsl.fsd.visionlab.sensor.IndoorBeaconMatcher
import com.tsl.fsd.visionlab.sensor.IndoorScanSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IndoorFenceMatchTest {
    private val fence = IndoorBeaconFence(
        wifiBssids = setOf("AA:BB:CC:DD:EE:01", "AA:BB:CC:DD:EE:02"),
        bleAddresses = setOf("11:22:33:44:55:66"),
        minRssiDbm = -88
    )

    @Test
    fun singleWeakWifiDoesNotActivateIndoorFence() {
        val snap = IndoorScanSnapshot(
            wifiList = listOf(
                ScannedSignal("aa:bb:cc:dd:ee:01", "GarageAP1", -85, BeaconType.WIFI, 1000L)
            )
        )
        val eval = IndoorBeaconMatcher.evaluateFence(fence, snap)
        assertFalse(eval.matched)
        assertEquals(0.35, eval.totalScore, 0.01)
    }

    @Test
    fun twoStrongWifisActivateIndoorFence() {
        val snap = IndoorScanSnapshot(
            wifiList = listOf(
                ScannedSignal("AA:BB:CC:DD:EE:01", "GarageAP1", -75, BeaconType.WIFI, 1000L),
                ScannedSignal("aa:bb:cc:dd:ee:02", "GarageAP2", -78, BeaconType.WIFI, 1000L)
            )
        )
        val eval = IndoorBeaconMatcher.evaluateFence(fence, snap)
        assertTrue(eval.matched)
        assertEquals(1.20, eval.totalScore, 0.01)
    }

    @Test
    fun singleStrongBleBeaconActivatesIndoorFence() {
        val snap = IndoorScanSnapshot(
            bleList = listOf(
                ScannedSignal("11:22:33:44:55:66", "MyParkingBeacon", -70, BeaconType.BLE, 1000L)
            )
        )
        val eval = IndoorBeaconMatcher.evaluateFence(fence, snap)
        assertTrue(eval.matched)
        assertEquals(1.0, eval.totalScore, 0.01)
    }

    @Test
    fun strangerGarageSignalsNeverMatch() {
        val snap = IndoorScanSnapshot(
            wifiList = listOf(ScannedSignal("FF:FF:FF:FF:FF:01", "OtherGarage", -55, BeaconType.WIFI, 1000L)),
            bleList = listOf(ScannedSignal("99:99:99:99:99:99", "OtherCar", -60, BeaconType.BLE, 1000L))
        )
        val eval = IndoorBeaconMatcher.evaluateFence(fence, snap)
        assertFalse(eval.matched)
        assertEquals(0.0, eval.totalScore, 0.01)
    }
}
