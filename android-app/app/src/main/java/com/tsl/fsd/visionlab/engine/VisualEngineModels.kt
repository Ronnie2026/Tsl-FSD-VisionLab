package com.tsl.fsd.visionlab.engine

import com.tsl.fsd.visionlab.model.CommandType

enum class VisionBackendMode(
    val wireName: String,
    val labelZh: String,
    val descZh: String
) {
    ORB_ONLY("ORB_ONLY", "节能", "只用 ORB，关闭深度推理与目标检测"),
    HYBRID_AUTO("HYBRID_AUTO", "均衡", "推荐：正常光 ORB 主导，暗光自动融合 VPR/XFeat"),
    DL_PRIMARY("DL_PRIMARY", "增强", "保留 ORB，使用可用的深度特征加强复核");

    companion object {
        fun fromWireName(value: String?): VisionBackendMode =
            entries.firstOrNull { it.wireName == value } ?: HYBRID_AUTO
    }
}

enum class LowLightLevel(val labelZh: String) {
    NORMAL("正常光照"),
    DIM("弱光/黄昏"),
    DARK("暗光/地库")
}

data class IlluminationMetrics(
    val meanLuma: Double = 128.0,
    val darkRatio: Double = 0.0,
    val level: LowLightLevel = LowLightLevel.NORMAL,
    val gammaApplied: Double = 1.0,
    val claheClip: Double = 2.5
)

enum class OnnxModelKind(val defaultFileName: String, val displayName: String) {
    VPR_GLOBAL("vpr_mobilenetv3_gem.onnx", "暗光全局 VPR (256D)"),
    XFEAT_LOCAL("xfeat_m5.onnx", "XFeat 局部特征 (64D)"),
    YOLO_LANDMARK("yolo11n_landmarks.onnx", "YOLO11n COCO 地标检测"),
    YOLO_TT100K("yolo_tt100k.onnx", "YOLO TT100K 中国交通标志")
}

data class OnnxModelStatus(
    val kind: OnnxModelKind,
    val loaded: Boolean,
    val sourceLabel: String,
    val provider: String,
    val inputShape: String = "-",
    val error: String? = null
)

data class YoloDetection(
    val classId: Int,
    val label: String,
    val confidence: Float,
    val cx: Float,
    val cy: Float,
    val width: Float,
    val height: Float
)

data class DlKeyframeFeatures(
    val vprEmbedding: FloatArray? = null,
    val xfeatKeypointsXY: FloatArray? = null,
    val xfeatDescRows: Int = 0,
    val xfeatDescCols: Int = 64,
    val xfeatDescriptors: FloatArray? = null,
    val yoloTags: List<String> = emptyList()
)

data class HybridMatchDetail(
    val packId: String,
    val orbInliers: Int,
    val orbGoodMatches: Int,
    val xfeatInliers: Int,
    val vprCosine: Double,
    val yoloBoost: Double,
    val fusedConfidence: Double,
    val bestLandmarkId: String?,
    val bestSequenceIndex: Int,
    val isTriggerPoint: Boolean,
    val triggerCommand: CommandType,
    val leadTimeMs: Int,
    val matchedBy: String,
    val hitRegion: NormRegion? = null,
    val closestOrbIndex: Int = -1,
    val maxVpr: Double? = null,
    val maxVprIndex: Int = -1,
    val maxXFeat: Int? = null,
    val maxXFeatIndex: Int = -1
)

/** 当前帧的命中依据快照，供取景画面框选展示。region 为空表示全局相似度命中，无局部框。 */
data class VisualHit(
    val region: NormRegion?,
    val landmarkId: String?,
    val matchedBy: String,
    val confidence: Double,
    val command: CommandType
)

data class HybridEngineResult(
    val backendUsed: VisionBackendMode,
    val illumination: IlluminationMetrics,
    val orbKeypoints: Int,
    val bestPackId: String?,
    val bestDetail: HybridMatchDetail?,
    val secondBestPackId: String?,
    val secondBestScore: Double,
    val ambiguousConflict: Boolean,
    val yoloDetections: List<YoloDetection>,
    val latencyMs: Double,
    val comparisons: List<HybridMatchDetail> = emptyList()
)
