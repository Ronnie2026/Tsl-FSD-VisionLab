package com.tsl.fsd.visionlab.engine

import android.os.PowerManager

/** A thermal ceiling is temporary and never overwrites the user's scene preferences. */
internal class InferenceBudget(private val severe: Boolean = false, moderate: Boolean = false) {
    companion object {
        fun fromHeat(heat: Int?): InferenceBudget {
            if (android.os.Build.VERSION.SDK_INT < 29 || heat == null) return InferenceBudget()
            return InferenceBudget(heat >= PowerManager.THERMAL_STATUS_SEVERE,
                heat >= PowerManager.THERMAL_STATUS_MODERATE)
        }
    }

    val allowDetection = !severe && !moderate
    val status = when {
        severe -> "高温节能 | "
        !allowDetection -> "温控降频 | "
        else -> ""
    }

    fun mode(requested: VisionBackendMode) = if (severe) VisionBackendMode.ORB_ONLY else requested
    fun interval(requested: VisionBackendMode): Long = when {
        severe -> 650L
        !allowDetection -> 400L
        requested == VisionBackendMode.ORB_ONLY -> 330L
        requested == VisionBackendMode.HYBRID_AUTO -> 180L
        else -> 130L
    }
}
