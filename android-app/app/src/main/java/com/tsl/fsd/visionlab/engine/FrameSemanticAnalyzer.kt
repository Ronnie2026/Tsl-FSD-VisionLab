package com.tsl.fsd.visionlab.engine

import android.graphics.Bitmap
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.LabelEntry
import org.json.JSONArray
import org.json.JSONObject
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfDouble
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint
import org.opencv.core.Size
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import kotlin.math.max
import kotlin.math.roundToInt

data class FrameQualitySummary(
    val keypointCount: Int,
    val meanLuma: Double,
    val lightLevel: LowLightLevel,
    val sharpnessScore: Double,
    val isBlurry: Boolean,
    val suitableForKeypoint: Boolean,
    val qualitySummaryZh: String
)

data class SemanticKeyframeRecord(
    val landmarkId: String,
    val sequenceIndex: Int,
    val videoSeconds: Double?,
    val command: String,
    val directionZh: String,
    val purposeNote: String,
    val quality: FrameQualitySummary,
    val detections: List<YoloDetection>
)

/**
 * 标注阶段辅助语义与帧质量分析器：
 * 1. 实时评估预览帧清晰度 (Laplacian)、亮度 (Luma) 与 ORB 特征点数，指导选出最稳关键帧；
 * 2. 若已加载 YOLO11n ONNX 则输出真实目标检测框；否则基于 Canny 轮廓提取高对比度显著地标候选框；
 * 3. 与连续视觉序列包同步生成双份输出：<packId>_semantic_det.json。
 */
object FrameSemanticAnalyzer {

    private const val TARGET_WIDTH = 480
    private const val BLUR_LAPLACIAN_THRESH = 42.0
    private const val MIN_GOOD_KEYPOINTS = 60

    fun classifyFrameQuality(
        keypointCount: Int,
        meanLuma: Double,
        sharpnessScore: Double
    ): FrameQualitySummary {
        val illum = LowLightPreprocessor.classifyIllumination(meanLuma, if (meanLuma < 50.0) 0.6 else 0.15)
        val isBlurry = sharpnessScore < BLUR_LAPLACIAN_THRESH
        val suitable = !isBlurry && keypointCount >= MIN_GOOD_KEYPOINTS
        val summary = buildString {
            append(if (isBlurry) "偏模糊" else "清晰")
            append(" · 特征点:")
            append(keypointCount)
            append(" · ")
            append(illum.level.labelZh)
            append(if (suitable) " · 适合打点" else " · 建议±0.5s找更稳帧")
        }
        return FrameQualitySummary(
            keypointCount = keypointCount,
            meanLuma = meanLuma,
            lightLevel = illum.level,
            sharpnessScore = sharpnessScore,
            isBlurry = isBlurry,
            suitableForKeypoint = suitable,
            qualitySummaryZh = summary
        )
    }

