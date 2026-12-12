package com.tsl.fsd.visionlab.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.camera.LensBinding
import com.tsl.fsd.visionlab.camera.LensCameraResolver
import com.tsl.fsd.visionlab.engine.YoloDetection
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.recorder.DatasetCapture
import com.tsl.fsd.visionlab.camera.CameraCalibration
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

@androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
@Composable
internal fun RouteRecorder(
    container: AppContainer,
    title: String,
    newOutputFile: () -> File,
    onDismiss: () -> Unit,
    onRecorded: (File) -> Unit
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val rotation = rememberCameraDisplayRotation()
    val rotationForBinding by rememberUpdatedState(rotation)
    val executor = remember(context) { ContextCompat.getMainExecutor(context) }
    fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    var cameraAllowed by remember { mutableStateOf(granted(Manifest.permission.CAMERA)) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cameraAllowed = it }
    var advanced by remember { mutableStateOf(false) }
    var gps by remember { mutableStateOf(false) }
    var wifi by remember { mutableStateOf(true) }
    var ble by remember { mutableStateOf(true) }
    var audio by remember { mutableStateOf(false) }
    var permissionMessage by remember { mutableStateOf<String?>(null) }
    var requestedPermissions by remember { mutableStateOf(emptySet<String>()) }
    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionMessage = if (it.values.any { allowed -> !allowed }) "部分权限未授予，对应数据可能无法采集。" else null
    }
    val locationPermissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    val blePermissions = if (Build.VERSION.SDK_INT >= 31)
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT) else locationPermissions
    fun request(permissions: Array<String>) {
        requestedPermissions = requestedPermissions + permissions
        askPermissions.launch(permissions)
    }

    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var cameraPreview by remember { mutableStateOf<Preview?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    val expectedCamera = remember { container.lastBoundCamera }
    val requestedLens = remember { container.selectedLens.value }
    var readyLens by remember { mutableStateOf<CameraCalibration?>(null) }
    var view by remember { mutableStateOf<PreviewView?>(null) }
    var active by remember { mutableStateOf(true) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var session by remember { mutableStateOf<DatasetCapture?>(null) }
    var finishing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var startedAt by remember { mutableLongStateOf(0L) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var showTargets by remember { mutableStateOf(false) }
    var targets by remember { mutableStateOf(emptyList<YoloDetection>()) }
    val busy = recording != null || finishing

    DisposableEffect(Unit) {
        onDispose {
            active = false
            session?.abort()
            recording?.close()
            cameraPreview?.let { provider?.unbind(it) }
            videoCapture?.let { provider?.unbind(it) }
        }
    }
    LaunchedEffect(rotation, cameraPreview, videoCapture) {
        cameraPreview?.targetRotation = rotation
        videoCapture?.targetRotation = rotation
    }
    LaunchedEffect(busy) {
        while (busy && isActive) {
            elapsed = (SystemClock.elapsedRealtime() - startedAt) / 1_000
            delay(250)
        }
    }
    LaunchedEffect(showTargets, view) {
        targets = emptyList()
        while (showTargets && isActive) {
            view?.bitmap?.let { bitmap ->
                targets = withContext(routeTargetDispatcher) {
                    try { detectRouteTargets(bitmap, container.onnxVisualEngine) }
                    finally { bitmap.recycle() }
                }
            }
            delay(440)
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(Modifier.fillMaxSize().background(com.tsl.fsd.visionlab.ui.theme.VideoPanel).safeDrawingPadding().padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = !busy, onClick = onDismiss) { Text("返回") }
                Text(title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground)
                Text(readyLens?.let { "采集 ${it.lens.wireName.replace('x', '×')}" } ?: "镜头未就绪")
                TextButton(onClick = { showTargets = !showTargets }) {
                    Text(if (showTargets) "目标检测开" else "目标检测")
                }
                TextButton(enabled = !busy, onClick = { advanced = true }) { Text("高级") }
            }
            Box(
                Modifier.weight(1f).fillMaxWidth().clipToBounds().background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (cameraAllowed) {
                    AndroidView(factory = { ctx ->
                        PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = PreviewView.ScaleType.FIT_CENTER
                            setBackgroundColor(android.graphics.Color.BLACK)
                            clipToOutline = true
                            view = this
                            val future = ProcessCameraProvider.getInstance(ctx)
                            future.addListener({
                                if (!active) return@addListener
                                runCatching {
                                    val cameraProvider = future.get()
                                    val binding = LensCameraResolver.resolve(ctx, cameraProvider, requestedLens)
                                    check(binding.effectiveLens == requestedLens)
                                    val recorder = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD)).build()
                                    fun bind(b: LensBinding): Camera {
                                        val previewBuilder = Preview.Builder().setTargetRotation(rotationForBinding)
                                        val captureBuilder = VideoCapture.Builder(recorder).setTargetRotation(rotationForBinding)
                                        b.physicalCameraId?.let {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                                Camera2Interop.Extender(previewBuilder).setPhysicalCameraId(it)
                                                Camera2Interop.Extender(captureBuilder).setPhysicalCameraId(it)
                                            }
                                        }
                                        val preview = previewBuilder.build().also { it.setSurfaceProvider(surfaceProvider) }
                                        val capture = captureBuilder.build()
                                        val cam = cameraProvider.bindToLifecycle(owner, b.selector, preview, capture)
                                        cameraPreview = preview
                                        videoCapture = capture
                                        val zoom = cam.cameraControl.setZoomRatio(b.zoomRatio)
                                        zoom.addListener(zoomReady@{
                                            if (!active || videoCapture !== capture) return@zoomReady
                                            val actual = runCatching {
                                                zoom.get()
                                                LensCameraResolver.calibration(cam.cameraInfo, b)
                                            }.getOrNull()
                                            if (actual != null && (expectedCamera == null || expectedCamera == actual)) {
                                                readyLens = actual
                                            } else {
                                                error = "与识别镜头不一致，请返回识别页重新选择镜头。"
                                            }
                                        }, executor)
                                        return cam
                                    }
                                    bind(binding)
                                    provider = cameraProvider
                                }.onFailure {
                                    AppLogManager.e("RouteRecorder", "采集镜头绑定失败", it)
                                    error = "无法打开指定镜头，请返回识别页重新选择镜头。"
                                }
                            }, executor)
                        }
                    }, modifier = Modifier.fillMaxSize())
                    if (showTargets) RouteTargetOverlay(targets, Modifier.matchParentSize())
                } else {
                    Button(onClick = { askCamera.launch(Manifest.permission.CAMERA) }) { Text("授权相机") }
                }
                if (busy) {
                    Surface(color = Color(0xFFAA243B), modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                        Text("%02d:%02d".format(elapsed / 60, elapsed % 60), modifier = Modifier.padding(8.dp), color = Color.White)
                    }
                }
            }

            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(error.orEmpty(), modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                Button(enabled = videoCapture != null && readyLens != null && !finishing, onClick = startOrStop@{
                    recording?.let {
                        finishing = true
                        session?.stopSampling()
                        it.stop()
                        return@startOrStop
                    }
                    val missingSensors = buildSet {
                        if ((gps || wifi) && !granted(Manifest.permission.ACCESS_FINE_LOCATION)) addAll(locationPermissions)
                        if (ble && blePermissions.any { !granted(it) }) addAll(blePermissions)
                    }
                    if (missingSensors.any { it !in requestedPermissions }) {
                        request(missingSensors.toTypedArray())
                        error = "授权后点「开始录制」，也可在高级里关闭对应采集。"
                        return@startOrStop
                    }
                    if (audio && !granted(Manifest.permission.RECORD_AUDIO)) {
                        request(arrayOf(Manifest.permission.RECORD_AUDIO))
                        error = "请授权录制原声，或在高级里关闭原声。"
                        return@startOrStop
                    }
                    val capture = videoCapture ?: return@startOrStop
                    error = null
                    runCatching {
                        val output = newOutputFile()
                        val sensors = DatasetCapture(
                            context, output, SystemClock.elapsedRealtimeNanos(),
                            if (audio) "original_audio" else "silent", wifi, ble, gps, checkNotNull(readyLens)
                        )
                        session = sensors
                        val pending = capture.output.prepareRecording(context, FileOutputOptions.Builder(output).build())
                        if (audio) pending.withAudioEnabled()
                        startedAt = SystemClock.elapsedRealtime()
                        elapsed = 0L
                        recording = pending.start(executor) { event ->
                            if (!active) return@start
                            val now = SystemClock.elapsedRealtimeNanos()
                            val duration = event.recordingStats.recordedDurationNanos
                            when (event) {
                                is VideoRecordEvent.Start -> sensors.recordStart(now)
                                is VideoRecordEvent.Status -> sensors.recordProgress(now, duration)
                                is VideoRecordEvent.Finalize -> {
                                    finishing = true
                                    recording = null
                                    sensors.stopSampling(now)
                                    if (event.hasError() || (audio && !event.recordingStats.audioStats.hasAudio())) {
                                        sensors.abort()
                                        session = null
                                        finishing = false
                                        error = "录制未完成，请检查相机或麦克风后重试。"
                                    } else {
                                        sensors.finish(duration) { saved ->
                                            if (!active) return@finish
                                            session = null
                                            finishing = false
                                            if (!saved) android.widget.Toast.makeText(context, "画面已录制，采集数据保存失败", android.widget.Toast.LENGTH_LONG).show()
                                            onRecorded(output)
                                        }
                                    }
                                }
                            }
                        }
                    }.onFailure {
                        session?.abort()
                        session = null
                        error = "无法开始录制，请重试。"
                    }
                }) {
                    Text(when {
                        finishing -> "正在保存"
                        busy -> "结束录制"
                        else -> "开始录制"
                    })
                }
            }
        }
    }

    if (advanced) {
        AlertDialog(
            onDismissRequest = { advanced = false },
            title = { Text("录制高级选项") },
            text = {
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    CaptureOption("GPS 位置", gps) {
                        gps = it
                        if (it && !granted(Manifest.permission.ACCESS_FINE_LOCATION)) request(locationPermissions)
                    }
                    CaptureOption("Wi-Fi 信号", wifi) {
                        wifi = it
                        if (it && !granted(Manifest.permission.ACCESS_FINE_LOCATION)) request(locationPermissions)
                    }
                    CaptureOption("蓝牙信号", ble) {
                        ble = it
                        if (it && blePermissions.any { p -> !granted(p) }) request(blePermissions)
                    }
                    CaptureOption("录制原声", audio) {
                        audio = it
                        if (it && !granted(Manifest.permission.RECORD_AUDIO)) request(arrayOf(Manifest.permission.RECORD_AUDIO))
                    }
                    permissionMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { advanced = false }) { Text("完成") } }
        )
    }
}

@Composable
private fun CaptureOption(label: String, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = enabled, onCheckedChange = onChange)
    }
}
