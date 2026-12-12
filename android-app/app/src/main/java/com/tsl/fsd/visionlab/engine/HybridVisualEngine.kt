package com.tsl.fsd.visionlab.engine

import com.tsl.fsd.visionlab.model.CommandType
import org.opencv.core.CvType
import org.opencv.core.Mat
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger

/**
 * M5 混合视觉引擎：
 * 统一编排「自适应暗光增强」 + 「OpenCV ORB(500)」 + 「ONNX XFeat / 全局 VPR / YOLO11n」
 * 并按逻辑来向 (routeId::approach) 执行防歧义融合决策，输出仍严格交给 VisionStateMachine 校验时序与围栏。
 */
class HybridVisualEngine(
    private val orbEngine: OrbFeatureEngine,
    private val onnxEngine: OnnxVisualEngine
) {
    private val frameCounter = AtomicInteger(0)
    @Volatile
    private var lastYoloDetections: List<YoloDetection> = emptyList()

    fun clearObservations() {
        lastYoloDetections = emptyList()
        frameCounter.set(0)
    }

    fun matchAcrossPacks(
        yPlane: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        packs: List<MultiPackMatchInput>,
        mode: VisionBackendMode,
        adaptiveLowLight: Boolean = true,
        yoloAssistEnabled: Boolean = true,
        yoloTt100kEnabled: Boolean = false,
        activeSample: String? = null
    ): HybridEngineResult {
        val t0 = System.nanoTime()
        if (width <= 0 || height <= 0 || rowStride < width || packs.isEmpty()) {
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            return HybridEngineResult(mode, IlluminationMetrics(), 0, null, null, null, 0.0, false, emptyList(), ms)
        }

        val (rawGrayBytes, outW, outH) = orbEngine.downsampleYPlane(yPlane, width, height, rowStride)
        if (!orbEngine.init()) {
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            return HybridEngineResult(mode, LowLightPreprocessor.analyzeLumaBytes(rawGrayBytes), 0, null, null, null, 0.0, false, emptyList(), ms)
        }

        val queryGray = Mat(outH, outW, CvType.CV_8UC1)
        val queryEnhanced = Mat()
        return try {
            queryGray.put(0, 0, rawGrayBytes)
            val illum = LowLightPreprocessor.enhanceGrayMat(queryGray, queryEnhanced, adaptiveEnabled = adaptiveLowLight)
            val enhancedBytes = ByteArray(outW * outH)
            queryEnhanced.get(0, 0, enhancedBytes)

            val (orbKpCount, orbResults) = orbEngine.matchEnhancedMatPerPack(queryEnhanced, packs, t0)
            val orbMap = orbResults.associate { it.first.packId to it.second }
            val enhanced = packs.filter { pack ->
                when (pack.mode ?: mode) {
                    VisionBackendMode.ORB_ONLY -> false
                    VisionBackendMode.DL_PRIMARY -> true
                    VisionBackendMode.HYBRID_AUTO -> illum.level != LowLightLevel.NORMAL ||
                        (orbMap[pack.packId]?.inliers ?: 0) < OrbFeatureEngine.MIN_INLIERS_VALID
                }
            }.mapTo(hashSetOf()) { it.packId }
            val deepTemplates = packs.filter { it.packId in enhanced }.flatMap { it.templates }
            val anyPackHasVpr = deepTemplates.any { it.dlFeatures?.vprEmbedding != null }
            val anyPackHasXFeat = deepTemplates.any { it.dlFeatures?.xfeatDescriptors != null }
            val queryVpr = if (anyPackHasVpr) {
                onnxEngine.extractVprFromEnhancedGray(enhancedBytes, outW, outH)
            } else {
                null
            }
            val queryXFeat = if (anyPackHasXFeat) {
                onnxEngine.extractXFeatFromGray(enhancedBytes, outW, outH)
            } else {
                null
            }

            // YOLO 地标辅助检测每 4 帧执行一次，降低端侧算力开销
            val frameIdx = frameCounter.incrementAndGet()
            val anyYoloOn = mode != VisionBackendMode.ORB_ONLY && ((yoloAssistEnabled && onnxEngine.hasYoloModel()) ||
                (yoloTt100kEnabled && onnxEngine.hasTt100kModel()))
            val yoloDetections = if (anyYoloOn && mode != VisionBackendMode.ORB_ONLY) {
                if (frameIdx % 4 == 1) {
                    val coco = if (yoloAssistEnabled && onnxEngine.hasYoloModel()) {
                        onnxEngine.detectYoloFromGray(enhancedBytes, outW, outH)
                    } else {
                        emptyList()
                    }
                    val tt100k = if (yoloTt100kEnabled && onnxEngine.hasTt100kModel()) {
                        onnxEngine.detectTt100kFromGray(enhancedBytes, outW, outH)
                    } else {
                        emptyList()
                    }
                    (tt100k + coco).take(12).also {
                        lastYoloDetections = it
                    }
                } else {
                    lastYoloDetections
                }
            } else {
                emptyList()
            }

            val perPackDetails = ArrayList<Pair<MultiPackMatchInput, HybridMatchDetail>>(packs.size)
            for (pack in packs) {
                val orbRes = orbMap[pack.packId]
                val detail = evaluateSinglePack(
                    pack = pack,
                    orbRes = orbRes,
                    queryVpr = queryVpr.takeIf { pack.packId in enhanced },
                    queryXFeat = queryXFeat.takeIf { pack.packId in enhanced },
                    yoloDetections = yoloDetections,
                    illum = illum,
                    mode = if ((pack.mode ?: mode) == VisionBackendMode.ORB_ONLY) VisionBackendMode.ORB_ONLY else VisionBackendMode.HYBRID_AUTO
                )
                perPackDetails += (pack to detail)
            }

            val ranked = RouteSelection.rank(perPackDetails)
            val top = RouteSelection.stableWinner(perPackDetails, ranked.firstOrNull(), activeSample)
            val second = ranked.getOrNull(1)
            val topDetail = top?.second
            val secondScore = second?.second?.fusedConfidence ?: 0.0
            val conflict = RouteSelection.conflicts(perPackDetails, CONFLICT_SCORE_MARGIN)

            val totalMs = (System.nanoTime() - t0) / 1_000_000.0
            HybridEngineResult(
                backendUsed = top?.first?.mode ?: mode,
                illumination = illum,
                orbKeypoints = orbKpCount,
                bestPackId = top?.first?.packId,
                bestDetail = topDetail,
                secondBestPackId = second?.first?.packId,
                secondBestScore = secondScore,
                ambiguousConflict = conflict,
                yoloDetections = yoloDetections,
                comparisons = perPackDetails.map { it.second },
                latencyMs = totalMs
            )
        } finally {
            queryGray.release()
            queryEnhanced.release()
        }
    }

    private fun evaluateSinglePack(
        pack: MultiPackMatchInput,
        orbRes: OrbMatchResult?,
        queryVpr: FloatArray?,
        queryXFeat: Triple<FloatArray, Int, FloatArray>?,
        yoloDetections: List<YoloDetection>,
        illum: IlluminationMetrics,
        mode: VisionBackendMode
    ): HybridMatchDetail {
        var bestTpl: OrbKeyframeTemplate? = null
        var maxVpr = Double.NEGATIVE_INFINITY
        var vprIndex = -1
        var maxXFeat = -1
        var xfeatIndex = -1
        var bestScore = 0.0
        var bestVprCos = 0.0
        var bestXFeatInliers = 0
        var bestYoloBoost = 0.0
        var bestMatchedBy = "NONE"

        val orbInliers = orbRes?.inliers ?: 0
        val orbGood = orbRes?.goodMatches ?: 0

        for (tpl in pack.templates) {
            val orbScoreForTpl = if (orbRes?.bestSequenceIndex == tpl.sequenceIndex && orbRes.bestLandmarkId == tpl.id && orbInliers >= OrbFeatureEngine.MIN_INLIERS_VALID) {
                (orbInliers / 25.0).coerceIn(0.0, 1.0)
            } else {
                0.0
            }

            val dl = tpl.dlFeatures
            val vprCos = if (queryVpr != null && dl?.vprEmbedding != null) {
                OnnxVisualEngine.cosineSimilarity(queryVpr, dl.vprEmbedding)
            } else {
                0.0
            }

            val xfInliers = if (queryXFeat != null && dl?.xfeatKeypointsXY != null && dl.xfeatDescriptors != null && dl.xfeatDescRows >= 8) {
                onnxEngine.countXFeatHomographyInliers(
                    queryXY = queryXFeat.first,
                    queryCount = queryXFeat.second,
                    queryDesc = queryXFeat.third,
                    trainXY = dl.xfeatKeypointsXY,
                    trainCount = dl.xfeatDescRows,
                    trainDesc = dl.xfeatDescriptors
                )
            } else {
                0
            }

            // Track raw peaks even when no template clears a fusion threshold.
            if (queryVpr != null && dl?.vprEmbedding != null && vprCos > maxVpr) {
                maxVpr = vprCos
                vprIndex = tpl.sequenceIndex
            }
            if (queryXFeat != null && dl?.xfeatKeypointsXY != null && dl.xfeatDescriptors != null &&
                dl.xfeatDescRows >= 8 && xfInliers > maxXFeat) {
                maxXFeat = xfInliers
                xfeatIndex = tpl.sequenceIndex
            }
            val yoloBoost = computeYoloKeywordBoost(tpl.note, yoloDetections)
            val eval = fuseTemplateScores(
                mode = mode,
                illumLevel = illum.level,
                orbScore = orbScoreForTpl,
                orbInliers = if (orbRes?.bestSequenceIndex == tpl.sequenceIndex && orbRes.bestLandmarkId == tpl.id) orbInliers else 0,
                xfeatInliers = xfInliers,
                vprCosine = vprCos,
                yoloBoost = yoloBoost
            )

            if (eval.fusedConfidence > bestScore || (eval.fusedConfidence == bestScore && vprCos > bestVprCos)) {
                bestScore = eval.fusedConfidence
                bestVprCos = vprCos
                bestXFeatInliers = xfInliers
                bestYoloBoost = yoloBoost
                bestMatchedBy = eval.matchedBy
                bestTpl = if (eval.matched) tpl else null
            }
        }

        // 若单模板未突破阈值，仍回传最佳 VPR 余弦分以便 HUD 调试观察
        if (bestTpl == null && queryVpr != null) {
            bestVprCos = pack.templates.mapNotNull { it.dlFeatures?.vprEmbedding }
                .maxOfOrNull { OnnxVisualEngine.cosineSimilarity(queryVpr, it) } ?: 0.0
        }

        return HybridMatchDetail(
            packId = pack.packId,
            orbInliers = orbInliers,
            orbGoodMatches = orbGood,
            xfeatInliers = bestXFeatInliers,
            vprCosine = bestVprCos,
            yoloBoost = bestYoloBoost,
            fusedConfidence = bestScore,
            bestLandmarkId = bestTpl?.id,
            bestSequenceIndex = bestTpl?.sequenceIndex ?: -1,
            isTriggerPoint = bestTpl?.isTriggerPoint ?: false,
            triggerCommand = bestTpl?.triggerCommand ?: CommandType.NONE,
            leadTimeMs = bestTpl?.leadTimeMs ?: 0,
            matchedBy = bestMatchedBy,
            closestOrbIndex = orbRes?.closestIndex ?: -1,
            maxVpr = maxVpr.takeIf { it.isFinite() },
            maxVprIndex = vprIndex,
            maxXFeat = maxXFeat.takeIf { it >= 0 },
            maxXFeatIndex = xfeatIndex,
            hitRegion = orbRes?.takeIf { it.bestSequenceIndex == bestTpl?.sequenceIndex && it.bestLandmarkId == bestTpl.id }?.hitRegion
        )
    }

    companion object {
        const val CONFLICT_SCORE_MARGIN = 0.08
        const val VPR_THRESH_NORMAL = 0.85
        const val VPR_THRESH_LOWLIGHT = 0.79

        data class ScoreFusionOutcome(
            val matched: Boolean,
            val fusedConfidence: Double,
            val matchedBy: String
        )

        /**
         * 纯 Kotlin 多模态融合评分（便于 JVM 单元测试覆盖正常光 / 暗光 / 误报防护边界）。
         */
        fun fuseTemplateScores(
            mode: VisionBackendMode,
            illumLevel: LowLightLevel,
            orbScore: Double,
            orbInliers: Int,
            xfeatInliers: Int,
            vprCosine: Double,
            yoloBoost: Double
        ): ScoreFusionOutcome {
            val orbValid = orbInliers >= OrbFeatureEngine.MIN_INLIERS_VALID && orbScore > 0.0
            val xfeatValid = xfeatInliers >= OnnxVisualEngine.MIN_XFEAT_INLIERS_VALID
            val xfeatScore = if (xfeatValid) (xfeatInliers / 22.0).coerceIn(0.0, 1.0) else 0.0

            val vprThresh = if (illumLevel == LowLightLevel.NORMAL) VPR_THRESH_NORMAL else VPR_THRESH_LOWLIGHT
            val vprValid = vprCosine >= vprThresh
            val vprScore = if (vprValid) {
                ((vprCosine - vprThresh) / (1.0 - vprThresh) * 0.45 + 0.50).coerceIn(0.0, 0.98)
            } else {
                0.0
            }

            return when (mode) {
                VisionBackendMode.ORB_ONLY -> {
                    val conf = if (orbValid) orbScore else 0.0
                    ScoreFusionOutcome(orbValid, conf, if (orbValid) "ORB" else "NONE")
                }
                VisionBackendMode.DL_PRIMARY -> {
                    val dlCore = maxOf(xfeatScore, vprScore)
                    val matched = xfeatValid || vprValid
                    val conf = if (matched) (dlCore + yoloBoost).coerceIn(0.0, 1.0) else 0.0
                    val tag = when {
                        xfeatValid && vprValid -> "XFeat+VPR"
                        xfeatValid -> "XFeat"
                        vprValid -> "VPR"
                        else -> "NONE"
                    }
                    ScoreFusionOutcome(matched, conf, tag)
                }
                VisionBackendMode.HYBRID_AUTO -> {
                    // 正常光照下 ORB 几何内点为主，暗光时 ORB/XFeat/VPR 互补融合
                    val dlSupport = maxOf(xfeatScore, vprScore)
                    val matched = orbValid || xfeatValid || vprValid
                    val baseConf = when {
                        orbValid && dlSupport > 0.0 -> (0.55 * orbScore + 0.45 * dlSupport).coerceIn(0.0, 1.0)
                        orbValid -> orbScore
                        xfeatValid -> xfeatScore
                        vprValid -> vprScore
                        else -> 0.0
                    }
                    val conf = if (matched) (baseConf + yoloBoost).coerceIn(0.0, 1.0) else 0.0
                    val tag = buildList {
                        if (orbValid) add("ORB")
                        if (xfeatValid) add("XFeat")
                        if (vprValid) add("VPR")
                        if (matched && yoloBoost > 0.0) add("YOLO")
                    }.ifEmpty { listOf("NONE") }.joinToString("+")
                    ScoreFusionOutcome(matched, conf, tag)
                }
            }
        }

        fun computeYoloKeywordBoost(landmarkId: String, detections: List<YoloDetection>): Double {
            if (landmarkId.isBlank() || detections.isEmpty()) return 0.0
            val lowerId = landmarkId.lowercase()
            val matched = detections.any { det ->
                val labelLower = det.label.lowercase()
                det.confidence >= 0.40f && (lowerId.contains(labelLower) || labelLower.contains(lowerId))
            }
            return if (matched) 0.08 else 0.0
        }
    }
}
