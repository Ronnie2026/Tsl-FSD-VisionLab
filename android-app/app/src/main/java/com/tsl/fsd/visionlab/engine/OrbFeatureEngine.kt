package com.tsl.fsd.visionlab.engine

import android.graphics.Bitmap
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.CommandType
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.calib3d.Calib3d
import org.opencv.core.CvType
import org.opencv.core.DMatch
import org.opencv.core.KeyPoint
import org.opencv.core.Mat
import org.opencv.core.MatOfDMatch
import org.opencv.core.MatOfKeyPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.features2d.DescriptorMatcher
import org.opencv.features2d.ORB
import org.opencv.imgproc.Imgproc
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

data class OrbKeyframeTemplate(
    val id: String,
    val sequenceIndex: Int,
    val keypointsXY: FloatArray,
    val descriptorRows: Int,
    val descriptorCols: Int,
    val descriptorBytes: ByteArray,
    val isTriggerPoint: Boolean,
    val triggerCommand: CommandType,
    val leadTimeMs: Int,
    val dlFeatures: DlKeyframeFeatures? = null,
    val note: String = "",
    val videoSeconds: Double? = null,
    val sourceWidth: Int? = null,
    val sourceHeight: Int? = null,
    val sourceLuma: Double? = null
)

data class OrbMatchResult(
    val keypointCount: Int,
    val bestLandmarkId: String?,
    val bestSequenceIndex: Int,
    val goodMatches: Int,
    val inliers: Int,
    val confidence: Double,
    val isTriggerPoint: Boolean,
    val triggerCommand: CommandType,
    val leadTimeMs: Int,
    val latencyMs: Double,
    val hitRegion: NormRegion? = null,
    val closestIndex: Int = bestSequenceIndex
)

data class MultiPackMatchInput(
    val packId: String,
    val templates: List<OrbKeyframeTemplate>,
    val logicalRouteKey: String = packId,
    val mode: VisionBackendMode? = null,
    val sceneKey: String = logicalRouteKey
)

data class MultiPackMatchResult(
    val keypointCount: Int,
    val bestPackId: String?,
    val bestMatch: OrbMatchResult?,
    val secondBestPackId: String?,
    val secondBestInliers: Int,
    val ambiguousConflict: Boolean,
    val latencyMs: Double
)

class OrbFeatureEngine {
    @Volatile
    var isReady: Boolean = false
        private set

    fun init(): Boolean {
        if (isReady) return true
        val ok = runCatching { OpenCVLoader.initLocal() }.getOrDefault(false)
        isReady = ok
        AppLogManager.i(TAG, "OpenCV 4.9 ORB initialized: $ok")
        return ok
    }

    fun extractFromBitmap(
        bitmap: Bitmap,
        id: String,
        sequenceIndex: Int,
        isTriggerPoint: Boolean,
        triggerCommand: CommandType,
        leadTimeMs: Int
    ): OrbKeyframeTemplate? {
        if (!isReady && !init()) return null

        val rgba = Mat()
        val gray = Mat()
        val resized = Mat()
        val enhanced = Mat()
        val keypoints = MatOfKeyPoint()
        val descriptors = Mat()
        return try {
            Utils.bitmapToMat(bitmap, rgba)
            Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
            val srcW = gray.cols()
            val srcH = gray.rows()
            val targetMat = if (srcW > TARGET_WIDTH) {
                val targetH = max(1, (srcH.toDouble() * TARGET_WIDTH / srcW).roundToInt())
                Imgproc.resize(gray, resized, Size(TARGET_WIDTH.toDouble(), targetH.toDouble()))
                resized
            } else {
                gray
            }
            applyClahe(targetMat, enhanced, adaptiveLowLight = true)

            val orb = ORB.create(MAX_FEATURES)
            orb.detectAndCompute(enhanced, Mat(), keypoints, descriptors)

            val kpArray = keypoints.toArray()
            if (kpArray.isEmpty() || descriptors.empty()) {
                return null
            }

            val xy = FloatArray(kpArray.size * 2)
            for (i in kpArray.indices) {
                xy[i * 2] = kpArray[i].pt.x.toFloat()
                xy[i * 2 + 1] = kpArray[i].pt.y.toFloat()
            }

            val rows = descriptors.rows()
            val cols = descriptors.cols()
            val bytes = ByteArray(rows * cols)
            descriptors.get(0, 0, bytes)

            OrbKeyframeTemplate(
                id = id,
                sequenceIndex = sequenceIndex,
                keypointsXY = xy,
                descriptorRows = rows,
                descriptorCols = cols,
                descriptorBytes = bytes,
                isTriggerPoint = isTriggerPoint,
                triggerCommand = triggerCommand,
                leadTimeMs = leadTimeMs,
                sourceWidth = srcW,
                sourceHeight = srcH,
                sourceLuma = org.opencv.core.Core.mean(targetMat).`val`[0]
            )
        } catch (t: Throwable) {
            AppLogManager.e(TAG, "extractFromBitmap failed", t)
            null
        } finally {
            rgba.release()
            gray.release()
            resized.release()
            enhanced.release()
            keypoints.release()
            descriptors.release()
        }
    }

