package com.tsl.fsd.visionlab.recorder

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.util.Base64
import com.tsl.fsd.visionlab.engine.DlKeyframeFeatures
import com.tsl.fsd.visionlab.engine.FrameSemanticAnalyzer
import com.tsl.fsd.visionlab.engine.OnnxVisualEngine
import com.tsl.fsd.visionlab.engine.OrbFeatureEngine
import com.tsl.fsd.visionlab.engine.OrbKeyframeTemplate
import com.tsl.fsd.visionlab.engine.SemanticKeyframeRecord
import java.nio.ByteBuffer
import java.nio.ByteOrder
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoFence
import com.tsl.fsd.visionlab.model.IndoorBeaconFence
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.camera.CameraCalibration
import com.tsl.fsd.visionlab.model.VoiceMemoEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class BeaconGroup(
    val groupId: String,
    val name: String,
    val wifiBssids: Set<String> = emptySet(),
    val bleAddresses: Set<String> = emptySet(),
    val minRssiDbm: Int = -88,
    val createdAtMs: Long = 0L
) {
    val totalCount: Int get() = wifiBssids.size + bleAddresses.size

    fun toIndoorFence(): IndoorBeaconFence = IndoorBeaconFence(
        wifiBssids = wifiBssids,
        bleAddresses = bleAddresses,
        minRssiDbm = minRssiDbm
    )
}

data class SceneRecord(
    val sceneId: String,
    val name: String,
    val enabled: Boolean = true,
    val beaconGroupIds: List<String> = emptyList(),
    val datasetIds: List<String> = emptyList(),
    val indoorFence: IndoorBeaconFence = IndoorBeaconFence(),
    val geoFence: GeoFence? = null,
    val createdAtMs: Long = 0L
)

data class OrbRoutePack(
    val packId: String,
    val routeId: String,
    val displayName: String,
    val routeVersion: String,
    val approach: String,
    val lighting: String = "白天",
    val lens: LensType,
    val enabled: Boolean = true,
    val allowGarageInherit: Boolean,
    val fence: GeoFence,
    val indoorFence: IndoorBeaconFence = IndoorBeaconFence(),
    val keyframes: List<OrbKeyframeTemplate>,
    val videoPath: String = "",
    val labels: List<LabelEntry> = emptyList(),
    val createdAtMs: Long,
    val semanticJsonPath: String = "",
    val excludedReferenceSignals: Set<String> = emptySet(),
    val routeReferenceSignals: Set<String>? = null,
    val calibration: CameraCalibration? = null
) {
    val logicalRouteKey: String get() = "$routeId::$approach"

    fun totalKeypoints(): Int = keyframes.sumOf { it.descriptorRows }

    fun hasDlFeatures(): Boolean = keyframes.any {
        it.dlFeatures?.vprEmbedding != null || it.dlFeatures?.xfeatDescriptors != null
    }

    fun dlSummary(): String {
        val vprCount = keyframes.count { it.dlFeatures?.vprEmbedding != null }
        val xfeatCount = keyframes.count { it.dlFeatures?.xfeatDescriptors != null }
        return when {
            vprCount > 0 && xfeatCount > 0 -> "VPR×$vprCount + XFeat×$xfeatCount"
            vprCount > 0 -> "VPR×$vprCount"
            xfeatCount > 0 -> "XFeat×$xfeatCount"
            else -> "仅 ORB"
        }
    }

    fun triggerSummary(): String {
        val cmds = keyframes.filter { it.isTriggerPoint && it.triggerCommand != CommandType.NONE }
            .map { "${it.triggerCommand.shortCode}(${it.triggerCommand.labelZh})" }
            .distinct()
        return if (cmds.isEmpty()) "无转向触发" else cmds.joinToString(" / ")
    }
}

class RoutePackStore internal constructor(private val routesDir: File) {

    constructor(context: Context) : this(File(context.filesDir, "routes").apply { mkdirs() })

    init {
        if (!routesDir.exists()) routesDir.mkdirs()
    }

    private val ioLock = Any()
    private val scenesFile = File(routesDir, "scenes.json")
    private val beaconGroupsFile = File(routesDir, "beacon_groups.json")

    private fun writeTextAtomic(target: File, text: String) {
        synchronized(ioLock) {
            val parent = target.parentFile
            if (parent != null && !parent.exists()) parent.mkdirs()
            val tmpFile = File(parent ?: routesDir, "${target.name}.tmp")
            tmpFile.writeText(text, Charsets.UTF_8)
            if (!tmpFile.renameTo(target)) {
                target.writeText(text, Charsets.UTF_8)
                runCatching { tmpFile.delete() }
            }
        }
    }

