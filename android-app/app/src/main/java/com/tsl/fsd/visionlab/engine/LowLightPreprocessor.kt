package com.tsl.fsd.visionlab.engine

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * M5 自适应暗光增强前处理器：
 * 1. 计算图像亮度均值与暗部占比（可用于纯 JVM 单元测试）；
 * 2. 在暗光/地库自动施加轻度高斯降噪 + Gamma 提亮 LUT + 自适应 CLAHE，
 *    提升 ORB 与 XFeat 在低照度下的可重复特征点数量。
 */
object LowLightPreprocessor {

    private val gamma048Lut: ByteArray by lazy { buildGammaLut(0.48) }
    private val gamma068Lut: ByteArray by lazy { buildGammaLut(0.68) }

    fun buildGammaLut(gamma: Double): ByteArray {
        val lut = ByteArray(256)
        for (i in 0 until 256) {
            val v = ((i / 255.0).pow(gamma) * 255.0).roundToInt().coerceIn(0, 255)
            lut[i] = v.toByte()
        }
        return lut
    }

    fun analyzeLumaBytes(grayBytes: ByteArray): IlluminationMetrics {
        if (grayBytes.isEmpty()) return IlluminationMetrics()
        var sum = 0L
        var darkCount = 0
        val step = if (grayBytes.size > 40_000) 4 else 1
        var sampled = 0
        var idx = 0
        while (idx < grayBytes.size) {
            val v = grayBytes[idx].toInt() and 0xFF
            sum += v
            if (v < 45) darkCount++
            sampled++
            idx += step
        }
        val mean = if (sampled > 0) sum.toDouble() / sampled else 128.0
        val darkRatio = if (sampled > 0) darkCount.toDouble() / sampled else 0.0
        return classifyIllumination(mean, darkRatio)
    }

    fun classifyIllumination(meanLuma: Double, darkRatio: Double): IlluminationMetrics = when {
        meanLuma < 48.0 || (meanLuma < 62.0 && darkRatio > 0.55) -> IlluminationMetrics(
            meanLuma = meanLuma,
            darkRatio = darkRatio,
            level = LowLightLevel.DARK,
            gammaApplied = 0.48,
            claheClip = 4.2
        )
        meanLuma < 92.0 -> IlluminationMetrics(
            meanLuma = meanLuma,
            darkRatio = darkRatio,
            level = LowLightLevel.DIM,
            gammaApplied = 0.68,
            claheClip = 3.2
        )
        else -> IlluminationMetrics(
            meanLuma = meanLuma,
            darkRatio = darkRatio,
            level = LowLightLevel.NORMAL,
            gammaApplied = 1.0,
            claheClip = 2.5
        )
    }

    /**
     * 对输入灰度 Mat 执行自适应暗光增强，返回本次照明指标。
     * @param adaptiveEnabled 为 false 时退化为 Phase 1 固定 CLAHE(2.5)
     */
    fun enhanceGrayMat(
        srcGray: Mat,
        dstEnhanced: Mat,
        adaptiveEnabled: Boolean = true
    ): IlluminationMetrics {
        if (srcGray.empty()) return IlluminationMetrics()
        val meanVal = Core.mean(srcGray).`val`[0]
        val metrics = if (adaptiveEnabled) {
            classifyIllumination(meanVal, if (meanVal < 55.0) 0.6 else 0.2)
        } else {
            IlluminationMetrics(
                meanLuma = meanVal,
                darkRatio = 0.0,
                level = LowLightLevel.NORMAL,
                gammaApplied = 1.0,
                claheClip = 2.5
            )
        }

        val work = Mat()
        val lutMat = Mat(1, 256, CvType.CV_8UC1)
        val gammaOut = Mat()
        try {
            if (metrics.level == LowLightLevel.DARK) {
                Imgproc.GaussianBlur(srcGray, work, Size(3.0, 3.0), 0.0)
            } else {
                srcGray.copyTo(work)
            }

            val claheInput = when (metrics.level) {
                LowLightLevel.DARK -> {
                    lutMat.put(0, 0, gamma048Lut)
                    Core.LUT(work, lutMat, gammaOut)
                    gammaOut
                }
                LowLightLevel.DIM -> {
                    lutMat.put(0, 0, gamma068Lut)
                    Core.LUT(work, lutMat, gammaOut)
                    gammaOut
                }
                LowLightLevel.NORMAL -> work
            }

            val clahe = Imgproc.createCLAHE(metrics.claheClip, Size(8.0, 8.0))
            try {
                clahe.apply(claheInput, dstEnhanced)
            } finally {
                clahe.collectGarbage()
            }
        } finally {
            work.release()
            lutMat.release()
            gammaOut.release()
        }
        return metrics
    }
}
