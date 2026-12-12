package com.tsl.fsd.visionlab.ui

import com.tsl.fsd.visionlab.engine.NormRegion

internal data class PxRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

/**
 * PreviewView 为 FIT_CENTER：画面按帧宽高比完整放入视图并居中留黑边。
 * 分析帧与预览同为 4:3，视野一致，故归一化坐标可线性映射到该矩形。
 */
internal fun fitCenterImageRect(viewWidth: Float, viewHeight: Float, frameWidth: Int, frameHeight: Int): PxRect {
    if (viewWidth <= 0f || viewHeight <= 0f || frameWidth <= 0 || frameHeight <= 0) {
        return PxRect(0f, 0f, 0f, 0f)
    }
    val frameAspect = frameWidth.toFloat() / frameHeight
    val viewAspect = viewWidth / viewHeight
    val width: Float
    val height: Float
    if (viewAspect > frameAspect) {
        height = viewHeight
        width = viewHeight * frameAspect
    } else {
        width = viewWidth
        height = viewWidth / frameAspect
    }
    val left = (viewWidth - width) / 2f
    val top = (viewHeight - height) / 2f
    return PxRect(left, top, left + width, top + height)
}

internal fun mapRegion(image: PxRect, region: NormRegion): PxRect = PxRect(
    left = image.left + region.left * (image.right - image.left),
    top = image.top + region.top * (image.bottom - image.top),
    right = image.left + region.right * (image.right - image.left),
    bottom = image.top + region.bottom * (image.bottom - image.top)
)

internal fun mapYoloBox(image: PxRect, cx: Float, cy: Float, width: Float, height: Float): PxRect {
    val w = width * (image.right - image.left)
    val h = height * (image.bottom - image.top)
    val centerX = image.left + cx * (image.right - image.left)
    val centerY = image.top + cy * (image.bottom - image.top)
    return PxRect(centerX - w / 2f, centerY - h / 2f, centerX + w / 2f, centerY + h / 2f)
}