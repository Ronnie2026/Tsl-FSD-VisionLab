package com.tsl.fsd.visionlab.ui

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.engine.VisionStateMachine
import com.tsl.fsd.visionlab.recorder.SceneRecord
import com.tsl.fsd.visionlab.ui.theme.*
import kotlinx.coroutines.delay
import kotlin.math.*

@Composable
internal fun FenceEditor(scene: SceneRecord, container: AppContainer) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val gps by container.gpsSnapshot.collectAsState()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        container.locationTracker.start()
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> container.locationTracker.start()
                Lifecycle.Event.ON_STOP -> container.locationTracker.stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            container.locationTracker.stop()
        }
    }
    val existing = scene.geoFence
    var radius by remember(existing) { mutableIntStateOf(existing?.radiusMeters?.roundToInt() ?: 150) }
    var useCurrent by remember(existing) { mutableStateOf(existing == null) }
    var fresh by remember(gps) { mutableStateOf(gps.isFresh()) }
    LaunchedEffect(gps) {
        delay((gps.updatedAtMs + 10001L - System.currentTimeMillis()).coerceAtLeast(0L))
        fresh = gps.isFresh()
    }
    val distance = if (existing != null && !useCurrent && fresh)
        VisionStateMachine.haversineDistanceMeters(existing.centerLat, existing.centerLon, gps.lat, gps.lon)
    else null
    // Increase the scale continuously so dragging right never shrinks the on-screen circle.
    val scale = 100 + radius
    val line = BorderLine
    val accent = AccentCyan
    val marker = WarnAmber
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("定位围栏", Modifier.weight(1f), color = TextPrimary, fontWeight = FontWeight.SemiBold)
        Text("半径 $radius 米", color = AccentCyan, fontWeight = FontWeight.SemiBold)
    }
    if (existing != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!useCurrent, { useCurrent = false }, label = { Text("原中心") })
            FilterChip(useCurrent, { useCurrent = true }, label = { Text("当前位置") })
        }
    } else {
        Text("以当前位置为中心，保存后应用到本场景所有线路。", color = TextSecondary, fontSize = 12.sp)
    }
    Box(Modifier.fillMaxWidth().height(168.dp).background(CardElevated, RoundedCornerShape(14.dp))) {
        Canvas(Modifier.fillMaxSize().padding(12.dp)) {
            val outer = size.minDimension / 2
            val r = outer * radius / scale
            for (i in 1..4) drawCircle(line.copy(alpha = 0.65f), outer * i / 4, style = Stroke(1.dp.toPx()))
            drawLine(line, Offset(center.x, center.y - outer), Offset(center.x, center.y + outer))
            drawLine(line, Offset(center.x - outer, center.y), Offset(center.x + outer, center.y))
            drawCircle(accent.copy(alpha = 0.16f), r)
            drawCircle(accent, r, style = Stroke(1.5.dp.toPx()))
            drawLine(accent, center, Offset(center.x + r, center.y), 1.5.dp.toPx())
            drawCircle(accent, 3.dp.toPx(), Offset(center.x + r, center.y))
            drawCircle(accent, 4.dp.toPx())
            if (distance != null && distance <= scale && existing != null) {
                val east = (gps.lon - existing.centerLon) * cos(Math.toRadians(existing.centerLat))
                val north = gps.lat - existing.centerLat
                val angle = atan2(north, east)
                val length = outer * distance.toFloat() / scale
                drawCircle(marker, 4.dp.toPx(), center + Offset(cos(angle).toFloat(), -sin(angle).toFloat()) * length)
            }
        }
        Text("北 ↑", Modifier.align(Alignment.TopStart).padding(10.dp), color = TextSecondary, fontSize = 11.sp)
        Text("外圈 $scale 米", Modifier.align(Alignment.BottomEnd).padding(8.dp), color = TextSecondary, fontSize = 10.sp)
    }
    Slider(value = radius.toFloat(), onValueChange = { radius = (it / 10).roundToInt() * 10 },
        valueRange = 50f..1000f, steps = 94)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("50 米", color = TextSecondary, fontSize = 11.sp)
        Text("1000 米", color = TextSecondary, fontSize = 11.sp)
    }
    Text(when {
        gps.provider == "no_permission" -> "未授权定位，仅预览范围"
        !fresh -> "等待有效定位，可先调整半径"
        distance == null -> "中心为当前位置 · 定位精度约 ${gps.accuracyM.roundToInt()} 米"
        else -> "距原中心 ${distance.roundToInt()} 米 · " +
            (if (distance <= radius) "围栏内" else "围栏外") +
            (if (distance <= scale) " · 黄色点为当前位置" else " · 已超出图示")
    }, color = TextSecondary, fontSize = 12.sp)
    if (gps.provider == "no_permission") {
        TextButton(onClick = { permission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION)) }) { Text("授权定位") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(enabled = !useCurrent || fresh, onClick = {
            val ok = container.saveSceneFence(scene.sceneId, radius, useCurrent)
            if (ok) useCurrent = false
            Toast.makeText(context, if (ok) "已保存 $radius 米围栏" else "定位已失效，请重新定位", Toast.LENGTH_SHORT).show()
        }) { Text(if (useCurrent) "以当前位置保存" else "保存半径", fontSize = 12.sp) }
        if (existing != null) {
            TextButton(onClick = { container.clearSceneGeoFence(scene.sceneId) }) {
                Text("清除围栏", color = DangerRed, fontSize = 12.sp)
            }
        }
    }
    if (existing == null) Text("未设置场景围栏时，沿用各线路录制时的定位范围。", color = TextSecondary, fontSize = 11.sp)
}