    fun analyzeBitmap(
        bitmap: Bitmap,
        orbEngine: OrbFeatureEngine,
        onnxEngine: OnnxVisualEngine? = null,
        includeSemanticBoxes: Boolean = true
    ): Pair<FrameQualitySummary, List<YoloDetection>> {
        if (!orbEngine.init()) {
            return FrameQualitySummary(0, 128.0, LowLightLevel.NORMAL, 0.0, false, false, "OpenCV 未就绪") to emptyList()
        }

        val rgba = Mat()
        val gray = Mat()
        val resized = Mat()
        val enhanced = Mat()
        val lap = Mat()
        val keypoints = MatOfKeyPoint()
        return try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            val srcW = gray.cols()
            val srcH = gray.rows()
            val workMat = if (srcW > TARGET_WIDTH) {
                val targetH = max(1, (srcH.toDouble() * TARGET_WIDTH / srcW).roundToInt())
                Imgproc.resize(gray, resized, Size(TARGET_WIDTH.toDouble(), targetH.toDouble()))
                resized
            } else {
                gray
            }

            val illum = LowLightPreprocessor.enhanceGrayMat(workMat, enhanced, adaptiveEnabled = true)
            Imgproc.Laplacian(workMat, lap, CvType.CV_64F)
            val meanMat = MatOfDouble()
            val stdMat = MatOfDouble()
            val sharpness = try {
                Core.meanStdDev(lap, meanMat, stdMat)
                val std = stdMat.get(0, 0)?.firstOrNull() ?: 0.0
                std * std
            } finally {
                meanMat.release()
                stdMat.release()
            }

            val orb = ORB.create(500)
            orb.detect(enhanced, keypoints)
            val kpCount = keypoints.toArray().size
            val quality = classifyFrameQuality(kpCount, illum.meanLuma, sharpness)

            val detections = if (!includeSemanticBoxes) {
                emptyList()
            } else if (onnxEngine != null && (onnxEngine.hasYoloModel() || onnxEngine.hasTt100kModel())) {
                val bytes = ByteArray(enhanced.rows() * enhanced.cols())
                enhanced.get(0, 0, bytes)
                val tt = if (onnxEngine.hasTt100kModel()) onnxEngine.detectTt100kFromGray(bytes, enhanced.cols(), enhanced.rows()) else emptyList()
                val coco = if (onnxEngine.hasYoloModel()) onnxEngine.detectYoloFromGray(bytes, enhanced.cols(), enhanced.rows()) else emptyList()
                (tt + coco).take(12)
            } else {
                extractSalientLandmarkBoxes(enhanced)
            }
            quality to detections
        } catch (_: Throwable) {
            FrameQualitySummary(0, 128.0, LowLightLevel.NORMAL, 0.0, false, false, "帧分析失败") to emptyList()
        } finally {
            rgba.release()
            gray.release()
            resized.release()
            enhanced.release()
            lap.release()
            keypoints.release()
        }
    }

    private fun extractSalientLandmarkBoxes(grayEnhanced: Mat): List<YoloDetection> {
        val w = grayEnhanced.cols().toFloat()
        val h = grayEnhanced.rows().toFloat()
        if (w <= 1f || h <= 1f) return emptyList()

        val edges = Mat()
        val hierarchy = Mat()
        val contours = ArrayList<MatOfPoint>()
        return try {
            Imgproc.Canny(grayEnhanced, edges, 60.0, 150.0)
            Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
            val frameArea = w * h
            val boxes = contours.mapNotNull { c ->
                val rect = Imgproc.boundingRect(c)
                val area = rect.width * rect.height.toFloat()
                val ratio = area / frameArea
                if (ratio in 0.015f..0.38f && rect.width >= 20 && rect.height >= 20) {
                    YoloDetection(
                        classId = -1,
                        label = "显著地标区",
                        confidence = (ratio * 4.5f).coerceIn(0.35f, 0.92f),
                        cx = (rect.x + rect.width * 0.5f) / w,
                        cy = (rect.y + rect.height * 0.5f) / h,
                        width = rect.width / w,
                        height = rect.height / h
                    )
                } else {
                    null
                }
            }
            OnnxYoloDetector.applyNms(boxes, iouThresh = 0.40f, maxDetections = 4)
        } catch (_: Throwable) {
            emptyList()
        } finally {
            edges.release()
            hierarchy.release()
            contours.forEach { it.release() }
        }
    }

    fun buildSemanticDatasetJson(
        packId: String,
        routeId: String,
        displayName: String,
        approach: String,
        lighting: String,
        purposeNote: String,
        records: List<SemanticKeyframeRecord>,
        voiceMemos: List<com.tsl.fsd.visionlab.model.VoiceMemoEntry> = emptyList()
    ): String {
        val kfArr = JSONArray()
        records.forEach { rec ->
            val detArr = JSONArray()
            rec.detections.forEach { det ->
                detArr.put(JSONObject().apply {
                    put("class_id", det.classId)
                    put("label", det.label)
                    put("source", if (det.classId >= 0) "yolo_onnx" else "opencv_salient_roi")
                    put("confidence", det.confidence.toDouble())
                    put("bbox_norm_xywh", JSONArray().apply {
                        put(det.cx.toDouble())
                        put(det.cy.toDouble())
                        put(det.width.toDouble())
                        put(det.height.toDouble())
                    })
                })
            }
            kfArr.put(JSONObject().apply {
                put("landmark_id", rec.landmarkId)
                put("sequence_index", rec.sequenceIndex)
                if (rec.videoSeconds != null) put("video_seconds", rec.videoSeconds)
                put("intent_command", rec.command)
                put("intent_zh", rec.directionZh)
                put("purpose_note", rec.purposeNote)
                put("semantics", JSONObject().apply {
                    put("light_level", rec.quality.lightLevel.name)
                    put("light_zh", rec.quality.lightLevel.labelZh)
                    put("mean_luma", rec.quality.meanLuma)
                    put("sharpness_score", rec.quality.sharpnessScore)
                    put("is_blurry", rec.quality.isBlurry)
                    put("orb_keypoints", rec.quality.keypointCount)
                    put("suitable_for_keypoint", rec.quality.suitableForKeypoint)
                })
                put("detections", detArr)
            })
        }

        val root = JSONObject().apply {
            put("schema_version", "1.0")
            put("dataset_id", packId)
            put("route_id", routeId)
            put("display_name", displayName)
            put("approach", approach)
            put("lighting", lighting)
            put("purpose_note", purposeNote)
            put("keyframe_count", records.size)
            put("keyframes", kfArr)
            if (voiceMemos.isNotEmpty()) {
                put("voice_memo_count", voiceMemos.size)
                put("voice_memos", com.tsl.fsd.visionlab.model.VoiceMemoEntry.toJsonArray(voiceMemos))
            }
        }
        return root.toString(2)
    }
}
