package com.tsl.fsd.visionlab.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.SimScenario
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.AccentGreenBg
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.DangerRed
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.WarnAmber
import com.tsl.fsd.visionlab.ui.theme.WarnAmberBg
import java.util.concurrent.Executors

@Composable
fun DriveScreen(container: AppContainer) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val selectedLens by container.selectedLens.collectAsState()
    val decision by container.decision.collectAsState()
    val isRecording by container.isRecording.collectAsState()
    val gps by container.gpsSnapshot.collectAsState()
    val gatewayCfg by container.gatewayConfig.collectAsState()
    val simScenario by container.simScenario.collectAsState()
    val simStep by container.simStepIndex.collectAsState()
    val orbReady by container.orbReady.collectAsState()
    val orbPacks by container.orbRoutePacks.collectAsState()
    val lastMatchedPackLabel by container.lastMatchedPackLabel.collectAsState()
    val lastOrbStats by container.lastOrbStats.collectAsState()
    val indoorMode by container.indoorVisualTestMode.collectAsState()
    val indoorScan by container.indoorScanSnapshot.collectAsState()
    val matchedBeacon by container.matchedIndoorBeaconText.collectAsState()

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasLocationPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasCameraPerm = grants[Manifest.permission.CAMERA] == true || hasCameraPerm
        hasLocationPerm = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            hasLocationPerm
        if (hasLocationPerm) {
            container.startAllSensors()
        }
    }

    LaunchedEffect(hasLocationPerm) {
        if (hasLocationPerm) {
            container.startAllSensors()
        }
    }

    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var videoCaptureRef by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var simExpanded by remember { mutableStateOf(true) }

    LaunchedEffect(selectedLens, cameraRef) {
        runCatching { cameraRef?.cameraControl?.setZoomRatio(selectedLens.zoomRatio) }
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) {
        onDispose {
            activeRecording?.stop()
            analysisExecutor.shutdown()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 顶部状态栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Phase 1 · 视觉路线辅助", color = AccentCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("只读提示 · 认不准不播", color = TextSecondary, fontSize = 12.sp)
            }
            Surface(
                color = if (gatewayCfg.externalDispatchEnabled && !gatewayCfg.dryRun) AccentGreenBg else WarnAmberBg,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(
                    1.dp,
                    if (gatewayCfg.externalDispatchEnabled && !gatewayCfg.dryRun) AccentCyan else WarnAmber
                )
            ) {
                val badgeText = when {
                    !gatewayCfg.externalDispatchEnabled -> "语音验证阶段"
                    gatewayCfg.dryRun -> "互通·DRY-RUN"
                    else -> "指令互通已开启"
                }
                Text(
                    text = badgeText,
                    color = if (gatewayCfg.externalDispatchEnabled && !gatewayCfg.dryRun) AccentCyan else WarnAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // CameraX 实时取帧预览 + HUD 叠层
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp)
                .background(Color(0xFF0A1017), RoundedCornerShape(12.dp))
        ) {
            if (hasCameraPerm) {
                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        cameraProviderFuture.addListener({
                            runCatching {
                                val cameraProvider = cameraProviderFuture.get()
                                val preview = Preview.Builder().build().also {
                                    it.setSurfaceProvider(previewView.surfaceProvider)
                                }
                                val recorder = Recorder.Builder()
                                    .setQualitySelector(QualitySelector.from(Quality.HD))
                                    .build()
                                val videoCapture = VideoCapture.withOutput(recorder)
                                videoCaptureRef = videoCapture

                                val imageAnalysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                var lastAnalyzeMs = 0L
                                imageAnalysis.setAnalyzer(analysisExecutor) { image ->
                                    val now = System.currentTimeMillis()
                                    if (now - lastAnalyzeMs >= 180L) {
                                        lastAnalyzeMs = now
                                        val yPlane = image.planes[0]
                                        container.onCameraYPlaneFrame(
                                            yPlane.buffer,
                                            image.width,
                                            image.height,
                                            yPlane.rowStride
                                        )
                                    }
                                    image.close()
                                }

                                cameraProvider.unbindAll()
                                val cam = cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    imageAnalysis,
                                    videoCapture
                                )
                                cameraRef = cam
                                runCatching { cam.cameraControl.setZoomRatio(selectedLens.zoomRatio) }
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.Videocam, contentDescription = null, tint = AccentCyan)
                    Spacer(Modifier.height(6.dp))
                    Text("需要相机与定位权限以启用实时录制和地理围栏", color = TextSecondary, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = {
                        val perms = mutableListOf(
                            Manifest.permission.CAMERA,
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            perms += Manifest.permission.BLUETOOTH_SCAN
                            perms += Manifest.permission.BLUETOOTH_CONNECT
                        }
                        permLauncher.launch(perms.toTypedArray())
                    }) {
                        Text("授权相机与定位/蓝牙")
                    }
                }
            }

            // 左上角 HUD 胶囊
            Surface(
                color = Color(0xCC101922),
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, BorderLine),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
            ) {
                Text(
                    text = "${selectedLens.wireName} · ${decision.geoState.labelZh} · ${"%.1f".format(decision.latencyMs)}ms",
                    color = TextPrimary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            // 触发提示大箭头浮层
            if (decision.command != CommandType.NONE) {
                Surface(
                    color = Color(0xEE072E2A),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.5.dp, AccentCyan),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val icon = when (decision.command) {
                            CommandType.LEFT_TURN -> Icons.AutoMirrored.Filled.ArrowBack
                            CommandType.RIGHT_TURN -> Icons.AutoMirrored.Filled.ArrowForward
                            else -> Icons.Default.ArrowUpward
                        }
                        Icon(icon, contentDescription = decision.command.labelZh, tint = AccentCyan)
                        Column {
                            Text(
                                text = decision.command.ttsText.ifEmpty { decision.command.labelZh },
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                            Text(
                                text = "置信 ${(decision.confidence * 100).toInt()}% · 提前 ${decision.leadTimeMs}ms",
                                color = AccentCyan,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        // 双镜头样本隔离切换 + 录制按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = selectedLens == LensType.LENS_1X,
                onClick = { container.setLens(LensType.LENS_1X) },
                label = { Text("1× 已验样本") }
            )
            FilterChip(
                selected = selectedLens == LensType.LENS_0_5X,
                onClick = { container.setLens(LensType.LENS_0_5X) },
                label = { Text("0.5× 未验样本") }
            )
            Spacer(Modifier.weight(1f))
            Button(
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRecording) DangerRed else AccentCyan,
                    contentColor = Color(0xFF071B17)
                ),
                onClick = {
                    if (!hasCameraPerm) {
                        permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION))
                        return@Button
                    }
                    if (!isRecording) {
                        val sessionDir = container.startRecordingSession()
                        val vc = videoCaptureRef
                        if (vc != null) {
                            val outFile = container.recorder.getVideoOutputFile(sessionDir)
                            val opts = FileOutputOptions.Builder(outFile).build()
                            activeRecording = vc.output
                                .prepareRecording(context, opts)
                                .start(ContextCompat.getMainExecutor(context)) { ev ->
                                    if (ev is VideoRecordEvent.Finalize && ev.hasError()) {
                                        Toast.makeText(context, "录制保存异常: ${ev.error}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                        }
                        Toast.makeText(context, "开始录制会话: ${sessionDir.name}", Toast.LENGTH_SHORT).show()
                    } else {
                        activeRecording?.stop()
                        activeRecording = null
                        container.stopRecordingSession()
                        Toast.makeText(context, "录制已结束，可前往「标注」页打标", Toast.LENGTH_SHORT).show()
                    }
                }
            ) {
                Icon(
                    imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                    contentDescription = null
                )
                Spacer(Modifier.width(4.dp))
                Text(if (isRecording) "停止录制" else "录制路线")
            }
        }

        // 状态机实时读数卡片
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val active = decision.command != CommandType.NONE
                Text(
                    text = if (active) "判定允许触发 · ${decision.command.labelZh}" else "当前静默 · ${decision.suppressReason.ifEmpty { "等待匹配" }}",
                    color = if (active) AccentCyan else WarnAmber,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp
                )
                Text(
                    text = "GPS: ${if (gps.valid) "%.5f, %.5f (±%.0fm)".format(gps.lat, gps.lon, gps.accuracyM) else "不可用 (${gps.provider})"}",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Text(
                    text = "室内信标: Wi-Fi ${indoorScan.wifiList.size} · BLE ${indoorScan.bleList.size} · ${matchedBeacon ?: indoorScan.status}",
                    color = if (matchedBeacon != null) AccentCyan else TextSecondary,
                    fontSize = 11.sp
                )
                Text(
                    text = "路线: ${decision.routeId} (${decision.routeVersion}) · 地标: ${decision.landmarkId ?: "-"} · 连续帧: ${decision.matchedFrames}",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                val enabledCount = orbPacks.count { it.enabled && it.lens == selectedLens }
                Text(
                    text = "引擎(${if (orbReady) "OpenCV 4.9" else "未就绪"}) · 已启用来向包: $enabledCount · ${lastMatchedPackLabel ?: "-"}",
                    color = AccentCyan,
                    fontSize = 11.sp
                )
                Text(
                    text = lastOrbStats,
                    color = TextPrimary,
                    fontSize = 11.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("室内纯视觉调试模式（跳过 GPS 围栏）", color = TextSecondary, fontSize = 12.sp)
                    Switch(
                        checked = indoorMode,
                        onCheckedChange = { container.setIndoorVisualTestMode(it) }
                    )
                }
            }
        }

        // 无外场时的一键场景仿真步进器（复现原型 5 大工况并真实触发 TTS/Webhook/ESP32）
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("室内外场仿真步进器（联调语音与外部接口）", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    OutlinedButton(onClick = { simExpanded = !simExpanded }) {
                        Text(if (simExpanded) "收起" else "展开", fontSize = 12.sp)
                    }
                }
                if (simExpanded) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SimScenario.values().take(3).forEach { sc ->
                            FilterChip(
                                selected = simScenario == sc,
                                onClick = { container.selectSimScenario(sc) },
                                label = { Text(sc.label.substringBefore(" ·"), fontSize = 11.sp) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SimScenario.values().drop(3).forEach { sc ->
                            FilterChip(
                                selected = simScenario == sc,
                                onClick = { container.selectSimScenario(sc) },
                                label = { Text(sc.label.substringBefore(" ·"), fontSize = 11.sp) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { container.stepSimulation() }) {
                            Text("前进一步 (当前步 $simStep)")
                        }
                        OutlinedButton(onClick = { container.resetSimulation() }) {
                            Text("重置仿真")
                        }
                    }
                }
            }
        }
    }
}
