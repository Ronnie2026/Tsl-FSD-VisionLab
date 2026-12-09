package com.tsl.fsd.visionlab

import com.tsl.fsd.visionlab.engine.DlKeyframeFeatures
import com.tsl.fsd.visionlab.engine.FrameSemanticAnalyzer
import com.tsl.fsd.visionlab.engine.HybridVisualEngine
import com.tsl.fsd.visionlab.engine.LowLightLevel
import com.tsl.fsd.visionlab.engine.LowLightPreprocessor
import com.tsl.fsd.visionlab.engine.OnnxVisualEngine
import com.tsl.fsd.visionlab.engine.OnnxYoloDetector
import com.tsl.fsd.visionlab.engine.OrbKeyframeTemplate
import com.tsl.fsd.visionlab.engine.SemanticKeyframeRecord
import com.tsl.fsd.visionlab.engine.VisionBackendMode
import com.tsl.fsd.visionlab.engine.YoloDetection
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoFence
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.recorder.OrbRoutePack
import com.tsl.fsd.visionlab.recorder.RoutePackStore
import com.tsl.fsd.visionlab.ui.evaluateLabelHealth
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class M5DeepVisionEngineTest {

    @Test
    fun `lowlight preprocessor classifies normal dim and dark frames`() {
        val darkBytes = ByteArray(100) { 25.toByte() }
        val darkMetrics = LowLightPreprocessor.analyzeLumaBytes(darkBytes)
        assertEquals(LowLightLevel.DARK, darkMetrics.level)
        assertEquals(0.48, darkMetrics.gammaApplied, 1e-4)

        val dimBytes = ByteArray(100) { 70.toByte() }
        val dimMetrics = LowLightPreprocessor.analyzeLumaBytes(dimBytes)
        assertEquals(LowLightLevel.DIM, dimMetrics.level)
        assertEquals(0.68, dimMetrics.gammaApplied, 1e-4)

        val normalBytes = ByteArray(100) { 140.toByte() }
        val normalMetrics = LowLightPreprocessor.analyzeLumaBytes(normalBytes)
        assertEquals(LowLightLevel.NORMAL, normalMetrics.level)
        assertEquals(1.0, normalMetrics.gammaApplied, 1e-4)

        val lut = LowLightPreprocessor.buildGammaLut(0.48)
        assertTrue((lut[30].toInt() and 0xFF) > 30)
    }

    @Test
    fun `vpr normalization and cosine similarity behave accurately`() {
        val a = OnnxVisualEngine.l2Normalize(floatArrayOf(3f, 4f, 0f))
        val b = OnnxVisualEngine.l2Normalize(floatArrayOf(6f, 8f, 0f))
        val c = OnnxVisualEngine.l2Normalize(floatArrayOf(0f, 0f, 5f))

        assertEquals(1.0, OnnxVisualEngine.cosineSimilarity(a, b), 1e-5)
        assertEquals(0.0, OnnxVisualEngine.cosineSimilarity(a, c), 1e-5)
    }

    @Test
    fun `xfeat topk extraction and mutual nearest neighbor matching`() {
        val gh = 4
        val gw = 4
        val descTensor = Array(64) { d ->
            Array(gh) { y ->
                FloatArray(gw) { x ->
                    if (d == (y * gw + x) % 64) 1.0f else 0.0f
                }
            }
        }
        val relMap = Array(gh) { y ->
            FloatArray(gw) { x ->
                (y * gw + x + 1) / 20.0f
            }
        }
        val extracted = OnnxVisualEngine.selectTopKXFeatFeatures(descTensor, relMap, topK = 10)
        assertNotNull(extracted)
        val (xy, count, desc) = extracted!!
        assertEquals(10, count)
        assertEquals(20, xy.size)
        assertEquals(10 * 64, desc.size)

        val matches = OnnxVisualEngine.findMutualNearestMatches(
            queryDesc = desc,
            queryCount = count,
            trainDesc = desc,
            trainCount = count
        )
        assertEquals(10, matches.size)
        assertTrue(matches.all { it.first == it.second })
    }

    @Test
    fun `yolo output decoding and nms suppress overlapping boxes`() {
        // [1, 6, 3]: 2 classes (class0, class1), 3 anchors
        val raw = arrayOf(
            arrayOf(
                floatArrayOf(320f, 324f, 100f), // cx
                floatArrayOf(320f, 322f, 100f), // cy
                floatArrayOf(100f, 98f, 60f),   // w
                floatArrayOf(100f, 98f, 60f),   // h
                floatArrayOf(0.90f, 0.80f, 0.20f), // cls 0
                floatArrayOf(0.10f, 0.15f, 0.75f)  // cls 1
            )
        )
        val dets = OnnxYoloDetector.decodeRawOutput(
            rawValue = raw,
            confThresh = 0.40f,
            iouThresh = 0.45f,
            classNames = listOf("traffic light", "stop sign")
        )
        assertEquals(2, dets.size)
        assertEquals("红绿灯", dets[0].label)
        assertEquals("停车牌", dets[1].label)
    }

    @Test
    fun `hybrid score fusion falls back to dl in dark garage and keeps precision guard`() {
        // 1. 暗光环境下 ORB 失锁(0内点)，VPR 余弦 0.83 激活融合命中
        val darkHit = HybridVisualEngine.fuseTemplateScores(
            mode = VisionBackendMode.HYBRID_AUTO,
            illumLevel = LowLightLevel.DARK,
            orbScore = 0.0,
            orbInliers = 0,
            xfeatInliers = 0,
            vprCosine = 0.83,
            yoloBoost = 0.08
        )
        assertTrue(darkHit.matched)
        assertTrue(darkHit.fusedConfidence > 0.60)
        assertEquals("VPR+YOLO", darkHit.matchedBy)

        // 2. 暗光且 VPR 分数不足阈值 -> 必须保持静默，绝不误报
        val darkReject = HybridVisualEngine.fuseTemplateScores(
            mode = VisionBackendMode.HYBRID_AUTO,
            illumLevel = LowLightLevel.DARK,
            orbScore = 0.0,
            orbInliers = 3,
            xfeatInliers = 4,
            vprCosine = 0.62,
            yoloBoost = 0.08
        )
        assertFalse(darkReject.matched)
        assertEquals(0.0, darkReject.fusedConfidence, 1e-6)

        // 3. ORB_ONLY 模式忽略 DL 信号
        val orbOnlyReject = HybridVisualEngine.fuseTemplateScores(
            mode = VisionBackendMode.ORB_ONLY,
            illumLevel = LowLightLevel.DARK,
            orbScore = 0.0,
            orbInliers = 4,
            xfeatInliers = 18,
            vprCosine = 0.95,
            yoloBoost = 0.08
        )
        assertFalse(orbOnlyReject.matched)

        // 4. YOLO 关键字匹配加成
        val boost = HybridVisualEngine.computeYoloKeywordBoost(
            landmarkId = "东门红绿灯左转",
            detections = listOf(YoloDetection(9, "红绿灯", 0.85f, 0.5f, 0.3f, 0.1f, 0.2f))
        )
        assertEquals(0.08, boost, 1e-6)
    }

    @Test
    fun `route pack store persists and restores dl features with backward compatibility`() {
        val tempDir = Files.createTempDirectory("m5_pack_test").toFile()
        try {
            val store = RoutePackStore(tempDir)
            val vprVec = floatArrayOf(0.5f, -0.5f, 0.5f, 0.5f)
            val xfXy = floatArrayOf(12f, 24f, 48f, 96f)
            val xfDesc = FloatArray(128) { idx -> idx * 0.01f }

            val pack = OrbRoutePack(
                packId = "ds_m5_test",
                routeId = "company_b2",
                displayName = "B2地库夜测",
                routeVersion = "v1.2-m5-hybrid",
                approach = "进地库",
                lighting = "地库暗光",
                lens = LensType.LENS_1X,
                allowGarageInherit = true,
                fence = GeoFence(31.24, 121.48, 150.0),
                keyframes = listOf(
                    OrbKeyframeTemplate(
                        id = "b2_ramp",
                        sequenceIndex = 0,
                        keypointsXY = floatArrayOf(10f, 20f),
                        descriptorRows = 1,
                        descriptorCols = 32,
                        descriptorBytes = ByteArray(32) { 7 },
                        isTriggerPoint = true,
                        triggerCommand = CommandType.RIGHT_TURN,
                        leadTimeMs = 2400,
                        dlFeatures = DlKeyframeFeatures(
                            vprEmbedding = vprVec,
                            xfeatKeypointsXY = xfXy,
                            xfeatDescRows = 2,
                            xfeatDescCols = 64,
                            xfeatDescriptors = xfDesc
                        )
                    )
                ),
                createdAtMs = 1765267200000L
            )

            store.savePack(pack)
            val loaded = store.loadAllPacks()
            assertEquals(1, loaded.size)
            val restored = loaded.first()
            assertTrue(restored.hasDlFeatures())
            val dl = restored.keyframes.first().dlFeatures
            assertNotNull(dl)
            assertArrayEquals(vprVec, dl!!.vprEmbedding!!, 1e-6f)
            assertArrayEquals(xfXy, dl.xfeatKeypointsXY!!, 1e-6f)
            assertArrayEquals(xfDesc, dl.xfeatDescriptors!!, 1e-6f)
            assertEquals(2, dl.xfeatDescRows)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `evaluateLabelHealth catches gap over 5s and confirms healthy sequence`() {
        val emptyRes = evaluateLabelHealth(emptyList(), 10f)
        assertFalse(emptyRes.first)

        val tooWideGap = listOf(
            LabelEntry(1, "s", "r", "road", "1x", "南向北", 1.0, null, "不提示", "NONE"),
            LabelEntry(1, "s", "r", "road", "1x", "南向北", 8.5, null, "左转", "LEFT_TURN")
        )
        val gapRes = evaluateLabelHealth(tooWideGap, 12f)
        assertFalse(gapRes.first)
        assertTrue(gapRes.second.contains("5 秒"))

        val healthy = listOf(
            LabelEntry(1, "s", "r", "road", "1x", "南向北", 2.0, null, "不提示", "NONE"),
            LabelEntry(1, "s", "r", "road", "1x", "南向北", 5.0, null, "不提示", "NONE"),
            LabelEntry(1, "s", "r", "road", "1x", "南向北", 7.2, null, "左转", "LEFT_TURN")
        )
        val okRes = evaluateLabelHealth(healthy, 10f)
        assertTrue(okRes.first)
    }

    @Test
    fun `frame semantic analyzer classifies quality and builds dual output json`() {
        val goodQ = FrameSemanticAnalyzer.classifyFrameQuality(keypointCount = 240, meanLuma = 120.0, sharpnessScore = 95.0)
        assertTrue(goodQ.suitableForKeypoint)
        assertFalse(goodQ.isBlurry)
        assertEquals(LowLightLevel.NORMAL, goodQ.lightLevel)

        val blurryQ = FrameSemanticAnalyzer.classifyFrameQuality(keypointCount = 25, meanLuma = 35.0, sharpnessScore = 18.0)
        assertFalse(blurryQ.suitableForKeypoint)
        assertTrue(blurryQ.isBlurry)
        assertEquals(LowLightLevel.DARK, blurryQ.lightLevel)

        val json = FrameSemanticAnalyzer.buildSemanticDatasetJson(
            packId = "ds_1",
            routeId = "home_east",
            displayName = "小区东门",
            approach = "南向北",
            lighting = "白天",
            purposeNote = "下班回家进东门",
            records = listOf(
                SemanticKeyframeRecord(
                    landmarkId = "gate_1",
                    sequenceIndex = 0,
                    videoSeconds = 4.2,
                    command = "LEFT_TURN",
                    directionZh = "左转",
                    purposeNote = "下班回家进东门",
                    quality = goodQ,
                    detections = listOf(YoloDetection(-1, "显著地标区", 0.72f, 0.5f, 0.4f, 0.2f, 0.18f))
                )
            )
        )
        assertTrue(json.contains("\"schema_version\": \"1.0\""))
        assertTrue(json.contains("\"opencv_salient_roi\""))
        assertTrue(json.contains("\"intent_command\": \"LEFT_TURN\""))
        assertTrue(json.contains("\"orb_keypoints\": 240"))
    }

    @Test
    fun `tt100k 42-class decoder maps chinese traffic signs accurately`() {
        assertEquals(42, OnnxYoloDetector.TT100K_CLASSES.size)
        // [1, 4 + 42, 2]
        val matrix = Array(46) { FloatArray(2) }
        matrix[0][0] = 320f; matrix[1][0] = 200f; matrix[2][0] = 60f; matrix[3][0] = 60f
        matrix[4 + 2][0] = 0.88f // index 2 = i5 (左转标志)
        matrix[0][1] = 150f; matrix[1][1] = 180f; matrix[2][1] = 50f; matrix[3][1] = 50f
        matrix[4 + 34][1] = 0.79f // index 34 = pn (禁止停车)

        val dets = OnnxYoloDetector.decodeRawOutput(
            rawValue = arrayOf(matrix),
            confThresh = 0.35f,
            iouThresh = 0.45f,
            classNames = OnnxYoloDetector.TT100K_CLASSES
        )
        assertEquals(2, dets.size)
        assertEquals("左转标志(i5)", dets[0].label)
        assertEquals("禁止停车(pn)", dets[1].label)
    }
}
