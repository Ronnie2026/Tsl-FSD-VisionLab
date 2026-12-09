package com.tsl.fsd.visionlab.recorder

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Base64
import com.tsl.fsd.visionlab.engine.OrbFeatureEngine
import com.tsl.fsd.visionlab.engine.OrbKeyframeTemplate
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoFence
import com.tsl.fsd.visionlab.model.IndoorBeaconFence
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.model.LensType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class SceneRecord(
    val sceneId: String,
    val name: String,
    val indoorFence: IndoorBeaconFence = IndoorBeaconFence(),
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
    val createdAtMs: Long
) {
    val logicalRouteKey: String get() = "$routeId::$approach"

    fun totalKeypoints(): Int = keyframes.sumOf { it.descriptorRows }

    fun triggerSummary(): String {
        val cmds = keyframes.filter { it.isTriggerPoint && it.triggerCommand != CommandType.NONE }
            .map { "${it.triggerCommand.shortCode}(${it.triggerCommand.labelZh})" }
            .distinct()
        return if (cmds.isEmpty()) "无转向触发" else cmds.joinToString(" / ")
    }
}

class RoutePackStore(context: Context) {
    private val routesDir = File(context.filesDir, "routes").apply { mkdirs() }
    private val scenesFile = File(routesDir, "scenes.json")

    fun loadAllScenes(): List<SceneRecord> {
        val map = linkedMapOf<String, SceneRecord>()
        if (scenesFile.exists()) {
            runCatching {
                val arr = JSONArray(scenesFile.readText())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val id = o.getString("scene_id")
                    val name = o.optString("name", id)
                    val fence = parseIndoorFenceObj(o.optJSONObject("indoor_fence"))
                    map[id] = SceneRecord(
                        sceneId = id,
                        name = name,
                        indoorFence = fence,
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
        // 自动合并已有 ORB 包中出现过的场景
        loadAllPacks().forEach { pack ->
            if (pack.routeId !in map) {
                map[pack.routeId] = SceneRecord(
                    sceneId = pack.routeId,
                    name = pack.routeId,
                    indoorFence = pack.indoorFence,
                    createdAtMs = pack.createdAtMs
                )
            } else if (map[pack.routeId]?.indoorFence?.isEmpty() == true && !pack.indoorFence.isEmpty()) {
                map[pack.routeId] = map[pack.routeId]!!.copy(indoorFence = pack.indoorFence)
            }
        }
        return map.values.toList()
    }

    private fun saveAllScenes(scenes: List<SceneRecord>) {
        val arr = JSONArray()
        scenes.forEach { s ->
            arr.put(JSONObject().apply {
                put("scene_id", s.sceneId)
                put("name", s.name)
                put("created_at_ms", s.createdAtMs)
                put("indoor_fence", encodeIndoorFenceObj(s.indoorFence))
            })
        }
        scenesFile.writeText(arr.toString(2))
    }

    fun createOrUpdateScene(sceneId: String, name: String): SceneRecord {
        val cleanId = sanitizeRouteId(sceneId)
        val cleanName = name.trim().ifBlank { cleanId }
        val existing = loadAllScenes().toMutableList()
        val idx = existing.indexOfFirst { it.sceneId == cleanId }
        val record = if (idx >= 0) {
            existing[idx].copy(name = cleanName)
        } else {
            SceneRecord(cleanId, cleanName, IndoorBeaconFence(), System.currentTimeMillis())
        }
        if (idx >= 0) existing[idx] = record else existing.add(0, record)
        saveAllScenes(existing)
        return record
    }

    fun deleteScene(sceneId: String) {
        val remaining = loadAllScenes().filterNot { it.sceneId == sceneId }
        saveAllScenes(remaining)
        loadAllPacks().filter { it.routeId == sceneId }.forEach { deletePack(it.packId) }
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
    ): Result<OrbRoutePack> = runCatching {
        require(labels.isNotEmpty()) { "请至少添加 1 条标注点后再提取 ORB 关键帧" }
        require(orbEngine.init()) { "OpenCV 原生库初始化失败" }

        val sorted = labels.sortedBy { it.videoSeconds ?: 0.0 }
        val first = sorted.first()
        val routeId = sanitizeRouteId(first.routeId)
        val approach = first.approach.trim().ifBlank { "默认来向" }
        val safeLighting = lighting.trim().ifBlank { "白天" }
        val lens = LensType.fromWireName(first.lens)
        val packId = buildPackId(routeId, approach, lens, safeLighting)
        // 自动确保场景记录存在，并继承该场景已绑定的信标库
        val existingScene = loadAllScenes().firstOrNull { it.sceneId == routeId }
        if (existingScene == null) {
            createOrUpdateScene(routeId, routeId)
        }
        val effectiveIndoorFence = when {
            !indoorFence.isEmpty() -> indoorFence
            existingScene != null && !existingScene.indoorFence.isEmpty() -> existingScene.indoorFence
            else -> loadAllPacks().firstOrNull { it.routeId == routeId && !it.indoorFence.isEmpty() }?.indoorFence
                ?: IndoorBeaconFence()
        }
        if (!effectiveIndoorFence.isEmpty()) {
            val updatedScenes = loadAllScenes().map {
                if (it.sceneId == routeId) it.copy(indoorFence = effectiveIndoorFence) else it
            }
            saveAllScenes(updatedScenes)
        }

        val retriever = MediaMetadataRetriever()
        val keyframes = mutableListOf<OrbKeyframeTemplate>()
        try {
            retriever.setDataSource(context, videoUri)

            // 如果只有 1 条触发点标注且时间 >= 2s，自动在触发前 2 秒额外抽取 1 帧作为入口前置地标，形成正向序列
            val firstSec = sorted.first().videoSeconds ?: 0.0
            if (sorted.size == 1 && firstSec >= 2.0) {
                val entrySec = (firstSec - 2.0).coerceAtLeast(0.2)
                val entryBmp = retriever.getFrameAtTime(
                    (entrySec * 1_000_000.0).toLong(),
                    MediaMetadataRetriever.OPTION_CLOSEST
                )
                if (entryBmp != null) {
                    val tpl = orbEngine.extractFromBitmap(
                        bitmap = entryBmp,
                        id = "${routeId}_entry_0",
                        sequenceIndex = 0,
                        isTriggerPoint = false,
                        triggerCommand = CommandType.NONE,
                        leadTimeMs = 0
                    )
                    entryBmp.recycle()
                    if (tpl != null) {
                        keyframes += tpl
                    }
                }
            }

            val seqOffset = keyframes.size
            sorted.forEachIndexed { idx, entry ->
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
                        ?: "${routeId}_lm_${idx + seqOffset}"
                    val tpl = orbEngine.extractFromBitmap(
                        bitmap = bmp,
                        id = lmId,
                        sequenceIndex = idx + seqOffset,
                        isTriggerPoint = cmd != CommandType.NONE,
                        triggerCommand = cmd,
                        leadTimeMs = entry.leadTimeMs
                    )
                    bmp.recycle()
                    if (tpl != null) {
                        keyframes += tpl
                    }
                }
            }
        } finally {
            runCatching { retriever.release() }
        }

        require(keyframes.isNotEmpty()) { "未能从视频抽取有效 ORB 特征点，请确认画面纹理清晰" }

        val pack = OrbRoutePack(
            packId = packId,
            routeId = routeId,
            displayName = "$routeId · $approach ($safeLighting)",
            routeVersion = "v1.0-orb-local",
            approach = approach,
            lighting = safeLighting,
            lens = lens,
            enabled = true,
            allowGarageInherit = allowGarageInherit,
            fence = fence,
            indoorFence = effectiveIndoorFence,
            keyframes = keyframes,
            createdAtMs = System.currentTimeMillis()
        )
        savePack(pack)
        pack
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
                put("descriptor_b64", Base64.encodeToString(kf.descriptorBytes, Base64.NO_WRAP))
                put("is_trigger_point", kf.isTriggerPoint)
                put("trigger_command", kf.triggerCommand.wireName)
                put("lead_time_ms", kf.leadTimeMs)
            })
        }

