package com.tsl.fsd.visionlab.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.tsl.fsd.visionlab.logging.AppLogManager
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * M5 YOLO11n / YOLOv8n ONNX 端侧地标检测与 NMS 解码器。
 * 支持标准 Ultralytics ONNX 输出 [1, 4 + numClasses, numAnchors]。
 */
object OnnxYoloDetector {
    private const val TAG = "OnnxYoloDetector"
    const val INPUT_SIZE = 640
    private const val PLANE_SIZE = INPUT_SIZE * INPUT_SIZE
    private val inputLock = Any()
    private val inputPlane by lazy { FloatArray(PLANE_SIZE) }
    // Both detectors use the same input shape. Keep the buffer exclusive until inference completes.
    private val inputBuffer by lazy {
        ByteBuffer.allocateDirect(3 * PLANE_SIZE * Float.SIZE_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
    }

    val COCO_CLASSES = listOf(
        "person", "bicycle", "car", "motorcycle", "airplane", "bus", "train", "truck",
        "boat", "traffic light", "fire hydrant", "stop sign", "parking meter", "bench",
        "bird", "cat", "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra",
        "giraffe", "backpack", "umbrella", "handbag", "tie", "suitcase", "frisbee",
        "skis", "snowboard", "sports ball", "kite", "baseball bat", "baseball glove",
        "skateboard", "surfboard", "tennis racket", "bottle", "wine glass", "cup",
        "fork", "knife", "spoon", "bowl", "banana", "apple", "sandwich", "orange",
        "broccoli", "carrot", "hot dog", "pizza", "donut", "cake", "chair", "couch",
        "potted plant", "bed", "dining table", "toilet", "tv", "laptop", "mouse",
        "remote", "keyboard", "cell phone", "microwave", "oven", "toaster", "sink",
        "refrigerator", "book", "clock", "vase", "scissors", "teddy bear", "hair drier",
        "toothbrush"
    )

    val TT100K_CLASSES = listOf(
        "i2", "i4", "i5", "il100", "il60", "il80", "io", "ip",
        "p10", "p11", "p12", "p19", "p23", "p26", "p17", "p3",
        "p5", "p6", "pg", "ph4", "ph4.5", "pl100", "pl120", "pl20",
        "pl30", "pl40", "pl5", "pl50", "pl60", "pl70", "pl80",
        "pm20", "pm30", "pm55", "pn", "pne", "po", "pr40",
        "w13", "w55", "w57", "w59"
    )

    private val ZH_CLASS_HINTS = mapOf(
        "traffic light" to "红绿灯",
        "stop sign" to "停车牌",
        "car" to "车辆",
        "truck" to "货车",
        "bus" to "公交",
        "motorcycle" to "二轮车",
        "bicycle" to "自行车",
        "person" to "行人",
        "parking meter" to "收费桩",
        "i2" to "靠右侧行驶(i2)",
        "i4" to "直行标志(i4)",
        "i5" to "左转标志(i5)",
        "il60" to "最低限速60",
        "il80" to "最低限速80",
        "il100" to "最低限速100",
        "io" to "指示标志(io)",
        "ip" to "人行横道(ip)",
        "p3" to "禁大客车(p3)",
        "p5" to "禁掉头(p5)",
        "p6" to "禁非机动车(p6)",
        "p10" to "禁机动车(p10)",
        "p11" to "禁鸣笛(p11)",
        "p12" to "禁二轮车(p12)",
        "p17" to "禁令(p17)",
        "p19" to "禁右转(p19)",
        "p23" to "禁掉头(p23)",
        "p26" to "禁货车(p26)",
        "pg" to "减速让行(pg)",
        "ph4" to "限高4m",
        "ph4.5" to "限高4.5m",
        "pl5" to "限速5",
        "pl20" to "限速20",
        "pl30" to "限速30",
        "pl40" to "限速40",
        "pl50" to "限速50",
        "pl60" to "限速60",
        "pl70" to "限速70",
        "pl80" to "限速80",
        "pl100" to "限速100",
        "pl120" to "限速120",
        "pm20" to "限重20t",
        "pm30" to "限重30t",
        "pm55" to "限重55t",
        "pn" to "禁止停车(pn)",
        "pne" to "禁止驶入(pne)",
        "po" to "禁令标志(po)",
        "pr40" to "解除限速40",
        "w13" to "注意行人(w13)",
        "w55" to "注意儿童(w55)",
        "w57" to "注意行人(w57)",
        "w59" to "注意危险(w59)"
    )

    fun detectFromGrayBuffer(
        env: OrtEnvironment,
        session: OrtSession,
        grayBytes: ByteArray,
        srcW: Int,
        srcH: Int,
        confThresh: Float = 0.38f,
        iouThresh: Float = 0.45f,
        classNames: List<String> = COCO_CLASSES
    ): List<YoloDetection> {
        if (grayBytes.isEmpty() || srcW <= 0 || srcH <= 0) return emptyList()
        return synchronized(inputLock) {
            val plane = inputPlane
            for (dy in 0 until INPUT_SIZE) {
                val sy = (dy * srcH / INPUT_SIZE).coerceIn(0, srcH - 1)
                val srcRow = sy * srcW
                val dstRow = dy * INPUT_SIZE
                for (dx in 0 until INPUT_SIZE) {
                    val sx = (dx * srcW / INPUT_SIZE).coerceIn(0, srcW - 1)
                    plane[dstRow + dx] = (grayBytes[srcRow + sx].toInt() and 0xFF) / 255.0f
                }
            }
            val input = inputBuffer
            input.clear()
            repeat(3) { input.put(plane) }
            input.flip()
            runOnnxTensor(env, session, input, confThresh, iouThresh, classNames)
        }
    }

    private fun runOnnxTensor(
        env: OrtEnvironment,
        session: OrtSession,
        input: FloatBuffer,
        confThresh: Float,
        iouThresh: Float,
        classNames: List<String>
    ): List<YoloDetection> {
        val inputName = session.inputNames.firstOrNull() ?: return emptyList()
        val tensor = OnnxTensor.createTensor(
            env,
            input,
            longArrayOf(1L, 3L, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
        )
        return try {
            session.run(mapOf(inputName to tensor)).use { result ->
                val raw = result[0].value
                decodeRawOutput(raw, confThresh, iouThresh, classNames)
            }
        } catch (t: Throwable) {
            AppLogManager.e(TAG, "YOLO ONNX 推理失败", t)
            emptyList()
        } finally {
            tensor.close()
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeRawOutput(
        rawValue: Any?,
        confThresh: Float = 0.38f,
        iouThresh: Float = 0.45f,
        classNames: List<String> = COCO_CLASSES
    ): List<YoloDetection> {
        val batch = rawValue as? Array<Array<FloatArray>> ?: return emptyList()
        val matrix = batch.firstOrNull() ?: return emptyList() // [channels, anchors]
        if (matrix.size < 5) return emptyList()
        val channels = matrix.size
        val numAnchors = matrix[0].size
        val numClasses = channels - 4
        if (numAnchors <= 0 || numClasses <= 0) return emptyList()

        val candidates = ArrayList<YoloDetection>()
        for (a in 0 until numAnchors) {
            var bestCls = -1
            var bestScore = confThresh
            for (c in 0 until numClasses) {
                val score = matrix[4 + c][a]
                if (score > bestScore) {
                    bestScore = score
                    bestCls = c
                }
            }
            if (bestCls >= 0) {
                val rawLabel = classNames.getOrNull(bestCls) ?: "cls_$bestCls"
                val displayLabel = ZH_CLASS_HINTS[rawLabel] ?: rawLabel
                candidates += YoloDetection(
                    classId = bestCls,
                    label = displayLabel,
                    confidence = bestScore,
                    cx = matrix[0][a] / INPUT_SIZE.toFloat(),
                    cy = matrix[1][a] / INPUT_SIZE.toFloat(),
                    width = matrix[2][a] / INPUT_SIZE.toFloat(),
                    height = matrix[3][a] / INPUT_SIZE.toFloat()
                )
            }
        }
        return applyNms(candidates, iouThresh, maxDetections = 12)
    }

    fun applyNms(
        detections: List<YoloDetection>,
        iouThresh: Float = 0.45f,
        maxDetections: Int = 12
    ): List<YoloDetection> {
        if (detections.isEmpty()) return emptyList()
        val sorted = detections.sortedByDescending { it.confidence }
        val kept = ArrayList<YoloDetection>(min(maxDetections, sorted.size))
        for (det in sorted) {
            val suppressed = kept.any { prev ->
                prev.classId == det.classId && computeIoU(prev, det) > iouThresh
            }
            if (!suppressed) {
                kept += det
                if (kept.size >= maxDetections) break
            }
        }
        return kept
    }

    private fun computeIoU(a: YoloDetection, b: YoloDetection): Float {
        val ax1 = a.cx - a.width * 0.5f
        val ay1 = a.cy - a.height * 0.5f
        val ax2 = a.cx + a.width * 0.5f
        val ay2 = a.cy + a.height * 0.5f

        val bx1 = b.cx - b.width * 0.5f
        val by1 = b.cy - b.height * 0.5f
        val bx2 = b.cx + b.width * 0.5f
        val by2 = b.cy + b.height * 0.5f

        val interW = max(0f, min(ax2, bx2) - max(ax1, bx1))
        val interH = max(0f, min(ay2, by2) - max(ay1, by1))
        val interArea = interW * interH
        val unionArea = (a.width * a.height) + (b.width * b.height) - interArea
        return if (unionArea > 1e-6f) interArea / unionArea else 0f
    }
}