    fun matchGrayFrame(
        yPlane: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        templates: List<OrbKeyframeTemplate>
    ): OrbMatchResult {
        val multi = matchAcrossPacks(
            yPlane = yPlane,
            width = width,
            height = height,
            rowStride = rowStride,
            packs = listOf(MultiPackMatchInput("single", templates))
        )
        return multi.bestMatch ?: OrbMatchResult(
            keypointCount = multi.keypointCount,
            bestLandmarkId = null,
            bestSequenceIndex = -1,
            goodMatches = 0,
            inliers = 0,
            confidence = 0.0,
            isTriggerPoint = false,
            triggerCommand = CommandType.NONE,
            leadTimeMs = 0,
            latencyMs = multi.latencyMs
        )
    }

    fun downsampleYPlane(
        yPlane: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int
    ): Triple<ByteArray, Int, Int> {
        val scale = if (width > TARGET_WIDTH) TARGET_WIDTH.toDouble() / width else 1.0
        val outW = max(1, (width * scale).roundToInt())
        val outH = max(1, (height * scale).roundToInt())
        val grayBytes = ByteArray(outW * outH)
        val dup = yPlane.duplicate()
        val limit = dup.limit()
        for (oy in 0 until outH) {
            val sy = ((oy.toDouble() / outH) * height).toInt().coerceIn(0, height - 1)
            val srcRowBase = sy * rowStride
            val dstRowBase = oy * outW
            for (ox in 0 until outW) {
                val sx = ((ox.toDouble() / outW) * width).toInt().coerceIn(0, width - 1)
                val idx = srcRowBase + sx
                grayBytes[dstRowBase + ox] = if (idx in 0 until limit) dup.get(idx) else 0
            }
        }
        return Triple(grayBytes, outW, outH)
    }

    fun matchEnhancedMatPerPack(
        enhancedMat: Mat,
        packs: List<MultiPackMatchInput>,
        t0: Long = System.nanoTime()
    ): Pair<Int, List<Pair<MultiPackMatchInput, OrbMatchResult>>> {
        if ((!isReady && !init()) || enhancedMat.empty() || packs.isEmpty()) {
            return 0 to emptyList()
        }
        val emptyMask = Mat()
        val queryKp = MatOfKeyPoint()
        val queryDesc = Mat()
        return try {
            val orb = ORB.create(MAX_FEATURES)
            orb.detectAndCompute(enhancedMat, emptyMask, queryKp, queryDesc)
            val qKpArr = queryKp.toArray()
            if (qKpArr.isEmpty() || queryDesc.empty()) {
                return qKpArr.size to emptyList()
            }
            val matcher = DescriptorMatcher.create(DescriptorMatcher.BRUTEFORCE_HAMMING)
            val perPackResults = ArrayList<Pair<MultiPackMatchInput, OrbMatchResult>>(packs.size)
            for (pack in packs) {
                val res = matchTemplatesInternal(
                    matcher = matcher,
                    qKpArr = qKpArr,
                    queryDesc = queryDesc,
                    templates = pack.templates,
                    t0 = t0,
                    frameWidth = enhancedMat.cols(),
                    frameHeight = enhancedMat.rows()
                )
                perPackResults.add(pack to res)
            }
            qKpArr.size to perPackResults
        } catch (t: Throwable) {
            AppLogManager.e(TAG, "matchEnhancedMatPerPack failed", t)
            0 to emptyList()
        } finally {
            emptyMask.release()
            queryKp.release()
            queryDesc.release()
        }
    }

