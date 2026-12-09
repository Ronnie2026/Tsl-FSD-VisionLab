package com.tsl.fsd.visionlab.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import com.tsl.fsd.visionlab.logging.AppLogManager
import org.opencv.calib3d.Calib3d
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.sqrt

/**
 * M5 深度学习推理引擎（VPR 全局向量 + XFeat 64D 局部特征与几何校验）。
 */
class OnnxVisualEngine(
    private val modelManager: OnnxModelManager
) {
    fun hasAnyVisionModel(): Boolean =
        modelManager.getSession(OnnxModelKind.VPR_GLOBAL) != null ||
            modelManager.getSession(OnnxModelKind.XFEAT_LOCAL) != null

    fun hasYoloModel(): Boolean = modelManager.getSession(OnnxModelKind.YOLO_LANDMARK) != null

    fun hasTt100kModel(): Boolean = modelManager.getSession(OnnxModelKind.YOLO_TT100K) != null

    /**
     * 从 Bitmap 抽取关键帧深度特征（用于离线建库 / 补提数据集特征）。
     */
    fun extractKeyframeFeatures(bitmap: Bitmap): DlKeyframeFeatures {
        val vpr = extractVprFromBitmap(bitmap)
        val xfeat = extractXFeatFromBitmap(bitmap)
        return DlKeyframeFeatures(
            vprEmbedding = vpr,
            xfeatKeypointsXY = xfeat?.first,
            xfeatDescRows = xfeat?.second ?: 0,
            xfeatDescCols = XFEAT_DESC_DIM,
            xfeatDescriptors = xfeat?.third
        )
    }

    fun extractVprFromBitmap(bitmap: Bitmap): FloatArray? {
        val env = modelManager.getEnvironment() ?: return null
        val session = modelManager.getSession(OnnxModelKind.VPR_GLOBAL) ?: return null
        val scaled = Bitmap.createScaledBitmap(bitmap, VPR_INPUT_SIZE, VPR_INPUT_SIZE, true)
        val pixels = IntArray(VPR_INPUT_SIZE * VPR_INPUT_SIZE)
        scaled.getPixels(pixels, 0, VPR_INPUT_SIZE, 0, 0, VPR_INPUT_SIZE, VPR_INPUT_SIZE)
        if (scaled !== bitmap) scaled.recycle()

        val plane = VPR_INPUT_SIZE * VPR_INPUT_SIZE
        val chw = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val px = pixels[i]
            val r = ((px ushr 16) and 0xFF) / 255.0f
            val g = ((px ushr 8) and 0xFF) / 255.0f
            val b = (px and 0xFF) / 255.0f
            chw[i] = (r - IMAGENET_MEAN[0]) / IMAGENET_STD[0]
            chw[plane + i] = (g - IMAGENET_MEAN[1]) / IMAGENET_STD[1]
            chw[2 * plane + i] = (b - IMAGENET_MEAN[2]) / IMAGENET_STD[2]
        }
        return runVprInference(env, session, chw)
    }

    fun extractVprFromEnhancedGray(grayBytes: ByteArray, srcW: Int, srcH: Int): FloatArray? {
        val env = modelManager.getEnvironment() ?: return null
        val session = modelManager.getSession(OnnxModelKind.VPR_GLOBAL) ?: return null
        if (grayBytes.isEmpty() || srcW <= 0 || srcH <= 0) return null

        val plane = VPR_INPUT_SIZE * VPR_INPUT_SIZE
        val chw = FloatArray(3 * plane)
        for (dy in 0 until VPR_INPUT_SIZE) {
            val sy = (dy * srcH / VPR_INPUT_SIZE).coerceIn(0, srcH - 1)
            val srcRow = sy * srcW
            val dstRow = dy * VPR_INPUT_SIZE
            for (dx in 0 until VPR_INPUT_SIZE) {
                val sx = (dx * srcW / VPR_INPUT_SIZE).coerceIn(0, srcW - 1)
                val v = (grayBytes[srcRow + sx].toInt() and 0xFF) / 255.0f
                val outIdx = dstRow + dx
                chw[outIdx] = (v - IMAGENET_MEAN[0]) / IMAGENET_STD[0]
                chw[plane + outIdx] = (v - IMAGENET_MEAN[1]) / IMAGENET_STD[1]
                chw[2 * plane + outIdx] = (v - IMAGENET_MEAN[2]) / IMAGENET_STD[2]
            }
        }
        return runVprInference(env, session, chw)
    }

    private fun runVprInference(env: OrtEnvironment, session: OrtSession, chw: FloatArray): FloatArray? {
        val inputName = session.inputNames.firstOrNull() ?: return null
        val tensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(chw),
            longArrayOf(1L, 3L, VPR_INPUT_SIZE.toLong(), VPR_INPUT_SIZE.toLong())
        )
        return try {
            session.run(mapOf(inputName to tensor)).use { out ->
                @Suppress("UNCHECKED_CAST")
                val raw = out[0].value as? Array<FloatArray> ?: return null
                val vec = raw.firstOrNull() ?: return null
                l2Normalize(vec)
            }
        } catch (t: Throwable) {
            AppLogManager.e(TAG, "VPR ONNX 推理失败", t)
            null
        } finally {
            tensor.close()
        }
    }

    /**
     * @return Triple(keypointsXY [2*K], rowCount K, descriptors [K*64])
     */
    fun extractXFeatFromBitmap(bitmap: Bitmap, topK: Int = XFEAT_TOP_K): Triple<FloatArray, Int, FloatArray>? {
        val scaled = Bitmap.createScaledBitmap(bitmap, XFEAT_INPUT_W, XFEAT_INPUT_H, true)
        val pixels = IntArray(XFEAT_INPUT_W * XFEAT_INPUT_H)
        scaled.getPixels(pixels, 0, XFEAT_INPUT_W, 0, 0, XFEAT_INPUT_W, XFEAT_INPUT_H)
        if (scaled !== bitmap) scaled.recycle()

        val gray = ByteArray(pixels.size) { i ->
            val px = pixels[i]
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            ((77 * r + 150 * g + 29 * b) shr 8).coerceIn(0, 255).toByte()
        }
        return extractXFeatFromGray(gray, XFEAT_INPUT_W, XFEAT_INPUT_H, topK)
    }

    fun extractXFeatFromGray(
        grayBytes: ByteArray,
        srcW: Int,
        srcH: Int,
        topK: Int = XFEAT_TOP_K
    ): Triple<FloatArray, Int, FloatArray>? {
        val env = modelManager.getEnvironment() ?: return null
        val session = modelManager.getSession(OnnxModelKind.XFEAT_LOCAL) ?: return null
        if (grayBytes.isEmpty() || srcW <= 0 || srcH <= 0) return null

        val inputBuf = FloatArray(XFEAT_INPUT_W * XFEAT_INPUT_H)
        for (dy in 0 until XFEAT_INPUT_H) {
            val sy = (dy * srcH / XFEAT_INPUT_H).coerceIn(0, srcH - 1)
            val srcRow = sy * srcW
            val dstRow = dy * XFEAT_INPUT_W
            for (dx in 0 until XFEAT_INPUT_W) {
                val sx = (dx * srcW / XFEAT_INPUT_W).coerceIn(0, srcW - 1)
                inputBuf[dstRow + dx] = (grayBytes[srcRow + sx].toInt() and 0xFF) / 255.0f
            }
        }

        val inputName = session.inputNames.firstOrNull() ?: return null
        val tensor = OnnxTensor.createTensor(
            env,
            FloatBuffer.wrap(inputBuf),
            longArrayOf(1L, 1L, XFEAT_INPUT_H.toLong(), XFEAT_INPUT_W.toLong())
        )
        return try {
            session.run(mapOf(inputName to tensor)).use { result ->
                // descriptors: [1, 64, gh, gw], keypoints: [1, 65, gh, gw], reliability: [1, 1, gh, gw]
                @Suppress("UNCHECKED_CAST")
                val descBatch = result[0].value as? Array<Array<Array<FloatArray>>> ?: return null
                @Suppress("UNCHECKED_CAST")
                val relBatch = result[2].value as? Array<Array<Array<FloatArray>>> ?: return null
                val descTensor = descBatch.firstOrNull() ?: return null // [64, gh, gw]
                val relMap = relBatch.firstOrNull()?.firstOrNull() ?: return null // [gh, gw]
                selectTopKXFeatFeatures(descTensor, relMap, topK)
            }
        } catch (t: Throwable) {
            AppLogManager.e(TAG, "XFeat ONNX 推理失败", t)
            null
        } finally {
            tensor.close()
        }
    }

    fun detectYoloFromGray(grayBytes: ByteArray, srcW: Int, srcH: Int): List<YoloDetection> {
        val env = modelManager.getEnvironment() ?: return emptyList()
        val session = modelManager.getSession(OnnxModelKind.YOLO_LANDMARK) ?: return emptyList()
        return OnnxYoloDetector.detectFromGrayBuffer(env, session, grayBytes, srcW, srcH, classNames = OnnxYoloDetector.COCO_CLASSES)
    }

    fun detectTt100kFromGray(grayBytes: ByteArray, srcW: Int, srcH: Int): List<YoloDetection> {
        val env = modelManager.getEnvironment() ?: return emptyList()
        val session = modelManager.getSession(OnnxModelKind.YOLO_TT100K) ?: return emptyList()
        return OnnxYoloDetector.detectFromGrayBuffer(env, session, grayBytes, srcW, srcH, confThresh = 0.35f, classNames = OnnxYoloDetector.TT100K_CLASSES)
    }

    fun countXFeatHomographyInliers(
        queryXY: FloatArray,
        queryCount: Int,
        queryDesc: FloatArray,
        trainXY: FloatArray,
        trainCount: Int,
        trainDesc: FloatArray
    ): Int {
        val matches = findMutualNearestMatches(
            queryDesc = queryDesc,
            queryCount = queryCount,
            trainDesc = trainDesc,
            trainCount = trainCount,
            dim = XFEAT_DESC_DIM,
            cosThresh = XFEAT_COS_THRESH
        )
        if (matches.size < MIN_GOOD_XFEAT) return 0

        val srcList = ArrayList<Point>(matches.size)
        val dstList = ArrayList<Point>(matches.size)
        for ((qi, ti) in matches) {
            if ((qi * 2 + 1) < queryXY.size && (ti * 2 + 1) < trainXY.size) {
                srcList += Point(queryXY[qi * 2].toDouble(), queryXY[qi * 2 + 1].toDouble())
                dstList += Point(trainXY[ti * 2].toDouble(), trainXY[ti * 2 + 1].toDouble())
            }
        }
        if (srcList.size < MIN_GOOD_XFEAT) return 0

        val srcMat = MatOfPoint2f()
        val dstMat = MatOfPoint2f()
        val mask = Mat()
        var homography: Mat? = null
        return try {
            srcMat.fromList(srcList)
            dstMat.fromList(dstList)
            homography = Calib3d.findHomography(srcMat, dstMat, Calib3d.RANSAC, 6.0, mask)
            if (homography.empty() || mask.empty()) {
                0
            } else {
                val maskBytes = ByteArray(mask.rows() * mask.cols())
                mask.get(0, 0, maskBytes)
                maskBytes.count { it.toInt() != 0 }
            }
        } catch (_: Throwable) {
            0
        } finally {
            srcMat.release()
            dstMat.release()
            mask.release()
            homography?.release()
        }
    }

    companion object {
        private const val TAG = "OnnxVisualEngine"
        const val VPR_INPUT_SIZE = 224
        const val XFEAT_INPUT_W = 480
        const val XFEAT_INPUT_H = 352
        const val XFEAT_DESC_DIM = 64
        const val XFEAT_TOP_K = 220
        const val XFEAT_COS_THRESH = 0.80f
        const val MIN_GOOD_XFEAT = 8
        const val MIN_XFEAT_INLIERS_VALID = 10

        private val IMAGENET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val IMAGENET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

        fun l2Normalize(vec: FloatArray): FloatArray {
            var sumSq = 0.0
            for (v in vec) sumSq += v * v
            val invNorm = if (sumSq > 1e-12) (1.0 / sqrt(sumSq)).toFloat() else 0f
            return FloatArray(vec.size) { i -> vec[i] * invNorm }
        }

        fun cosineSimilarity(a: FloatArray, b: FloatArray): Double {
            if (a.isEmpty() || a.size != b.size) return 0.0
            var dot = 0.0
            var na = 0.0
            var nb = 0.0
            for (i in a.indices) {
                val va = a[i].toDouble()
                val vb = b[i].toDouble()
                dot += va * vb
                na += va * va
                nb += vb * vb
            }
            val denom = sqrt(na) * sqrt(nb)
            return if (denom > 1e-9) (dot / denom).coerceIn(-1.0, 1.0) else 0.0
        }

        fun selectTopKXFeatFeatures(
            descTensor: Array<Array<FloatArray>>,
            relMap: Array<FloatArray>,
            topK: Int
        ): Triple<FloatArray, Int, FloatArray>? {
            val gh = relMap.size
            val gw = relMap.firstOrNull()?.size ?: 0
            if (gh <= 0 || gw <= 0 || descTensor.size < XFEAT_DESC_DIM) return null

            data class CellScore(val y: Int, val x: Int, val score: Float)
            val candidates = ArrayList<CellScore>(gh * gw)
            for (y in 0 until gh) {
                val row = relMap[y]
                for (x in 0 until gw) {
                    val s = row[x]
                    if (s > 0.01f) candidates += CellScore(y, x, s)
                }
            }
            if (candidates.isEmpty()) return null
            candidates.sortByDescending { it.score }
            val count = minOf(topK, candidates.size)
            val xy = FloatArray(count * 2)
            val desc = FloatArray(count * XFEAT_DESC_DIM)

            for (i in 0 until count) {
                val cell = candidates[i]
                xy[i * 2] = cell.x * 8.0f + 4.0f
                xy[i * 2 + 1] = cell.y * 8.0f + 4.0f
                val base = i * XFEAT_DESC_DIM
                var normSq = 0f
                for (d in 0 until XFEAT_DESC_DIM) {
                    val v = descTensor[d][cell.y][cell.x]
                    desc[base + d] = v
                    normSq += v * v
                }
                val inv = if (normSq > 1e-10f) (1.0f / sqrt(normSq.toDouble())).toFloat() else 0f
                for (d in 0 until XFEAT_DESC_DIM) {
                    desc[base + d] *= inv
                }
            }
            return Triple(xy, count, desc)
        }

        fun findMutualNearestMatches(
            queryDesc: FloatArray,
            queryCount: Int,
            trainDesc: FloatArray,
            trainCount: Int,
            dim: Int = XFEAT_DESC_DIM,
            cosThresh: Float = XFEAT_COS_THRESH
        ): List<Pair<Int, Int>> {
            if (queryCount <= 0 || trainCount <= 0) return emptyList()
            val qBestIdx = IntArray(queryCount) { -1 }
            val qBestSim = FloatArray(queryCount) { -1f }
            val tBestIdx = IntArray(trainCount) { -1 }
            val tBestSim = FloatArray(trainCount) { -1f }

            for (qi in 0 until queryCount) {
                val qOff = qi * dim
                for (ti in 0 until trainCount) {
                    val tOff = ti * dim
                    var dot = 0f
                    for (d in 0 until dim) {
                        dot += queryDesc[qOff + d] * trainDesc[tOff + d]
                    }
                    if (dot > qBestSim[qi]) {
                        qBestSim[qi] = dot
                        qBestIdx[qi] = ti
                    }
                    if (dot > tBestSim[ti]) {
                        tBestSim[ti] = dot
                        tBestIdx[ti] = qi
                    }
                }
            }

            val pairs = ArrayList<Pair<Int, Int>>()
            for (qi in 0 until queryCount) {
                val ti = qBestIdx[qi]
                if (ti >= 0 && tBestIdx[ti] == qi && qBestSim[qi] >= cosThresh) {
                    pairs += (qi to ti)
                }
            }
            return pairs
        }
    }
}
