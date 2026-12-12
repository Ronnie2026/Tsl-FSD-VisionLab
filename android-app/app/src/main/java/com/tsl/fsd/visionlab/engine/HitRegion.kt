package com.tsl.fsd.visionlab.engine

/** 归一化到整帧的区域，取值 0..1，与分辨率和旋转无关。 */
data class NormRegion(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

/**
 * 由 RANSAC 内点求命中区域。掩码与 srcPoints 一一对应，非零即内点。
 * 内点少于 4 个时认为不足以框出目标，返回 null。
 */
internal fun inlierRegion(
    srcPoints: List<Pair<Float, Float>>,
    inlierMask: ByteArray,
    frameWidth: Int,
    frameHeight: Int
): NormRegion? {
    if (frameWidth <= 0 || frameHeight <= 0) return null
    var minX = Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    var count = 0
    for (i in srcPoints.indices) {
        if (i >= inlierMask.size || inlierMask[i].toInt() == 0) continue
        val (x, y) = srcPoints[i]
        if (x < minX) minX = x
        if (y < minY) minY = y
        if (x > maxX) maxX = x
        if (y > maxY) maxY = y
        count++
    }
    if (count < 4) return null
    return NormRegion(
        left = (minX / frameWidth).coerceIn(0f, 1f),
        top = (minY / frameHeight).coerceIn(0f, 1f),
        right = (maxX / frameWidth).coerceIn(0f, 1f),
        bottom = (maxY / frameHeight).coerceIn(0f, 1f)
    )
}