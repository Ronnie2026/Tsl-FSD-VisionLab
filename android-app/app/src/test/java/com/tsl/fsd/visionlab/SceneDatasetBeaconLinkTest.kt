package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.engine.OrbKeyframeTemplate
import com.tsl.fsd.visionlab.camera.CameraCalibration
import com.tsl.fsd.visionlab.model.BeaconType
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoFence
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.model.ScannedSignal
import com.tsl.fsd.visionlab.recorder.OrbRoutePack
import com.tsl.fsd.visionlab.recorder.RoutePackStore
import com.tsl.fsd.visionlab.recorder.plans
import com.tsl.fsd.visionlab.recorder.withoutPlan
import com.tsl.fsd.visionlab.sensor.IndoorBeaconMatcher
import com.tsl.fsd.visionlab.sensor.IndoorScanSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SceneDatasetBeaconLinkTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun dummyDataset(packId: String, name: String): OrbRoutePack {
        return OrbRoutePack(
            packId = packId,
            routeId = "custom",
            displayName = name,
            routeVersion = "v1.1-orb-dataset",
            approach = "南向北",
            lighting = "白天",
            lens = LensType.LENS_1X,
            enabled = true,
            allowGarageInherit = true,
            fence = GeoFence(31.2304, 121.4737, 150.0),
            keyframes = listOf(
                OrbKeyframeTemplate(
                    id = "${packId}_kf0",
                    sequenceIndex = 0,
                    keypointsXY = floatArrayOf(10f, 20f),
                    descriptorRows = 1,
                    descriptorCols = 32,
                    descriptorBytes = ByteArray(32),
                    isTriggerPoint = true,
                    triggerCommand = CommandType.LEFT_TURN,
                    leadTimeMs = 2500
                )
            ),
            videoPath = "/tmp/sample.mp4",
            labels = listOf(
                LabelEntry(
                    sessionId = "test_session",
                    routeId = "custom",
                    scenario = "road_recording",
                    lens = "1x",
                    approach = "南向北",
                    videoSeconds = 3.5,
                    replayStep = null,
                    direction = "左转",
                    command = "LEFT_TURN",
                    landmarkNote = "入口岗亭"
                )
            ),
            createdAtMs = 1000L
        )
    }

    @Test
    fun cameraCalibrationSurvivesRouteSaveAndReload() {
        val store = RoutePackStore(tempFolder.newFolder("camera"))
        val camera = CameraCalibration(LensType.LENS_1X, "test", "0", null, 1000)
        store.savePack(dummyDataset("camera", "route").copy(calibration = camera))
        val saved = store.loadAllPacks().single()
        assertEquals(camera, saved.calibration)
        assertTrue(camera.matches(saved.lens, saved.calibration))
        assertFalse(camera.copy(cameraId = "2").matches(saved.lens, saved.calibration))
        assertFalse(camera.copy(physicalId = "3").matches(saved.lens, saved.calibration))
        assertFalse(camera.copy(zoomMilli = 800).matches(saved.lens, saved.calibration))
        assertFalse(camera.copy(model = "other").matches(saved.lens, saved.calibration))
    }

    @Test
    fun dedicatedWideCameraAtNativeZoomCannotMatchMainCamera() {
        val wide = CameraCalibration(LensType.LENS_0_5X, "test", "0", "2", 1000)
        val main = CameraCalibration(LensType.LENS_1X, "test", "0", null, 1000)
        assertFalse(main.matches(wide.lens, wide))
        assertFalse(wide.matches(main.lens, main))
        assertFalse(wide.matches(main.lens, null))
        assertTrue(wide.matches(wide.lens, null))
        val json = org.json.JSONObject().put(CameraCalibration.KEY, wide.toJson())
        assertEquals(wide, CameraCalibration.read(json))
        json.getJSONObject(CameraCalibration.KEY).remove("physical_id")
        assertTrue(runCatching { CameraCalibration.read(json) }.isFailure)
    }

    @Test
    fun beaconGroupsLinkToSceneAndCascadeCleanSafely() {
        val dir = tempFolder.newFolder("routes")
        val store = RoutePackStore(dir)

        // 1. 旧版手动分组数据仍能读取
        val grp = store.createBeaconGroup("公司B2通道")
        store.updateBeaconGroupMembers(
            groupId = grp.groupId,
            wifiBssids = setOf("aa:bb:cc:dd:ee:01"),
            bleAddresses = setOf("11:22:33:44:55:66")
        )

        // 2. 数据集页保存独立数据集并修改元信息
        val ds1 = dummyDataset("ds_001", "地库右转白天")
        store.savePack(ds1)
        val updatedDs1 = store.updateDatasetMetadata(
            packId = "ds_001",
            newName = "地库B2右转(晴)",
            approach = "进地库",
            lighting = "白天",
            allowGarageInherit = true
        )
        assertEquals("地库B2右转(晴)", updatedDs1?.displayName)

        // 3. 场景页新建场景，关联信标分组和数据集
        val scene = store.createOrUpdateScene("b2_entrance", "公司B2入口")
        store.setSceneBeaconGroups(scene.sceneId, listOf(grp.groupId))
        store.setSceneDatasets(scene.sceneId, listOf("ds_001"))

        val reloadedScene = store.loadAllScenes().first { it.sceneId == scene.sceneId }
        val reloadedGroups = store.loadAllBeaconGroups()
        assertEquals(listOf(grp.groupId), reloadedScene.beaconGroupIds)
        assertEquals(listOf("ds_001"), reloadedScene.datasetIds)

        // 验证信标分组聚合成室内围栏并成功命中
        val effectiveFence = RoutePackStore.resolveEffectiveIndoorFence(reloadedScene, reloadedGroups)
        assertTrue("AA:BB:CC:DD:EE:01" in effectiveFence.wifiBssids)
        assertTrue("11:22:33:44:55:66" in effectiveFence.bleAddresses)
        val scan = IndoorScanSnapshot(
            wifiList = listOf(ScannedSignal("AA:BB:CC:DD:EE:01", "Corp-WiFi", -60, BeaconType.WIFI, 1000L)),
            bleList = emptyList()
        )
        assertTrue(IndoorBeaconMatcher.evaluateFence(effectiveFence, scan).matched)

        // 4. 删除信标分组时清理场景中的 groupId 引用
        store.deleteBeaconGroup(grp.groupId)
        val afterDelGroup = store.loadAllScenes().first { it.sceneId == scene.sceneId }
        assertTrue(afterDelGroup.beaconGroupIds.isEmpty())
        assertEquals(listOf("ds_001"), afterDelGroup.datasetIds)

        // 5. 删除场景保留数据集本身
        store.deleteScene(scene.sceneId)
        assertTrue(store.loadAllScenes().none { it.sceneId == scene.sceneId })
        assertEquals(1, store.loadAllPacks().size)

        // 6. 删除数据集时自动清理其余场景的 datasetIds
        val scene2 = store.createOrUpdateScene("s2", "测试场景2")
        store.setSceneDatasets(scene2.sceneId, listOf("ds_001"))
        store.deleteDataset("ds_001")
        assertTrue(store.loadAllPacks().isEmpty())
        val afterDelDs = store.loadAllScenes().first { it.sceneId == scene2.sceneId }
        assertFalse("ds_001" in afterDelDs.datasetIds)
    }

    @Test
    fun reviewedRadioSignalsBelongToOneRouteAndEmptyMeansExplicitlyNone() {
        val store = RoutePackStore(tempFolder.newFolder("routes"))
        store.savePack(dummyDataset("route_a", "A").copy(
            routeReferenceSignals = setOf("wifi:one"),
            excludedReferenceSignals = setOf("ble:two")
        ))
        store.savePack(dummyDataset("route_b", "B").copy(routeReferenceSignals = emptySet()))
        store.savePack(dummyDataset("legacy", "old"))

        val routes = store.loadAllPacks().associateBy { it.packId }
        assertEquals(setOf("wifi:one"), routes.getValue("route_a").routeReferenceSignals)
        assertEquals(setOf("ble:two"), routes.getValue("route_a").excludedReferenceSignals)
        assertEquals(emptySet<String>(), routes.getValue("route_b").routeReferenceSignals)
        assertEquals(null, routes.getValue("legacy").routeReferenceSignals)
    }

    @Test fun detachWholePlanOnlyWithinItsSceneAndRetainFence() {
        val store = RoutePackStore(tempFolder.newFolder())
        val a = dummyDataset("a","East")
        val b = dummyDataset("b","East side").copy(routeGroupId = a.routeGroupId)
        val c = dummyDataset("c","West")
        val all = listOf(a,b,c).associateBy { it.packId }
        val scene = store.createOrUpdateScene("entry","Entry")
        store.setSceneDatasets(scene.sceneId, listOf("a","b","c"))
        store.setSceneDatasets("home_east", listOf("a"))
        store.updateSceneGeoFence(scene.sceneId, GeoFence(30.0,120.0,420.0))
        val original = store.loadAllScenes().single { it.sceneId == scene.sceneId }
        assertEquals(2, original.plans(all).size)
        store.setSceneDatasets(scene.sceneId, original.withoutPlan(original.plans(all).first()))
        val saved = store.loadAllScenes().associateBy { it.sceneId }
        assertEquals(listOf("c"), saved.getValue("entry").datasetIds)
        assertEquals(listOf("a"), saved.getValue("home_east").datasetIds)
        assertEquals(420.0, saved.getValue("entry").geoFence!!.radiusMeters, 0.0)
    }
}