    // -------------------- 信标分组管理 --------------------

    fun loadAllBeaconGroups(): List<BeaconGroup> {
        if (!beaconGroupsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(beaconGroupsFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val wifis = mutableSetOf<String>()
                    val wArr = o.optJSONArray("wifi_bssids")
                    if (wArr != null) {
                        for (j in 0 until wArr.length()) {
                            val v = wArr.optString(j).trim().uppercase()
                            if (v.isNotEmpty()) wifis += v
                        }
                    }
                    val bles = mutableSetOf<String>()
                    val bArr = o.optJSONArray("ble_addresses")
                    if (bArr != null) {
                        for (j in 0 until bArr.length()) {
                            val v = bArr.optString(j).trim().uppercase()
                            if (v.isNotEmpty()) bles += v
                        }
                    }
                    add(
                        BeaconGroup(
                            groupId = o.getString("group_id"),
                            name = o.optString("name", o.getString("group_id")),
                            wifiBssids = wifis,
                            bleAddresses = bles,
                            minRssiDbm = o.optInt("min_rssi_dbm", -88),
                            createdAtMs = o.optLong("created_at_ms", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveAllBeaconGroups(groups: List<BeaconGroup>) {
        val arr = JSONArray()
        groups.forEach { g ->
            arr.put(JSONObject().apply {
                put("group_id", g.groupId)
                put("name", g.name)
                put("wifi_bssids", JSONArray(g.wifiBssids.toList()))
                put("ble_addresses", JSONArray(g.bleAddresses.toList()))
                put("min_rssi_dbm", g.minRssiDbm)
                put("created_at_ms", g.createdAtMs)
            })
        }
        writeTextAtomic(beaconGroupsFile, arr.toString(2))
    }

    fun createBeaconGroup(name: String): BeaconGroup {
        val cleanName = name.trim().ifBlank { "信标分组" }
        val existing = loadAllBeaconGroups().toMutableList()
        val id = "bg_${System.currentTimeMillis()}_${existing.size}"
        val created = BeaconGroup(
            groupId = id,
            name = cleanName,
            createdAtMs = System.currentTimeMillis()
        )
        existing.add(0, created)
        saveAllBeaconGroups(existing)
        return created
    }

    fun renameBeaconGroup(groupId: String, newName: String): BeaconGroup? {
        val cleanName = newName.trim().ifBlank { return null }
        var updated: BeaconGroup? = null
        val list = loadAllBeaconGroups().map { g ->
            if (g.groupId == groupId) {
                g.copy(name = cleanName).also { updated = it }
            } else {
                g
            }
        }
        if (updated != null) saveAllBeaconGroups(list)
        return updated
    }

    fun updateBeaconGroupMembers(
        groupId: String,
        wifiBssids: Set<String>,
        bleAddresses: Set<String>
    ): BeaconGroup? {
        var updated: BeaconGroup? = null
        val cleanWifi = wifiBssids.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
        val cleanBle = bleAddresses.map { it.trim().uppercase() }.filter { it.isNotEmpty() }.toSet()
        val list = loadAllBeaconGroups().map { g ->
            if (g.groupId == groupId) {
                g.copy(wifiBssids = cleanWifi, bleAddresses = cleanBle).also { updated = it }
            } else {
                g
            }
        }
        if (updated != null) saveAllBeaconGroups(list)
        return updated
    }

    fun deleteBeaconGroup(groupId: String) {
        val remaining = loadAllBeaconGroups().filterNot { it.groupId == groupId }
        saveAllBeaconGroups(remaining)
        val scenes = loadAllScenes().map { s ->
            if (groupId in s.beaconGroupIds) {
                s.copy(beaconGroupIds = s.beaconGroupIds.filterNot { it == groupId })
            } else {
                s
            }
        }
        saveAllScenes(scenes)
    }

    // -------------------- 场景管理 --------------------

    fun loadAllScenes(): List<SceneRecord> {
        val map = linkedMapOf<String, SceneRecord>()
        var hasLegacyFormatWithoutDatasetField = false
        if (scenesFile.exists()) {
            runCatching {
                val arr = JSONArray(scenesFile.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.getString("scene_id")
                    val name = o.optString("name", id)
                    val enabled = o.optBoolean("enabled", true)
                    val fence = parseIndoorFenceObj(o.optJSONObject("indoor_fence"))
                    val geoObj = o.optJSONObject("geo_fence")
                    val geoFence = if (geoObj != null) {
                        GeoFence(
                            centerLat = geoObj.optDouble("center_lat", 0.0),
                            centerLon = geoObj.optDouble("center_lon", 0.0),
                            radiusMeters = geoObj.optDouble("radius_meters", 150.0)
                        )
                    } else {
                        null
                    }
                    val groupIds = jsonArrayToStringList(o.optJSONArray("beacon_group_ids"))
                    val datasetIds = if (o.has("dataset_ids")) {
                        jsonArrayToStringList(o.optJSONArray("dataset_ids"))
                    } else {
                        hasLegacyFormatWithoutDatasetField = true
                        emptyList()
                    }
                    map[id] = SceneRecord(
                        sceneId = id,
                        name = name,
                        enabled = enabled,
                        beaconGroupIds = groupIds,
                        datasetIds = datasetIds,
                        indoorFence = fence,
                        geoFence = geoFence,
                        createdAtMs = o.optLong("created_at_ms", 0L)
                    )
                }
            }
        }
        // 首次启动提供 2 个默认常用场景
        if (map.isEmpty() && !scenesFile.exists()) {
            map["home_east"] = SceneRecord("home_east", "小区东门", createdAtMs = System.currentTimeMillis())
            map["company_b2"] = SceneRecord("company_b2", "公司地库", createdAtMs = System.currentTimeMillis())
            saveAllScenes(map.values.toList())
        }
        // 对旧版无 dataset_ids 字段的场景执行一次性关联迁移
        if (hasLegacyFormatWithoutDatasetField) {
            val allPacks = loadAllPacks()
            allPacks.forEach { pack ->
                val scene = map[pack.routeId]
                if (scene != null && pack.packId !in scene.datasetIds) {
                    map[pack.routeId] = scene.copy(datasetIds = scene.datasetIds + pack.packId)
                }
            }
            saveAllScenes(map.values.toList())
        }
        return map.values.toList()
    }

    private fun saveAllScenes(scenes: List<SceneRecord>) {
        val arr = JSONArray()
        scenes.forEach { s ->
            arr.put(JSONObject().apply {
                put("scene_id", s.sceneId)
                put("name", s.name)
                put("enabled", s.enabled)
                put("beacon_group_ids", JSONArray(s.beaconGroupIds))
                put("dataset_ids", JSONArray(s.datasetIds))
                put("created_at_ms", s.createdAtMs)
                put("indoor_fence", encodeIndoorFenceObj(s.indoorFence))
                if (s.geoFence != null) {
                    put("geo_fence", JSONObject().apply {
                        put("center_lat", s.geoFence.centerLat)
                        put("center_lon", s.geoFence.centerLon)
                        put("radius_meters", s.geoFence.radiusMeters)
                    })
                }
            })
        }
        writeTextAtomic(scenesFile, arr.toString(2))
    }

    fun createOrUpdateScene(sceneId: String, name: String): SceneRecord {
        val cleanId = sanitizeRouteId(sceneId)
        val cleanName = name.trim().ifBlank { cleanId }
        val existing = loadAllScenes().toMutableList()
        val idx = existing.indexOfFirst { it.sceneId == cleanId }
        val record = if (idx >= 0) {
            existing[idx].copy(name = cleanName)
        } else {
            SceneRecord(cleanId, cleanName, enabled = true, createdAtMs = System.currentTimeMillis())
        }
        if (idx >= 0) existing[idx] = record else existing.add(0, record)
        saveAllScenes(existing)
        return record
    }

    fun toggleSceneEnabled(sceneId: String, enabled: Boolean) {
        val updated = loadAllScenes().map { s ->
            if (s.sceneId == sceneId) s.copy(enabled = enabled) else s
        }
        saveAllScenes(updated)
    }

    fun setSceneBeaconGroups(sceneId: String, groupIds: List<String>) {
        val cleanIds = groupIds.distinct()
        val updated = loadAllScenes().map { s ->
            if (s.sceneId == sceneId) s.copy(beaconGroupIds = cleanIds) else s
        }
        saveAllScenes(updated)
    }

    fun setSceneDatasets(sceneId: String, datasetIds: List<String>) {
        val cleanIds = datasetIds.distinct()
        val updated = loadAllScenes().map { s ->
            if (s.sceneId == sceneId) s.copy(datasetIds = cleanIds) else s
        }
        saveAllScenes(updated)
    }

    fun updateSceneGeoFence(sceneId: String, geoFence: GeoFence?) {
        val updated = loadAllScenes().map { s ->
            if (s.sceneId == sceneId) s.copy(geoFence = geoFence) else s
        }
        saveAllScenes(updated)
    }

    /**
     * 仅删除场景本身，保留独立的数据集与信标分组。
     */
    fun deleteScene(sceneId: String) {
        val remaining = loadAllScenes().filterNot { it.sceneId == sceneId }
        saveAllScenes(remaining)
    }

    // -------------------- 数据集管理（独立于场景生命周期） --------------------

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

        val sorted = labels.sortedBy { it.videoSeconds ?: 0.0 }
        val safeApproach = approach.trim().ifBlank { sorted.first().approach.ifBlank { "默认来向" } }
        val safeLighting = lighting.trim().ifBlank { "白天" }
        val existingPack = existingPackId?.let { id -> loadAllPacks().firstOrNull { it.packId == id } }
        val packId = existingPack?.packId ?: "ds_${System.currentTimeMillis()}_${shortSha256Hex("$cleanName::$safeApproach::$safeLighting::${System.nanoTime()}")}"
        val routeId = existingPack?.routeId ?: sanitizeRouteId(cleanName)

        val retriever = MediaMetadataRetriever()
        val keyframes = mutableListOf<OrbKeyframeTemplate>()
        val semanticRecords = mutableListOf<SemanticKeyframeRecord>()
        try {
            retriever.setDataSource(context, videoUri)


            val contextFrames = buildList {
                sorted.forEachIndexed { i, mark ->
                    val time = mark.videoSeconds ?: return@forEachIndexed
                    val previous = sorted.getOrNull(i - 1)?.videoSeconds
                    if (time >= 0.7 && mark.command != CommandType.NONE.wireName &&
                        (previous == null || time - previous >= 3.0)
                    ) {
                        val leadIn = (time - 2.0).coerceAtLeast(0.1)
                        add(mark.copy(
                            videoSeconds = leadIn,
                            command = CommandType.NONE.wireName,
                            direction = CommandType.NONE.labelZh,
                            leadTimeMs = 0,
                            landmarkNote = ""
                        ))
                    }
                }
            }
            (sorted + contextFrames).sortedBy { it.videoSeconds ?: 0.0 }.forEach { entry ->
                val index = keyframes.size
                val sec = entry.videoSeconds ?: 0.0
                val bmp = retriever.getFrameAtTime(
                    (sec * 1_000_000.0).toLong(),
                    MediaMetadataRetriever.OPTION_CLOSEST
                )
                if (bmp != null) {
                    val cmd = runCatching { CommandType.valueOf(entry.command) }
                        .getOrElse { CommandType.fromLabelZh(entry.direction) }
                    val lmId = entry.landmarkNote.trim()
                        .takeIf { it.isNotEmpty() }
                        ?: "${cleanName}_lm_$index"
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
                    bmp.recycle()
                    if (tpl != null) keyframes += tpl.copy(dlFeatures = dl)
                }
            }
        } finally {
            runCatching { retriever.release() }
        }

        require(keyframes.isNotEmpty()) { "未能从视频抽取有效 ORB 特征点，请确认视频可读且画面纹理清晰" }

        val semanticFilePath = if (enableSemanticExport && (semanticRecords.isNotEmpty() || voiceMemos.isNotEmpty())) {
            val semanticDir = File(routesDir, "semantic").apply { mkdirs() }
            val semanticFile = File(semanticDir, "${packId}_semantic_det.json")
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
            writeTextAtomic(semanticFile, semanticJson)
            semanticFile.absolutePath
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
            enabled = existingPack?.enabled ?: true,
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
        savePack(pack)
        pack
    }

    fun updateDatasetMetadata(
        packId: String,
        newName: String,
        approach: String,
        lighting: String,
        allowGarageInherit: Boolean
    ): OrbRoutePack? {
        val existing = loadAllPacks().firstOrNull { it.packId == packId } ?: return null
        val updated = existing.copy(
            displayName = newName.trim().ifBlank { existing.displayName },
            approach = approach.trim().ifBlank { existing.approach },
            lighting = lighting.trim().ifBlank { existing.lighting },
            allowGarageInherit = allowGarageInherit
        )
        savePack(updated)
        return updated
    }

    fun buildAndSaveFromVideo(
        context: Context,
        orbEngine: OrbFeatureEngine,
        videoUri: Uri,
        labels: List<LabelEntry>,
        fence: GeoFence,
        allowGarageInherit: Boolean,
        indoorFence: IndoorBeaconFence = IndoorBeaconFence(),
        lighting: String = "白天"
    ): Result<OrbRoutePack> {
        val first = labels.firstOrNull()
        val routeId = first?.routeId ?: "custom_route"
        val approach = first?.approach ?: "默认来向"
        val lens = LensType.fromWireName(first?.lens ?: "1x")
        val res = saveDatasetFromVideo(
            context = context,
            orbEngine = orbEngine,
            existingPackId = buildPackId(routeId, approach, lens, lighting),
            datasetName = "$routeId · $approach ($lighting)",
            videoUri = videoUri,
            videoPathHint = videoUri.toString(),
            labels = labels,
            fence = fence,
            allowGarageInherit = allowGarageInherit,
            approach = approach,
            lighting = lighting,
            lens = lens
        )
        res.getOrNull()?.let { pack ->
            if (!indoorFence.isEmpty()) {
                savePack(pack.copy(indoorFence = indoorFence))
            }
            val scene = loadAllScenes().firstOrNull { it.sceneId == pack.routeId }
                ?: createOrUpdateScene(pack.routeId, pack.routeId)
            if (pack.packId !in scene.datasetIds) {
                setSceneDatasets(scene.sceneId, scene.datasetIds + pack.packId)
            }
        }
        return res
    }

    fun enrichPackWithDlFeatures(
        context: Context,
        packId: String,
        onnxEngine: OnnxVisualEngine
    ): Result<OrbRoutePack> = runCatching {
        val pack = loadAllPacks().firstOrNull { it.packId == packId }
            ?: error("未找到数据集: $packId")
        require(onnxEngine.hasAnyVisionModel()) { "ONNX 视觉模型尚未加载，请先检查「设置 -> 暗光深度学习引擎」" }
        require(pack.videoPath.isNotBlank()) { "该数据集缺少关联视频路径，无法补提深度特征" }

        val uri = if (pack.videoPath.startsWith("/")) {
            Uri.fromFile(File(pack.videoPath))
        } else {
            Uri.parse(pack.videoPath)
        }
        val sortedLabels = pack.labels.sortedBy { it.videoSeconds ?: 0.0 }
        val retriever = MediaMetadataRetriever()
        val updatedKeyframes = mutableListOf<OrbKeyframeTemplate>()
        try {
            retriever.setDataSource(context, uri)
            val hasAutoEntry = pack.keyframes.any { it.id.endsWith("_entry_0") }
            val firstSec = sortedLabels.firstOrNull()?.videoSeconds ?: 0.0
            pack.keyframes.forEachIndexed { idx, kf ->
                val sec = when {
                    hasAutoEntry && idx == 0 -> (firstSec - 2.0).coerceAtLeast(0.2)
                    hasAutoEntry -> sortedLabels.getOrNull(idx - 1)?.videoSeconds ?: firstSec
                    else -> sortedLabels.getOrNull(idx)?.videoSeconds ?: firstSec
                }
                val bmp = retriever.getFrameAtTime(
                    (sec * 1_000_000.0).toLong(),
                    MediaMetadataRetriever.OPTION_CLOSEST
                )
                if (bmp != null) {
                    val dl = onnxEngine.extractKeyframeFeatures(bmp)
                    bmp.recycle()
                    updatedKeyframes += kf.copy(dlFeatures = dl)
                } else {
                    updatedKeyframes += kf
                }
            }
        } finally {
            runCatching { retriever.release() }
        }
        val updated = pack.copy(
            routeVersion = "v1.2-m5-hybrid",
            keyframes = updatedKeyframes
        )
        savePack(updated)
        updated
    }

    fun savePack(pack: OrbRoutePack): File {
        val kfArray = JSONArray()
        pack.keyframes.forEach { kf ->
            val xyArr = JSONArray()
            kf.keypointsXY.forEach { xyArr.put(it.toDouble()) }
            kfArray.put(JSONObject().apply {
                put("id", kf.id)
                put("sequence_index", kf.sequenceIndex)
                put("keypoints_xy", xyArr)
                put("descriptor_rows", kf.descriptorRows)
                put("descriptor_cols", kf.descriptorCols)
                put("descriptor_b64", Base64.getEncoder().encodeToString(kf.descriptorBytes))
                put("is_trigger_point", kf.isTriggerPoint)
                put("trigger_command", kf.triggerCommand.wireName)
                put("lead_time_ms", kf.leadTimeMs)
                kf.dlFeatures?.let { dl ->
                    dl.vprEmbedding?.let { vpr ->
                        put("vpr_dim", vpr.size)
                        put("vpr_b64", encodeFloatArrayB64(vpr))
                    }
                    if (dl.xfeatKeypointsXY != null && dl.xfeatDescriptors != null && dl.xfeatDescRows > 0) {
                        put("xfeat_rows", dl.xfeatDescRows)
                        put("xfeat_cols", dl.xfeatDescCols)
                        put("xfeat_xy_b64", encodeFloatArrayB64(dl.xfeatKeypointsXY))
                        put("xfeat_desc_b64", encodeFloatArrayB64(dl.xfeatDescriptors))
                    }
                }
            })
        }

        val labelsArray = JSONArray().apply {
            pack.labels.forEach { put(it.toJsonObject()) }
        }

        val root = JSONObject().apply {
            put("pack_id", pack.packId)
            put("route_id", pack.routeId)
            put("display_name", pack.displayName)
            put("route_version", pack.routeVersion)
            put("approach", pack.approach)
            put("lighting", pack.lighting)
            put("lens", pack.lens.wireName)
            pack.calibration?.let { put(CameraCalibration.KEY, it.toJson()) }
            put("enabled", pack.enabled)
            put("allow_garage_inherit", pack.allowGarageInherit)
            put("created_at_ms", pack.createdAtMs)
            put("video_path", pack.videoPath)
            put("semantic_json_path", pack.semanticJsonPath)
            put("excluded_reference_signals", JSONArray(pack.excludedReferenceSignals.sorted()))
            pack.routeReferenceSignals?.let { put("route_reference_signals", JSONArray(it.sorted())) }
            put("labels", labelsArray)
            put("fence", JSONObject().apply {
                put("center_lat", pack.fence.centerLat)
                put("center_lon", pack.fence.centerLon)
                put("radius_meters", pack.fence.radiusMeters)
            })
            put("indoor_fence", encodeIndoorFenceObj(pack.indoorFence))
            put("keyframes", kfArray)
        }

        val outFile = File(routesDir, "${pack.packId}_orb.json")
        writeTextAtomic(outFile, root.toString())
        return outFile
    }

    fun loadAllPacks(): List<OrbRoutePack> {
        val files = routesDir.listFiles { f ->
            f.isFile && (f.name.endsWith("_orb.json") || f.name.endsWith("_verified.json"))
        } ?: return emptyList()

        val seenPackIds = HashSet<String>()
        return files.sortedByDescending { it.lastModified() }.mapNotNull { file ->
            runCatching { parsePack(JSONObject(file.readText())) }.getOrNull()
        }.filter { pack ->
            seenPackIds.add(pack.packId)
        }
    }

    fun togglePackEnabled(packId: String, enabled: Boolean) {
        val pack = loadAllPacks().firstOrNull { it.packId == packId } ?: return
        savePack(pack.copy(enabled = enabled))
    }

    fun updateIndoorFence(packId: String, indoorFence: IndoorBeaconFence) {
        val pack = loadAllPacks().firstOrNull { it.packId == packId } ?: return
        savePack(pack.copy(indoorFence = indoorFence))
    }

    fun updateSceneIndoorFence(routeId: String, indoorFence: IndoorBeaconFence) {
        val updatedScenes = loadAllScenes().map {
            if (it.sceneId == routeId) it.copy(indoorFence = indoorFence) else it
        }
        saveAllScenes(updatedScenes)
        loadAllPacks()
            .filter { it.routeId == routeId }
            .forEach { pack -> savePack(pack.copy(indoorFence = indoorFence)) }
    }

    fun deleteDataset(packId: String) {
        val targetPack = loadAllPacks().firstOrNull { it.packId == packId }
        deletePack(packId)
        val rawVideo = targetPack?.videoPath.orEmpty()
        if (rawVideo.isNotBlank()) {
            runCatching {
                val path = if (rawVideo.startsWith("file://")) Uri.parse(rawVideo).path else rawVideo
                if (!path.isNullOrBlank()) {
                    val file = File(path)
                    // 仅清理应用私有 datasets_videos 目录下的录像文件，绝不误删外部/相册文件
                    if (file.exists() && file.parentFile?.name == "datasets_videos") {
                        file.delete()
                    }
                }
            }
        }
        val updatedScenes = loadAllScenes().map { s ->
            if (packId in s.datasetIds) {
                s.copy(datasetIds = s.datasetIds.filterNot { it == packId })
            } else {
                s
            }
        }
        saveAllScenes(updatedScenes)
    }

    fun deletePack(packId: String) {
        val newFile = File(routesDir, "${packId}_orb.json")
        if (newFile.exists()) newFile.delete()
        val legacyPrefix = packId.substringBefore("__")
        val legacyFile = File(routesDir, "${legacyPrefix}_verified.json")
        if (legacyFile.exists()) {
            val parsed = runCatching { parsePack(JSONObject(legacyFile.readText())) }.getOrNull()
            if (parsed?.packId == packId) {
                legacyFile.delete()
            }
        }
    }

    private fun parsePack(obj: JSONObject): OrbRoutePack {
        val routeId = obj.optString("route_id", "custom_route")
        val approach = obj.optString("approach", "默认来向")
        val lighting = obj.optString("lighting", "白天")
        val lens = LensType.fromWireName(obj.optString("lens", "1x"))
        val packId = obj.optString("pack_id", "").ifBlank { buildPackId(routeId, approach, lens, lighting) }

        val fenceObj = obj.getJSONObject("fence")
        val indoorFence = parseIndoorFenceObj(obj.optJSONObject("indoor_fence"))
        val kfArray = obj.getJSONArray("keyframes")
        val keyframes = mutableListOf<OrbKeyframeTemplate>()
        for (i in 0 until kfArray.length()) {
            val k = kfArray.getJSONObject(i)
            val xyJson = k.getJSONArray("keypoints_xy")
            val xy = FloatArray(xyJson.length()) { idx -> xyJson.getDouble(idx).toFloat() }
            val descBytes = Base64.getMimeDecoder().decode(k.getString("descriptor_b64"))
            val cmd = runCatching { CommandType.valueOf(k.getString("trigger_command")) }
                .getOrDefault(CommandType.NONE)
            val vprB64 = k.optString("vpr_b64", "")
            val xfXyB64 = k.optString("xfeat_xy_b64", "")
            val xfDescB64 = k.optString("xfeat_desc_b64", "")
            val dlFeatures = if (vprB64.isNotBlank() || xfDescB64.isNotBlank()) {
                DlKeyframeFeatures(
                    vprEmbedding = if (vprB64.isNotBlank()) decodeFloatArrayB64(vprB64) else null,
                    xfeatKeypointsXY = if (xfXyB64.isNotBlank()) decodeFloatArrayB64(xfXyB64) else null,
                    xfeatDescRows = k.optInt("xfeat_rows", 0),
                    xfeatDescCols = k.optInt("xfeat_cols", 64),
                    xfeatDescriptors = if (xfDescB64.isNotBlank()) decodeFloatArrayB64(xfDescB64) else null
                )
            } else {
                null
            }
            keyframes += OrbKeyframeTemplate(
                id = k.getString("id"),
                sequenceIndex = k.getInt("sequence_index"),
                keypointsXY = xy,
                descriptorRows = k.getInt("descriptor_rows"),
                descriptorCols = k.getInt("descriptor_cols"),
                descriptorBytes = descBytes,
                isTriggerPoint = k.getBoolean("is_trigger_point"),
                triggerCommand = cmd,
                leadTimeMs = k.getInt("lead_time_ms"),
                dlFeatures = dlFeatures
            )
        }
        val labelsJson = obj.optJSONArray("labels")
        val labels = if (labelsJson != null && labelsJson.length() > 0) {
            runCatching { LabelEntry.parseFromJsonString(labelsJson.toString()) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        return OrbRoutePack(
            packId = packId,
            routeId = routeId,
            displayName = obj.optString("display_name", "$routeId · $approach ($lighting)"),
            routeVersion = obj.optString("route_version", "v1.0-orb-local"),
            approach = approach,
            lighting = lighting,
            lens = lens,
            calibration = CameraCalibration.read(obj)?.also { require(it.lens == lens) },
            enabled = obj.optBoolean("enabled", true),
            allowGarageInherit = obj.optBoolean("allow_garage_inherit", false),
            fence = GeoFence(
                centerLat = fenceObj.getDouble("center_lat"),
                centerLon = fenceObj.getDouble("center_lon"),
                radiusMeters = fenceObj.getDouble("radius_meters")
            ),
            indoorFence = indoorFence,
            keyframes = keyframes,
            videoPath = obj.optString("video_path", ""),
            labels = labels,
            createdAtMs = obj.optLong("created_at_ms", 0L),
            semanticJsonPath = obj.optString("semantic_json_path", ""),
            excludedReferenceSignals = jsonArrayToStringList(obj.optJSONArray("excluded_reference_signals")).toSet(),
            routeReferenceSignals = obj.optJSONArray("route_reference_signals")?.let { jsonArrayToStringList(it).toSet() }
        )
    }

    private fun jsonArrayToStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotEmpty()) add(s)
            }
        }
    }

    private fun encodeIndoorFenceObj(fence: IndoorBeaconFence): JSONObject = JSONObject().apply {
        put("wifi_bssids", JSONArray(fence.wifiBssids.toList()))
        put("ble_addresses", JSONArray(fence.bleAddresses.toList()))
        put("min_rssi_dbm", fence.minRssiDbm)
    }

    private fun parseIndoorFenceObj(indoorObj: JSONObject?): IndoorBeaconFence {
        if (indoorObj == null) return IndoorBeaconFence()
        val wifis = mutableSetOf<String>()
        val wArr = indoorObj.optJSONArray("wifi_bssids")
        if (wArr != null) {
            for (i in 0 until wArr.length()) wifis += wArr.getString(i).uppercase()
        }
        val bles = mutableSetOf<String>()
        val bArr = indoorObj.optJSONArray("ble_addresses")
        if (bArr != null) {
            for (i in 0 until bArr.length()) bles += bArr.getString(i).uppercase()
        }
        return IndoorBeaconFence(
            wifiBssids = wifis,
            bleAddresses = bles,
            minRssiDbm = indoorObj.optInt("min_rssi_dbm", -88)
        )
    }

    companion object {
        fun resolveEffectiveIndoorFence(
            scene: SceneRecord,
            groups: List<BeaconGroup>
        ): IndoorBeaconFence {
            val groupMap = groups.associateBy { it.groupId }
            val wifis = LinkedHashSet<String>()
            val bles = LinkedHashSet<String>()
            var minRssi = scene.indoorFence.minRssiDbm

            scene.indoorFence.wifiBssids.forEach { wifis += it.trim().uppercase() }
            scene.indoorFence.bleAddresses.forEach { bles += it.trim().uppercase() }

            scene.beaconGroupIds.forEach { gid ->
                val g = groupMap[gid] ?: return@forEach
                g.wifiBssids.forEach { wifis += it.trim().uppercase() }
                g.bleAddresses.forEach { bles += it.trim().uppercase() }
                if (g.minRssiDbm < minRssi) minRssi = g.minRssiDbm
            }
            return IndoorBeaconFence(
                wifiBssids = wifis.filter { it.isNotEmpty() }.toSet(),
                bleAddresses = bles.filter { it.isNotEmpty() }.toSet(),
                minRssiDbm = minRssi
            )
        }

        fun sanitizeRouteId(rawRouteId: String): String =
            rawRouteId.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "custom_route" }

        fun buildPackId(
            routeId: String,
            approach: String,
            lens: LensType,
            lighting: String = "白天"
        ): String {
            val safeRoute = sanitizeRouteId(routeId)
            val safeApproach = approach.trim().ifBlank { "default" }
            val safeLighting = lighting.trim().ifBlank { "白天" }
            val keyHash = shortSha256Hex("$safeApproach::$safeLighting")
            val safeLens = lens.wireName.replace(".", "_")
            return "${safeRoute}__${keyHash}__${safeLens}"
        }

        private fun shortSha256Hex(input: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return bytes.take(4).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        }

        private fun encodeFloatArrayB64(arr: FloatArray): String {
            val bb = ByteBuffer.allocate(arr.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            arr.forEach { bb.putFloat(it) }
            return Base64.getEncoder().encodeToString(bb.array())
        }

        private fun decodeFloatArrayB64(b64: String): FloatArray {
            val bytes = Base64.getMimeDecoder().decode(b64)
            val fb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            return FloatArray(fb.remaining()) { fb.get() }
        }
    }
}