    /**
     * 只对当前帧提取一次 ORB(500)，然后并行比对多个来向路线包，兼顾性能与多来向防冲突。
     */
    fun matchAcrossPacks(
        yPlane: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        packs: List<MultiPackMatchInput>,
        adaptiveLowLight: Boolean = true
    ): MultiPackMatchResult {
        val t0 = System.nanoTime()
        if ((!isReady && !init()) || width <= 0 || height <= 0 || rowStride < width || packs.isEmpty()) {
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            return MultiPackMatchResult(0, null, null, null, 0, false, ms)
        }

        val (grayBytes, outW, outH) = downsampleYPlane(yPlane, width, height, rowStride)
        val queryGray = Mat(outH, outW, CvType.CV_8UC1)
        val queryEnhanced = Mat()
        return try {
            queryGray.put(0, 0, grayBytes)
            applyClahe(queryGray, queryEnhanced, adaptiveLowLight)
            val (kpCount, perPackResults) = matchEnhancedMatPerPack(queryEnhanced, packs, t0)
            if (perPackResults.isEmpty()) {
                val ms = (System.nanoTime() - t0) / 1_000_000.0
                return MultiPackMatchResult(kpCount, null, null, null, 0, false, ms)
            }

            // 按每个逻辑来向 (routeId::approach) 取最高内点数，避免同一来向的白天/夜间包互相触发冲突
            val bestByLogicalKey = perPackResults
                .groupBy { it.first.sceneKey }
                .mapValues { (_, group) ->
                    group.maxWithOrNull(
                        compareBy<Pair<MultiPackMatchInput, OrbMatchResult>> { it.second.inliers }
                            .thenBy { it.second.goodMatches }
                    )!!
                }
                .values
                .sortedWith(
                    compareByDescending<Pair<MultiPackMatchInput, OrbMatchResult>> { it.second.inliers }
                        .thenByDescending { it.second.goodMatches }
                )

            val top = bestByLogicalKey.getOrNull(0)
            val second = bestByLogicalKey.getOrNull(1)
            val bestPackId = top?.first?.packId
            val bestPackResult = top?.second
            val secondPackId = second?.first?.packId
            val secondInliers = second?.second?.inliers ?: 0

            val totalMs = (System.nanoTime() - t0) / 1_000_000.0
            val bestInliers = bestPackResult?.inliers ?: 0
            val conflict = bestInliers >= MIN_INLIERS_VALID &&
                secondInliers >= MIN_INLIERS_VALID &&
                (bestInliers - secondInliers) < CONFLICT_INLIER_MARGIN

            MultiPackMatchResult(
                keypointCount = kpCount,
                bestPackId = bestPackId,
                bestMatch = bestPackResult?.copy(latencyMs = totalMs),
                secondBestPackId = secondPackId,
                secondBestInliers = secondInliers,
                ambiguousConflict = conflict,
                latencyMs = totalMs
            )
        } catch (t: Throwable) {
            AppLogManager.e(TAG, "matchAcrossPacks failed", t)
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            MultiPackMatchResult(0, null, null, null, 0, false, ms)
        } finally {
            queryGray.release()
            queryEnhanced.release()
        }
    }

    private fun applyClahe(srcGray: Mat, dstGray: Mat, adaptiveLowLight: Boolean = true): IlluminationMetrics {
        return LowLightPreprocessor.enhanceGrayMat(srcGray, dstGray, adaptiveEnabled = adaptiveLowLight)
    }

