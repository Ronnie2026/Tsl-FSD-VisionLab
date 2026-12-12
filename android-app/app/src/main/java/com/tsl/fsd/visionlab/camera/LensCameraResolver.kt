package com.tsl.fsd.visionlab.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import kotlin.math.roundToInt
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.LensType
import kotlin.math.atan

data class LensBinding(
    val selector: CameraSelector,
    val physicalCameraId: String?,
    val zoomRatio: Float,
    val statusText: String,
    val effectiveLens: LensType = LensType.LENS_1X
)

internal data class LensCandidate(
    val fovRadians: Double,
    val logicalCameraId: String? = null,
    val physicalCameraId: String? = null
)

internal sealed interface UltraWideChoice {
    data class Zoom(val ratio: Float) : UltraWideChoice
    data class AuxCamera(val logicalCameraId: String?, val physicalCameraId: String?) : UltraWideChoice
    object Unavailable : UltraWideChoice
}

internal fun chooseUltraWide(
    minZoomRatio: Float,
    baselineFov: Double?,
    candidates: List<LensCandidate>
): UltraWideChoice {
    if (minZoomRatio < 1f) return UltraWideChoice.Zoom(maxOf(minZoomRatio, 0.5f))
    val best = candidates.maxByOrNull { it.fovRadians }
    if (best != null && baselineFov != null && best.fovRadians >= baselineFov * 1.15) {
        return UltraWideChoice.AuxCamera(best.logicalCameraId, best.physicalCameraId)
    }
    return UltraWideChoice.Unavailable
}

internal fun horizontalFovOf(focalLengths: FloatArray?, sensorWidth: Float): Double? {
    val focal = focalLengths?.minOrNull() ?: return null
    if (focal <= 0f || sensorWidth <= 0f) return null
    return 2 * atan((sensorWidth / (2 * focal)).toDouble())
}

@androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
object LensCameraResolver {
    fun calibration(info: CameraInfo, binding: LensBinding): CameraCalibration {
        val zoom = checkNotNull(info.zoomState.value).zoomRatio
        check(kotlin.math.abs(zoom - binding.zoomRatio) < 0.001f)
        return CameraCalibration(binding.effectiveLens, Build.MODEL, Camera2CameraInfo.from(info).cameraId,
            binding.physicalCameraId, (zoom * 1000).roundToInt())
    }

    private const val TAG = "LensCameraResolver"

    fun resolve(context: Context, provider: ProcessCameraProvider, lens: LensType): LensBinding {
        val default = LensBinding(CameraSelector.DEFAULT_BACK_CAMERA, null, 1f, "1× 主摄")
        if (lens == LensType.LENS_1X) return default
        val unavailable = default.copy(statusText = "此设备未向本应用开放 0.5×，保持 1×")
        // DEFAULT_BACK_CAMERA 绑定 availableCameraInfos 中第一颗后摄
        val defaultInfo = provider.availableCameraInfos
            .firstOrNull { it.lensFacing == CameraSelector.LENS_FACING_BACK } ?: return unavailable
        val minZoom = defaultInfo.zoomState.value?.minZoomRatio ?: 1f
        val defaultId = runCatching { Camera2CameraInfo.from(defaultInfo).cameraId }.getOrNull()
        // 逻辑相机可能列出多颗物理镜头的焦距，基线取最长焦（主摄/长焦）一侧
        val baselineFov = runCatching {
            val c2 = Camera2CameraInfo.from(defaultInfo)
            val focals = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            val longest = focals?.maxOrNull()
            horizontalFovOf(
                longest?.let { floatArrayOf(it) },
                c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width ?: 0f
            )
        }.getOrNull()

        val manager = context.getSystemService(CameraManager::class.java)
        val backInfos = provider.availableCameraInfos
            .filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
        val candidates = mutableListOf<LensCandidate>()
        val inventory = mutableListOf<String>()
        backInfos.forEach { info ->
            val id = runCatching { Camera2CameraInfo.from(info).cameraId }.getOrNull() ?: return@forEach
            val fov = fovOf(info)
            inventory += "cam$id=${fov?.let { "%.3f".format(it) }}"
            if (id != defaultId && fov != null) candidates += LensCandidate(fov, logicalCameraId = id)
            // 超广角常是逻辑多摄下的物理子镜头，必须逐颗后摄展开，只看默认那颗会漏
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching {
                    manager.getCameraCharacteristics(id).physicalCameraIds.forEach { pid ->
                        val pFov = fovOfCharacteristics(manager.getCameraCharacteristics(pid))
                        inventory += "phys$pid@$id=${pFov?.let { "%.3f".format(it) }}"
                        if (pFov != null) {
                            candidates += LensCandidate(pFov, logicalCameraId = id, physicalCameraId = pid)
                        }
                    }
                }.onFailure { AppLogManager.i(TAG, "读取 $id 物理镜头失败: ${it.message}") }
            }
        }
        runCatching {
            val known = backInfos.mapNotNull { runCatching { Camera2CameraInfo.from(it).cameraId }.getOrNull() }
            manager.cameraIdList.filter { it !in known }.forEach { id ->
                val ch = manager.getCameraCharacteristics(id)
                inventory += "unexposed$id facing=${ch.get(CameraCharacteristics.LENS_FACING)} " +
                    "fov=${fovOfCharacteristics(ch)?.let { "%.3f".format(it) }}"
            }
        }.onFailure { AppLogManager.i(TAG, "枚举平台相机失败: ${it.message}") }
        AppLogManager.i(TAG, "镜头清单: $inventory")
        AppLogManager.i(
            TAG,
            "0.5× 候选: minZoom=$minZoom baselineFov=$baselineFov candidates=$candidates"
        )

        return when (val choice = chooseUltraWide(minZoom, baselineFov, candidates)) {
            is UltraWideChoice.Zoom -> default.copy(zoomRatio = choice.ratio, statusText = "${choice.ratio}× 变焦", effectiveLens = LensType.LENS_0_5X)
            is UltraWideChoice.AuxCamera -> {
                val selector = if (choice.logicalCameraId != null) {
                    CameraSelector.Builder()
                        .requireLensFacing(CameraSelector.LENS_FACING_BACK)
                        .addCameraFilter { infos ->
                            infos.filter { runCatching { Camera2CameraInfo.from(it).cameraId }.getOrNull() == choice.logicalCameraId }
                        }
                        .build()
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                AppLogManager.i(TAG, "0.5× 选用超广角 logical=${choice.logicalCameraId} physical=${choice.physicalCameraId}")
                LensBinding(selector, choice.physicalCameraId, 1f, "0.5× 超广角", LensType.LENS_0_5X)
            }
            UltraWideChoice.Unavailable -> unavailable
        }
    }

    private fun fovOf(info: CameraInfo): Double? = runCatching {
        val c2 = Camera2CameraInfo.from(info)
        horizontalFovOf(
            c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS),
            c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width ?: 0f
        )
    }.getOrNull()

    private fun fovOfCharacteristics(c: CameraCharacteristics): Double? = horizontalFovOf(
        c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS),
        c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width ?: 0f
    )
}
