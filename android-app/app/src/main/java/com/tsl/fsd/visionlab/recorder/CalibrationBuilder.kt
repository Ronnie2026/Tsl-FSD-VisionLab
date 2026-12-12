package com.tsl.fsd.visionlab.recorder

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.tsl.fsd.visionlab.engine.FrameSemanticAnalyzer
import com.tsl.fsd.visionlab.engine.OnnxVisualEngine
import com.tsl.fsd.visionlab.engine.OrbFeatureEngine
import com.tsl.fsd.visionlab.engine.OrbKeyframeTemplate
import com.tsl.fsd.visionlab.engine.SemanticKeyframeRecord
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoFence
import com.tsl.fsd.visionlab.model.IndoorBeaconFence
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.camera.CameraCalibration
import com.tsl.fsd.visionlab.model.VoiceMemoEntry

/** Decode, validate and build all keyframes before committing the sample. */
internal class CalibrationBuilder(private val store: RoutePackStore) {
    fun saveDatasetFromVideo(
        context: Context,
        orbEngine: OrbFeatureEngine,
        existingPackId: String? = null,
        datasetName: String,
        videoUri: Uri,
        videoPathHint: String = "",
        labels: List<LabelEntry>,
        fence: GeoFence,
        allowGarageInherit: Boolean,
        approach: String = "南向北",
        lighting: String = "白天",
        lens: LensType = LensType.LENS_1X,
        calibration: CameraCalibration? = null,
        groupId: String? = null,
        groupName: String? = null,
        activate: Boolean = false,
        onnxEngine: OnnxVisualEngine? = null,
        enableSemanticExport: Boolean = true,
        voiceMemos: List<VoiceMemoEntry> = emptyList(),
        excludedReferenceSignals: Set<String>? = null,
        routeReferenceSignals: Set<String>? = null
    ): Result<OrbRoutePack> = runCatching {
        val cleanName = datasetName.trim().ifBlank { "未命名数据集" }
        require(calibration == null || calibration.lens == lens) { "采集镜头与路线倍率不一致" }
        require(labels.isNotEmpty()) { "请至少添加 1 条标定时间点后再保存数据集" }
        require(orbEngine.init()) { "OpenCV 原生库初始化失败" }

        require(labels.all { it.videoSeconds?.let { sec -> sec.isFinite() && sec >= 0 } == true }) { "标注时间无效" }
        val expected = labels.mapNotNull { it.videoFingerprint }.distinct()
        if (expected.isNotEmpty()) {
            val actual = context.contentResolver.openInputStream(videoUri)?.use { VideoIdentity.fingerprint(it) }
            require(expected.singleOrNull() == actual && actual != null) { "标注与录像不匹配，请选择原始录像" }
        }
        val sorted = labels.sortedBy { it.videoSeconds ?: 0.0 }
        val safeApproach = approach.trim().ifBlank { sorted.first().approach.ifBlank { "默认来向" } }
        val safeLighting = lighting.trim().ifBlank { "白天" }
        val existingPack = existingPackId?.let { id -> store.loadAllPacks().firstOrNull { it.packId == id } }
        val packId = existingPack?.packId ?: "ds_${System.currentTimeMillis()}_${RoutePackStore.shortSha256Hex("$cleanName::$safeApproach::$safeLighting::${System.nanoTime()}")}"
        val routeId = existingPack?.routeId ?: RoutePackStore.sanitizeRouteId(cleanName)

        val retriever = MediaMetadataRetriever()
        val keyframes = mutableListOf<OrbKeyframeTemplate>()
        val semanticRecords = mutableListOf<SemanticKeyframeRecord>()
        val failedPoints = mutableListOf<Double>()
        try {
            retriever.setDataSource(context, videoUri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            require(duration != null && duration > 0 && sorted.all { it.videoSeconds!! * 1000 <= duration + 1 }) {
                "录像时长无效或标注超出范围"
            }

            CalibrationPlan.frames(sorted).forEach { entry ->
                val index = keyframes.size
                val sec = entry.videoSeconds ?: 0.0
                val bmp = retriever.getFrameAtTime(
                    (sec * 1_000_000.0).toLong(),
                    MediaMetadataRetriever.OPTION_CLOSEST
                )
                if (bmp != null) try {
                    val cmd = runCatching { CommandType.valueOf(entry.command) }
                        .getOrElse { CommandType.fromLabelZh(entry.direction) }
                    val lmId = CalibrationPlan.id(packId, sec)
                    val tpl = orbEngine.extractFromBitmap(
                        bitmap = bmp,
                        id = lmId,
                        sequenceIndex = index,
                        isTriggerPoint = cmd != CommandType.NONE,
                        triggerCommand = cmd,
                        leadTimeMs = entry.leadTimeMs
                    )
                    val dl = if (tpl != null && onnxEngine?.hasAnyVisionModel() == true) {
                        onnxEngine.extractKeyframeFeatures(bmp)
                    } else {
                        null
                    }
                    if (tpl != null && enableSemanticExport) {
                        val (q, dets) = FrameSemanticAnalyzer.analyzeBitmap(bmp, orbEngine, onnxEngine, includeSemanticBoxes = true)
                        semanticRecords += SemanticKeyframeRecord(
                            landmarkId = tpl.id,
                            sequenceIndex = index,
                            videoSeconds = entry.videoSeconds,
                            command = cmd.wireName,
                            directionZh = cmd.labelZh,
                            purposeNote = entry.landmarkNote.trim(),
                            quality = q,
                            detections = dets
                        )
                    }
                    if (tpl != null) keyframes += tpl.copy(dlFeatures = dl, note = entry.landmarkNote, videoSeconds = sec)
                    else failedPoints += sec
                } finally { bmp.recycle() } else failedPoints += sec
            }
        } finally {
            runCatching { retriever.release() }
        }

        require(failedPoints.isEmpty()) {
            "以下时间点未能建库，请更换清晰画面后重试：" + failedPoints.joinToString { "%.2f 秒".format(it) }
        }
        require(keyframes.isNotEmpty()) { "未能从视频抽取有效 ORB 特征点，请确认视频可读且画面纹理清晰" }

        val semanticFilePath = if (enableSemanticExport && (semanticRecords.isNotEmpty() || voiceMemos.isNotEmpty())) {
            val semanticJson = FrameSemanticAnalyzer.buildSemanticDatasetJson(
                packId = packId,
                routeId = routeId,
                displayName = cleanName,
                approach = safeApproach,
                lighting = safeLighting,
                purposeNote = sorted.firstOrNull()?.landmarkNote.orEmpty(),
                records = semanticRecords,
                voiceMemos = voiceMemos
            )
            store.saveSemantics(packId, semanticJson)
        } else {
            existingPack?.semanticJsonPath.orEmpty()
        }

        val resolvedVideoPath = videoPathHint.ifBlank { videoUri.toString() }
        val normalizedLabels = sorted.map { entry ->
            entry.copy(
                routeId = routeId,
                lens = lens.wireName,
                approach = safeApproach
            )
        }
        val pack = OrbRoutePack(
            packId = packId,
            routeId = routeId,
            displayName = cleanName,
            routeVersion = "v1.1-orb-dataset",
            approach = safeApproach,
            lighting = safeLighting,
            lens = lens,
            calibration = calibration,
            enabled = activate,
            routeGroupId = groupId ?: existingPack?.routeGroupId ?: packId,
            routeName = groupName ?: existingPack?.routeName ?: cleanName,
            allowGarageInherit = allowGarageInherit,
            fence = fence,
            indoorFence = existingPack?.indoorFence ?: IndoorBeaconFence(),
            keyframes = keyframes,
            videoPath = resolvedVideoPath,
            labels = normalizedLabels,
            createdAtMs = existingPack?.createdAtMs ?: System.currentTimeMillis(),
            semanticJsonPath = semanticFilePath,
            excludedReferenceSignals = excludedReferenceSignals ?: existingPack?.excludedReferenceSignals.orEmpty(),
            routeReferenceSignals = routeReferenceSignals ?: existingPack?.routeReferenceSignals
        )
        store.savePack(pack)
        pack
    }
}