    private fun matchTemplatesInternal(
        matcher: DescriptorMatcher,
        qKpArr: Array<KeyPoint>,
        queryDesc: Mat,
        templates: List<OrbKeyframeTemplate>,
        t0: Long,
        frameWidth: Int,
        frameHeight: Int
    ): OrbMatchResult {
        var bestTpl: OrbKeyframeTemplate? = null
        var bestGood = 0
        var bestInliers = 0
        var bestRegion: NormRegion? = null

        for (tpl in templates) {
            if (tpl.descriptorRows <= 0 || tpl.descriptorCols <= 0 || tpl.descriptorBytes.isEmpty()) continue
            val trainDesc = Mat(tpl.descriptorRows, tpl.descriptorCols, CvType.CV_8UC1)
            val knnMatches = ArrayList<MatOfDMatch>()
            try {
                trainDesc.put(0, 0, tpl.descriptorBytes)
                if (queryDesc.rows() < 2 || trainDesc.rows() < 2) continue
                matcher.knnMatch(queryDesc, trainDesc, knnMatches, 2)

                val goodMatches = ArrayList<DMatch>()
                for (pair in knnMatches) {
                    val arr = pair.toArray()
                    if (arr.size >= 2 && arr[0].distance < RATIO_THRESH * arr[1].distance) {
                        goodMatches.add(arr[0])
                    }
                    pair.release()
                }

                val (inliers, region) = if (goodMatches.size >= MIN_GOOD_FOR_HOMOGRAPHY) {
                    homographyInliers(qKpArr, tpl.keypointsXY, goodMatches, frameWidth, frameHeight)
                } else {
                    0 to null
                }

                if (inliers > bestInliers || (inliers == bestInliers && goodMatches.size > bestGood)) {
                    bestInliers = inliers
                    bestGood = goodMatches.size
                    bestTpl = tpl
                    bestRegion = region
                }
            } finally {
                trainDesc.release()
                knnMatches.forEach { it.release() }
            }
        }

        val confidence = (bestInliers / 25.0).coerceIn(0.0, 1.0)
        val matched = bestTpl != null && bestInliers >= MIN_INLIERS_VALID
        val ms = (System.nanoTime() - t0) / 1_000_000.0

        return if (matched && bestTpl != null) {
            OrbMatchResult(
                keypointCount = qKpArr.size,
                bestLandmarkId = bestTpl.id,
                bestSequenceIndex = bestTpl.sequenceIndex,
                goodMatches = bestGood,
                inliers = bestInliers,
                confidence = confidence,
                isTriggerPoint = bestTpl.isTriggerPoint,
                triggerCommand = bestTpl.triggerCommand,
                leadTimeMs = bestTpl.leadTimeMs,
                latencyMs = ms,
                hitRegion = bestRegion
            )
        } else {
            OrbMatchResult(
                keypointCount = qKpArr.size,
                bestLandmarkId = null,
                bestSequenceIndex = -1,
                goodMatches = bestGood,
                inliers = bestInliers,
                closestIndex = bestTpl?.sequenceIndex ?: -1,
                confidence = confidence,
                isTriggerPoint = false,
                triggerCommand = CommandType.NONE,
                leadTimeMs = 0,
                latencyMs = ms
            )
        }
    }

    private fun homographyInliers(
        queryKp: Array<KeyPoint>,
        trainXY: FloatArray,
        goodMatches: List<DMatch>,
        frameWidth: Int,
        frameHeight: Int
    ): Pair<Int, NormRegion?> {
        val srcList = ArrayList<Point>(goodMatches.size)
        val dstList = ArrayList<Point>(goodMatches.size)
        for (m in goodMatches) {
            val qIdx = m.queryIdx
            val tIdx = m.trainIdx
            if (qIdx in queryKp.indices && (tIdx * 2 + 1) < trainXY.size) {
                srcList.add(queryKp[qIdx].pt)
                dstList.add(Point(trainXY[tIdx * 2].toDouble(), trainXY[tIdx * 2 + 1].toDouble()))
            }
        }
        if (srcList.size < MIN_GOOD_FOR_HOMOGRAPHY) return 0 to null

        val srcMat = MatOfPoint2f()
        val dstMat = MatOfPoint2f()
        val mask = Mat()
        var homography: Mat? = null
        return try {
            srcMat.fromList(srcList)
            dstMat.fromList(dstList)
            homography = Calib3d.findHomography(srcMat, dstMat, Calib3d.RANSAC, 5.0, mask)
            if (homography.empty() || mask.empty()) {
                0 to null
            } else {
                val maskBytes = ByteArray(mask.rows() * mask.cols())
                mask.get(0, 0, maskBytes)
                val inliers = maskBytes.count { it.toInt() != 0 }
                val region = inlierRegion(
                    srcPoints = srcList.map { it.x.toFloat() to it.y.toFloat() },
                    inlierMask = maskBytes,
                    frameWidth = frameWidth,
                    frameHeight = frameHeight
                )
                inliers to region
            }
        } catch (_: Throwable) {
            0 to null
        } finally {
            srcMat.release()
            dstMat.release()
            mask.release()
            homography?.release()
        }
    }

    companion object {
        private const val TAG = "OrbFeatureEngine"
        private const val TARGET_WIDTH = 480
        private const val MAX_FEATURES = 500
        private const val RATIO_THRESH = 0.75f
        private const val MIN_GOOD_FOR_HOMOGRAPHY = 8
        const val MIN_INLIERS_VALID = 10
        const val CONFLICT_INLIER_MARGIN = 3
    }
}
