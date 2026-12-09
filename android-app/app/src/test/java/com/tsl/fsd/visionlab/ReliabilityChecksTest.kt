package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.engine.FrameInput
import com.tsl.fsd.visionlab.engine.FrameSignatureAnalyzer
import com.tsl.fsd.visionlab.engine.OrbKeyframeTemplate
import com.tsl.fsd.visionlab.engine.VisionStateMachine
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoFence
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.recorder.OrbRoutePack
import com.tsl.fsd.visionlab.recorder.RoutePackStore
import com.tsl.fsd.visionlab.sensor.GpsSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReliabilityChecksTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun gpsFreshnessRejectsStaleOrLowAccuracySamples() {
        val now = 100_000L
        val fresh = GpsSnapshot(valid = true, lat = 31.23, lon = 121.47, accuracyM = 12f, updatedAtMs = now - 3_000L)
        assertTrue(fresh.isFresh(nowMs = now))

        val stale = fresh.copy(updatedAtMs = now - 15_000L)
        assertFalse(stale.isFresh(nowMs = now))

        val lowAccuracy = fresh.copy(accuracyM = 95f)
        assertFalse(lowAccuracy.isFresh(nowMs = now))

        val invalid = fresh.copy(valid = false)
        assertFalse(invalid.isFresh(nowMs = now))
    }

    @Test
    fun sceneGeoFencePersistsAndDeleteDatasetCleansPrivateVideoOnly() {
        val root = tempFolder.newFolder("app_files")
        val routesDir = File(root, "routes").apply { mkdirs() }
        val privateVideosDir = File(root, "datasets_videos").apply { mkdirs() }
        val externalDir = File(root, "external_samples").apply { mkdirs() }

        val privateMp4 = File(privateVideosDir, "rec_1.mp4").apply { writeText("video1") }
        val externalMp4 = File(externalDir, "ext_1.mp4").apply { writeText("video2") }

        val store = RoutePackStore(routesDir)
        val sc = store.createOrUpdateScene("east_gate", "东门")
        store.updateSceneGeoFence(sc.sceneId, GeoFence(31.231, 121.474, 150.0))

        val loaded = store.loadAllScenes().first { it.sceneId == sc.sceneId }
        assertEquals(31.231, loaded.geoFence!!.centerLat, 1e-6)
        assertEquals(150.0, loaded.geoFence!!.radiusMeters, 1e-6)

        store.updateSceneGeoFence(sc.sceneId, null)
        assertNull(store.loadAllScenes().first { it.sceneId == sc.sceneId }.geoFence)

        fun packWithPath(id: String, path: String) = OrbRoutePack(
            packId = id,
            routeId = "east_gate",
            displayName = id,
            routeVersion = "v1.1",
            approach = "南向北",
            lighting = "白天",
            lens = LensType.LENS_1X,
            enabled = true,
            allowGarageInherit = false,
            fence = GeoFence(0.0, 0.0, 0.0),
            keyframes = listOf(
                OrbKeyframeTemplate("kf", 0, floatArrayOf(1f, 2f), 1, 32, ByteArray(32), false, CommandType.NONE, 0)
            ),
            videoPath = path,
            createdAtMs = 100L
        )

        store.savePack(packWithPath("ds_private", privateMp4.absolutePath))
        store.savePack(packWithPath("ds_external", externalMp4.absolutePath))

        store.deleteDataset("ds_private")
        assertFalse("私有录制的 mp4 应随数据集删除", privateMp4.exists())

        store.deleteDataset("ds_external")
        assertTrue("外部/相册目录下的 mp4 不应被删除", externalMp4.exists())
    }

    @Test
    fun stateMachineExposesCurrentActiveRouteIdSafely() {
        val sm = VisionStateMachine()
        assertEquals("", sm.currentActiveRouteId())
        sm.processFrame(
            FrameInput(
                timestampMs = 1000L,
                signature = FrameSignatureAnalyzer.makeSyntheticSignature(20, 2),
                lens = LensType.LENS_1X,
                lensVerified = true,
                gpsValid = true,
                lat = 31.2304,
                lon = 121.4737
            )
        )
        assertEquals("home_east", sm.currentActiveRouteId())
        sm.resetSession()
        assertEquals("", sm.currentActiveRouteId())
    }
}
