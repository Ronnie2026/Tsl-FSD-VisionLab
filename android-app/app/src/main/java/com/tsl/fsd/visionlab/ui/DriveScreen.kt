package com.tsl.fsd.visionlab.ui

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.SimScenario
import com.tsl.fsd.visionlab.engine.DecisionOutput
import com.tsl.fsd.visionlab.engine.IlluminationMetrics
import com.tsl.fsd.visionlab.engine.YoloDetection
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GatewayConfig
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.sensor.GpsSnapshot
import com.tsl.fsd.visionlab.sensor.IndoorScanSnapshot
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.WarnAmber
import com.tsl.fsd.visionlab.ui.theme.glassSurface
import java.util.concurrent.Executors

@Composable
fun DriveScreen(
    container: AppContainer,
    onNavigateToScenes: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current
    val config = LocalConfiguration.current
    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    val previewFraction = if (config.screenHeightDp < 620) 0.39f else 0.45f

    val detectionEnabled by container.detectionEnabled.collectAsState()
    val selectedLens by container.selectedLens.collectAsState()
    val decision by container.decision.collectAsState()
    val gps by container.gpsSnapshot.collectAsState()
    val gatewayCfg by container.gatewayConfig.collectAsState()
    val simScenario by container.simScenario.collectAsState()
    val simStep by container.simStepIndex.collectAsState()
    val orbReady by container.orbReady.collectAsState()
    val orbPacks by container.orbRoutePacks.collectAsState()
    val scenes by container.scenes.collectAsState()
    val lastMatchedPackLabel by container.lastMatchedPackLabel.collectAsState()
    val lastOrbStats by container.lastOrbStats.collectAsState()
    val indoorMode by container.indoorVisualTestMode.collectAsState()
    val indoorScan by container.indoorScanSnapshot.collectAsState()
    val matchedBeacon by container.matchedIndoorBeaconText.collectAsState()
    val illumination by container.illumination.collectAsState()
    val yoloDetections by container.yoloDetections.collectAsState()

    // 行车检测期间保持屏幕常亮
    DisposableEffect(view, detectionEnabled) {
        view.keepScreenOn = detectionEnabled
        onDispose {
            view.keepScreenOn = false
        }
    }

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
        if (hasLocationPerm) container.startAllSensors()
    }

    LaunchedEffect(hasLocationPerm) {
        if (hasLocationPerm) container.startAllSensors()
    }

    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var previewUseCase by remember { mutableStateOf<Preview?>(null) }
    var analysisUseCase by remember { mutableStateOf<ImageAnalysis?>(null) }
    val rotation = rememberCameraDisplayRotation()
    var showDebug by remember { mutableStateOf(false) }

    LaunchedEffect(selectedLens, cameraRef) {
        runCatching { cameraRef?.cameraControl?.setZoomRatio(selectedLens.zoomRatio) }
    }
    LaunchedEffect(rotation, previewUseCase, analysisUseCase) {
        previewUseCase?.targetRotation = rotation
        analysisUseCase?.targetRotation = rotation
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { cameraProviderRef?.unbindAll() }
            analysisExecutor.shutdown()
        }
    }

    val activeSceneCount = scenes.count { it.enabled }
    val boundDatasetCount = scenes.filter { it.enabled }.flatMap { it.datasetIds }.distinct().size

    // 使用 movableContentOf 保持横竖屏切换时 PreviewView 不销毁重建
    val cameraPreviewContent = remember {
        movableContentOf { modifier: Modifier ->
            Box(
                modifier = modifier
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.radialGradient(listOf(Color(0xFF263D5D), Color(0xFF131E30), Color(0xFF0E1726)))
                    )
                    .border(1.dp, Color(0x36B0CDFF), RoundedCornerShape(28.dp))
            ) {
                if (hasCameraPerm) {
                    AndroidView(
                        factory = { ctx ->
                            val previewView = PreviewView(ctx).apply {
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            }
                            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                            cameraProviderFuture.addListener({
                                runCatching {
                                    val cameraProvider = cameraProviderFuture.get()
                                    cameraProviderRef = cameraProvider
                                    val targetRotation = previewView.display?.rotation ?: android.view.Surface.ROTATION_0
                                    val preview = Preview.Builder().setTargetRotation(targetRotation).build().also {
                                        it.setSurfaceProvider(previewView.surfaceProvider)
                                    }
                                    val imageAnalysis = ImageAnalysis.Builder()
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .setTargetRotation(targetRotation)
                                        .setOutputImageRotationEnabled(true)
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
                                        imageAnalysis
                                    )
                                    cameraRef = cam
                                    previewUseCase = preview
                                    analysisUseCase = imageAnalysis
                                    runCatching { cam.cameraControl.setZoomRatio(selectedLens.zoomRatio) }
                                }.onFailure { err ->
                                    AppLogManager.e("DriveScreen", "CameraX 检测流绑定失败", err)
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
                        Box(
                            modifier = Modifier.size(64.dp).glassSurface(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Videocam, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(28.dp))
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("开启实时取景", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text("授权相机、定位与蓝牙", color = TextSecondary, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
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
                            Text("授权并开启")
                        }
                    }
                }

                if (cameraRef != null) {
                    Row(
                        modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                            .glassSurface(20.dp)
                            .padding(horizontal = 11.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(6.dp).background(AccentCyan, CircleShape))
                        Text("实时画面", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }

                // 大号通栏高对比度转向 HUD 横幅
                if (decision.command != CommandType.NONE) {
                    val (hudBg, hudBorder, cmdIcon) = when (decision.command) {
                        CommandType.LEFT_TURN -> Triple(Color(0xF0063834), AccentCyan, Icons.AutoMirrored.Filled.ArrowBack)
                        CommandType.RIGHT_TURN -> Triple(Color(0xF03A2906), WarnAmber, Icons.AutoMirrored.Filled.ArrowForward)
                        else -> Triple(Color(0xF00A2844), Color(0xFF4FB3FF), Icons.Default.ArrowUpward)
                    }
                    Surface(
                        color = hudBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(2.dp, hudBorder),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = cmdIcon,
                                contentDescription = decision.command.labelZh,
                                tint = hudBorder,
                                modifier = Modifier.size(38.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = decision.command.ttsText.ifEmpty { decision.command.labelZh },
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 24.sp
                                )
                                Text(
                                    text = "${decision.routeId} · ${decision.approach} · ${(decision.confidence * 100).toInt()}%",
                                    color = hudBorder,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val controls: @Composable () -> Unit = {
        DriveStatusAndControls(
            container = container,
            detectionEnabled = detectionEnabled,
            activeSceneCount = activeSceneCount,
            boundDatasetCount = boundDatasetCount,
            totalDatasets = orbPacks.size,
            gatewayCfg = gatewayCfg,
            selectedLens = selectedLens,
            indoorMode = indoorMode,
            decision = decision,
            lastMatchedPackLabel = lastMatchedPackLabel,
            lastOrbStats = lastOrbStats,
            illumination = illumination,
            yoloDetections = yoloDetections,
            orbReady = orbReady,
            gps = gps,
            indoorScan = indoorScan,
            matchedBeacon = matchedBeacon,
            simScenario = simScenario,
            simStep = simStep,
            showDebug = showDebug,
            onToggleDebug = { showDebug = !showDebug },
            onNavigateToScenes = onNavigateToScenes
        )
    }

    if (isLandscape) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            cameraPreviewContent(Modifier.weight(1.15f).fillMaxHeight())
            Column(
                modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DriveHeading(hasCameraPerm, cameraRef != null, detectionEnabled)
                controls()
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 5.dp, end = 16.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DriveHeading(hasCameraPerm, cameraRef != null, detectionEnabled)
            cameraPreviewContent(
                Modifier.fillMaxWidth().height((config.screenHeightDp * previewFraction).coerceIn(190f, 408f).dp)
            )
            controls()
        }
    }
}

@Composable
private fun DriveHeading(hasCameraPermission: Boolean, cameraReady: Boolean, detectionEnabled: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "路线检测",
            modifier = Modifier.weight(1f),
            color = TextPrimary,
            fontSize = 29.sp,
            fontWeight = FontWeight.SemiBold
        )
        val isRunning = cameraReady && detectionEnabled
        val tint = if (isRunning) AccentCyan else TextSecondary
        Row(
            modifier = Modifier.background(CardDark, CircleShape).padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(6.dp).background(tint, CircleShape))
            Text(
                text = when {
                    !hasCameraPermission -> "等待授权"
                    !cameraReady -> "等待相机"
                    detectionEnabled -> "检测中"
                    else -> "已暂停"
                },
                color = tint,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DriveStatusAndControls(
    container: AppContainer,
    detectionEnabled: Boolean,
    activeSceneCount: Int,
    boundDatasetCount: Int,
    totalDatasets: Int,
    gatewayCfg: GatewayConfig,
    selectedLens: LensType,
    indoorMode: Boolean,
    decision: DecisionOutput,
    lastMatchedPackLabel: String?,
    lastOrbStats: String,
    illumination: IlluminationMetrics,
    yoloDetections: List<YoloDetection>,
    orbReady: Boolean,
    gps: GpsSnapshot,
    indoorScan: IndoorScanSnapshot,
    matchedBeacon: String?,
    simScenario: SimScenario,
    simStep: Int,
    showDebug: Boolean,
    onToggleDebug: () -> Unit,
    onNavigateToScenes: () -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().glassSurface(24.dp).padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.Center
    ) {
        FilterChip(
            selected = selectedLens == LensType.LENS_1X,
            onClick = { container.setLens(LensType.LENS_1X) },
            shape = CircleShape,
            label = { Text("1×", maxLines = 1) }
        )
        FilterChip(
            selected = selectedLens == LensType.LENS_0_5X,
            onClick = { container.setLens(LensType.LENS_0_5X) },
            shape = CircleShape,
            label = { Text("0.5×", maxLines = 1) }
        )
        FilterChip(
            selected = indoorMode,
            onClick = { container.setIndoorVisualTestMode(!indoorMode) },
            shape = CircleShape,
            label = { Text("纯视觉", maxLines = 1) }
        )
        TextButton(
            onClick = { container.setDetectionEnabled(!detectionEnabled) },
            contentPadding = PaddingValues(horizontal = 8.dp)
        ) {
            Icon(
                imageVector = if (detectionEnabled) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(if (detectionEnabled) "暂停" else "开启", maxLines = 1)
        }
    }

    val dispatchStatus = when {
        !gatewayCfg.externalDispatchEnabled -> "语音验证"
        gatewayCfg.dryRun -> "互通 · 模拟"
        else -> "指令外发"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = if (boundDatasetCount == 0) "还没有可识别的路线样本" else decision.geoState.labelZh,
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (boundDatasetCount == 0) {
                    "$activeSceneCount 个启用场景 · $dispatchStatus"
                } else {
                    "$activeSceneCount 个启用场景 · $boundDatasetCount 个路线样本 · $dispatchStatus"
                },
                color = if (gatewayCfg.externalDispatchEnabled) WarnAmber else TextSecondary,
                fontSize = 12.sp
            )
        }
        if (boundDatasetCount == 0) {
            TextButton(onClick = onNavigateToScenes) {
                Text("去录制", fontSize = 12.sp)
            }
        }
    }

    Column {
        HorizontalDivider(color = BorderLine.copy(alpha = 0.65f))
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(onClick = onToggleDebug).padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("诊断与仿真", color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Icon(
                imageVector = if (showDebug) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (showDebug) "收起诊断" else "展开诊断",
                tint = TextSecondary
            )
        }
        AnimatedVisibility(visible = showDebug) {
            Column(
                modifier = Modifier.fillMaxWidth().background(CardDark, RoundedCornerShape(18.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "${decision.geoState.labelZh} · ${decision.suppressReason.ifEmpty { "检测中" }}",
                    color = TextPrimary,
                    fontSize = 13.sp
                )
                Text(
                    "${gatewayCfg.visionBackendMode.labelZh} · ${illumination.level.labelZh} (L=${"%.0f".format(illumination.meanLuma)})",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Text(
                    "ORB ${if (orbReady) "就绪" else "不可用"} · 共 $totalDatasets 个数据集 · ${lastMatchedPackLabel ?: "待匹配"}",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                if (yoloDetections.isNotEmpty()) {
                    Text(
                        "YOLO · ${yoloDetections.take(2).joinToString("/") { it.label }}",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Text(lastOrbStats, color = TextSecondary, fontSize = 12.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "跳过围栏直接纯视觉识别（室内桌面测试）",
                        color = TextPrimary,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = indoorMode,
                        onCheckedChange = { container.setIndoorVisualTestMode(it) }
                    )
                }
                Text(
                    text = "GPS: ${if (gps.isFresh()) "%.5f, %.5f (%.0fm)".format(gps.lat, gps.lon, gps.accuracyM) else "失锁或超期"} | 信标: Wi-Fi ${indoorScan.wifiList.size} · BLE ${indoorScan.bleList.size} (${matchedBeacon ?: "未命中"})",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
                Text("离线状态机仿真步进：", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SimScenario.values().forEach { sc ->
                        FilterChip(
                            selected = simScenario == sc,
                            onClick = { container.selectSimScenario(sc) },
                            label = { Text(sc.label.substringBefore(" ·"), fontSize = 11.sp, maxLines = 1, softWrap = false) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        onClick = { container.stepSimulation() }
                    ) {
                        Text("前进一步 ($simStep)", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        onClick = { container.resetSimulation() }
                    ) {
                        Text("重置", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