        val root = JSONObject().apply {
            put("pack_id", pack.packId)
            put("route_id", pack.routeId)
            put("display_name", pack.displayName)
            put("route_version", pack.routeVersion)
            put("approach", pack.approach)
            put("lighting", pack.lighting)
            put("lens", pack.lens.wireName)
            put("enabled", pack.enabled)
            put("allow_garage_inherit", pack.allowGarageInherit)
            put("created_at_ms", pack.createdAtMs)
            put("fence", JSONObject().apply {
                put("center_lat", pack.fence.centerLat)
                put("center_lon", pack.fence.centerLon)
                put("radius_meters", pack.fence.radiusMeters)
            })
            put("indoor_fence", encodeIndoorFenceObj(pack.indoorFence))
            put("keyframes", kfArray)
        }

        val outFile = File(routesDir, "${pack.packId}_orb.json")
        outFile.writeText(root.toString())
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

    fun deletePack(packId: String) {
        val newFile = File(routesDir, "${packId}_orb.json")
        if (newFile.exists()) newFile.delete()
        // 兼容清理旧命名文件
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
        val routeId = obj.getString("route_id")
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
            val descBytes = Base64.decode(k.getString("descriptor_b64"), Base64.NO_WRAP)
            val cmd = runCatching { CommandType.valueOf(k.getString("trigger_command")) }
                .getOrDefault(CommandType.NONE)
            keyframes += OrbKeyframeTemplate(
                id = k.getString("id"),
                sequenceIndex = k.getInt("sequence_index"),
                keypointsXY = xy,
                descriptorRows = k.getInt("descriptor_rows"),
                descriptorCols = k.getInt("descriptor_cols"),
                descriptorBytes = descBytes,
                isTriggerPoint = k.getBoolean("is_trigger_point"),
                triggerCommand = cmd,
                leadTimeMs = k.getInt("lead_time_ms")
            )
        }
        return OrbRoutePack(
            packId = packId,
            routeId = routeId,
            displayName = obj.optString("display_name", "$routeId · $approach ($lighting)"),
            routeVersion = obj.optString("route_version", "v1.0-orb-local"),
            approach = approach,
            lighting = lighting,
            lens = lens,
            enabled = obj.optBoolean("enabled", true),
            allowGarageInherit = obj.optBoolean("allow_garage_inherit", false),
            fence = GeoFence(
                centerLat = fenceObj.getDouble("center_lat"),
                centerLon = fenceObj.getDouble("center_lon"),
                radiusMeters = fenceObj.getDouble("radius_meters")
            ),
            indoorFence = indoorFence,
            keyframes = keyframes,
            createdAtMs = obj.optLong("created_at_ms", 0L)
        )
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
    }
}
