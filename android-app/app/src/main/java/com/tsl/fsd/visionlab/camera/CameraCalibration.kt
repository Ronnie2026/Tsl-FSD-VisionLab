package com.tsl.fsd.visionlab.camera

import com.tsl.fsd.visionlab.model.LensType
import org.json.JSONObject

/** Identifies the bound camera configuration, including dedicated 0.5× cameras at 1× zoom. */
data class CameraCalibration(
    val lens: LensType,
    val model: String,
    val cameraId: String,
    val physicalId: String?,
    val zoomMilli: Int
) {
    init {
        require(model.isNotBlank() && cameraId.isNotBlank() && zoomMilli > 0)
        require(physicalId == null || physicalId.isNotBlank())
    }

    fun matches(sampleLens: LensType, recorded: CameraCalibration?): Boolean =
        lens == sampleLens && (recorded == null || recorded == this)

    fun toJson(): JSONObject = JSONObject()
        .put("lens", lens.wireName)
        .put("model", model)
        .put("camera_id", cameraId)
        .put("physical_id", physicalId ?: JSONObject.NULL)
        .put("zoom_milli", zoomMilli)

    companion object {
        const val KEY = "camera_calibration"

        fun read(source: JSONObject): CameraCalibration? {
            if (!source.has(KEY)) return null
            val obj = source.getJSONObject(KEY)
            require(obj.has("physical_id"))
            return CameraCalibration(
                LensType.values().single { it.wireName == obj.getString("lens") },
                obj.getString("model"), obj.getString("camera_id"),
                if (obj.isNull("physical_id")) null else obj.getString("physical_id"),
                obj.getInt("zoom_milli")
            )
        }
    }
}
