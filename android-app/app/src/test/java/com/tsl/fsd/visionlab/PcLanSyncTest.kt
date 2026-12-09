package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.gateway.PcLanSyncClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcLanSyncTest {
    @Test
    fun detectsSameSubnetCorrectly() {
        assertTrue(PcLanSyncClient.isSameLanSubnet("192.168.1.25", "192.168.1.10"))
        assertTrue(PcLanSyncClient.isSameLanSubnet("10.1.74.55", "10.1.73.160"))
        assertFalse(PcLanSyncClient.isSameLanSubnet("192.168.1.25", "192.168.2.10"))
        assertFalse(PcLanSyncClient.isSameLanSubnet(null, "192.168.1.10"))
    }

    @Test
    fun parsesQrUrlsAndHostInputs() {
        val full = PcLanSyncClient.parseQrSyncTarget("http://192.168.31.88:8765/api/latest-labels")
        assertNotNull(full)
        assertEquals("http://192.168.31.88:8765", full?.baseUrl)
        assertEquals("http://192.168.31.88:8765/api/latest-labels", full?.labelsUrl)
        assertEquals("192.168.31.88", full?.host)
        assertEquals(8765, full?.port)

        val hostOnly = PcLanSyncClient.parseQrSyncTarget("192.168.1.10:8765")
        assertNotNull(hostOnly)
        assertEquals("http://192.168.1.10:8765/api/latest-labels", hostOnly?.labelsUrl)
    }
}
