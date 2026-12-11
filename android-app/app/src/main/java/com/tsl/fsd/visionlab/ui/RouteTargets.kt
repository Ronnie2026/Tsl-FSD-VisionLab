package com.tsl.fsd.visionlab.ui

import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.view.Surface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsl.fsd.visionlab.engine.OnnxVisualEngine
import com.tsl.fsd.visionlab.engine.YoloDetection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlin.math.roundToInt

@OptIn(ExperimentalCoroutinesApi::class)
internal val routeTargetDispatcher = Dispatchers.Default.limitedParallelism(1)

internal fun detectRouteTargets(bitmap: Bitmap, engine: OnnxVisualEngine): List<YoloDetection> {
    val scale = minOf(1f, 640f / maxOf(bitmap.width, bitmap.height))
    val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
    val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
    val resized = Bitmap.createScaledBitmap(bitmap, w, h, true)
    val readable = if (resized.config == Bitmap.Config.HARDWARE) resized.copy(Bitmap.Config.ARGB_8888, false) else resized
    try {
        val pixels = IntArray(w * h)
        readable.getPixels(pixels, 0, w, 0, 0, w, h)
        val gray = ByteArray(pixels.size) { i ->
            val p = pixels[i]
            ((77 * (p shr 16 and 255) + 150 * (p shr 8 and 255) + 29 * (p and 255)) shr 8).toByte()
        }
        return (engine.detectTt100kFromGray(gray, w, h) + engine.detectYoloFromGray(gray, w, h)).take(12)
    } finally {
        if (readable !== resized) readable.recycle()
        if (resized !== bitmap) resized.recycle()
    }
}

@Composable
internal fun rememberCameraDisplayRotation(): Int {
    val view = LocalView.current
    val displays = LocalContext.current.getSystemService(DisplayManager::class.java)
    var rotation by remember(view) { mutableIntStateOf(view.display?.rotation ?: Surface.ROTATION_0) }
    DisposableEffect(view, displays) {
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                view.display?.let { if (it.displayId == displayId) rotation = it.rotation }
            }
        }
        displays.registerDisplayListener(listener, null)
        onDispose { displays.unregisterDisplayListener(listener) }
    }
    return rotation
}

@Composable
internal fun RouteTargetOverlay(detections: List<YoloDetection>, modifier: Modifier, aspect: Float? = null) {
    val textMeasurer = rememberTextMeasurer()
    Canvas(modifier) {
        val width = if (aspect == null) size.width else minOf(size.width, size.height * aspect)
        val height = if (aspect == null) size.height else minOf(size.height, size.width / aspect)
        val offsetX = (size.width - width) / 2
        val offsetY = (size.height - height) / 2
        val tint = Color(0xFF7CE9D2)
        detections.forEach { box ->
            val x1 = offsetX + (box.cx - box.width / 2).coerceIn(0f, 1f) * width
            val y1 = offsetY + (box.cy - box.height / 2).coerceIn(0f, 1f) * height
            val x2 = offsetX + (box.cx + box.width / 2).coerceIn(0f, 1f) * width
            val y2 = offsetY + (box.cy + box.height / 2).coerceIn(0f, 1f) * height
            drawRect(tint, Offset(x1, y1), Size(x2 - x1, y2 - y1), style = Stroke(2.dp.toPx()))
            val tag = textMeasurer.measure(box.label, style = TextStyle(color = Color.Black, fontSize = 11.sp))
            val left = minOf(x1, offsetX + width - tag.size.width).coerceAtLeast(offsetX)
            val top = (y1 - tag.size.height).coerceAtLeast(offsetY)
            drawRect(tint, Offset(left, top), Size(tag.size.width.toFloat(), tag.size.height.toFloat()))
            drawText(tag, topLeft = Offset(left, top))
        }
    }
}
