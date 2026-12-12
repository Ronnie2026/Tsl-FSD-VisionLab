package com.tsl.fsd.visionlab.ui

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Paint
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.camera.LensBinding
import com.tsl.fsd.visionlab.camera.CameraCalibration
import com.tsl.fsd.visionlab.camera.LensCameraResolver
import com.tsl.fsd.visionlab.engine.DecisionOutput
import com.tsl.fsd.visionlab.engine.IlluminationMetrics
import com.tsl.fsd.visionlab.engine.VisualHit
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
import com.tsl.fsd.visionlab.recorder.plans
import com.tsl.fsd.visionlab.ui.theme.HudAmber
import com.tsl.fsd.visionlab.ui.theme.HudBlue
import com.tsl.fsd.visionlab.ui.theme.Moonlight
import com.tsl.fsd.visionlab.ui.theme.glassSurface
import java.util.concurrent.Executors

@androidx.annotation.OptIn(markerClass = [ExperimentalCamera2Interop::class])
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

    val detectionEnabled by container.detectionEnabled.collectAsState()
    val selectedLens by container.selectedLens.collectAsState()
    val decision by container.decision.collectAsState()
    val gps by container.gpsSnapshot.collectAsState()
    val gatewayCfg by container.gatewayConfig.collectAsState()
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
    val visualHit by container.visualHit.collectAsState()
    val observeBoxes by container.observationEnabled.collectAsState()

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
    }

    var foreground by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            foreground = lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(hasLocationPerm, detectionEnabled, foreground, indoorMode, gatewayCfg.assistWifi, gatewayCfg.assistBle) {
        if (hasLocationPerm && detectionEnabled && foreground && !indoorMode) container.startRecognitionSensors()
        onDispose { container.stopSensors() }
    }

    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var previewUseCase by remember { mutableStateOf<Preview?>(null) }
    var analysisUseCase by remember { mutableStateOf<ImageAnalysis?>(null) }
    var lensStatus by remember { mutableStateOf("") }
    val rotation = rememberCameraDisplayRotation()
    var showDebug by remember { mutableStateOf(false) }
    var wideAvailable by remember { mutableStateOf(false) }
    var wideLabel by remember { mutableStateOf("超广角") }
    var analysisFrame by remember { mutableStateOf(0 to 0) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    fun bindLens(provider: ProcessCameraProvider, previewView: PreviewView, lens: LensType) {
        fun doBind(binding: LensBinding) {
            container.bindRecognitionCamera(null)
            analysisUseCase = null
            val targetRotation = previewView.display?.rotation ?: android.view.Surface.ROTATION_0
            val previewBuilder = Preview.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .setTargetRotation(targetRotation)
            val analysisBuilder = ImageAnalysis.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setTargetRotation(targetRotation)
                .setOutputImageRotationEnabled(true)
            binding.physicalCameraId?.let {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    Camera2Interop.Extender(previewBuilder).setPhysicalCameraId(it)
                    Camera2Interop.Extender(analysisBuilder).setPhysicalCameraId(it)
                }
            }
            val preview = previewBuilder.build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val imageAnalysis = analysisBuilder.build()
            val ready = java.util.concurrent.atomic.AtomicReference<CameraCalibration?>(null)
            var lastAnalyzeMs = 0L
            imageAnalysis.setAnalyzer(analysisExecutor) { image ->
                try {
                val now = android.os.SystemClock.elapsedRealtime()
                val calibration = ready.get()
                if (calibration != null && now - lastAnalyzeMs >= container.frameIntervalMs) {
                    lastAnalyzeMs = now
                    analysisFrame = image.width to image.height
                    val yPlane = image.planes[0]
                    container.onCameraYPlaneFrame(
                        yPlane.buffer,
                        image.width,
                        image.height,
                        yPlane.rowStride,
                        calibration
                    )
                }
                } finally { image.close() }
            }
            provider.unbindAll()
            val cam = provider.bindToLifecycle(lifecycleOwner, binding.selector, preview, imageAnalysis)
            cameraRef = cam
            previewUseCase = preview
            analysisUseCase = imageAnalysis
            lensStatus = "正在切换镜头"
            val zoom = cam.cameraControl.setZoomRatio(binding.zoomRatio)
            zoom.addListener({
                if (analysisUseCase !== imageAnalysis) return@addListener
                val calibration = runCatching {
                    zoom.get()
                    LensCameraResolver.calibration(cam.cameraInfo, binding)
                }.getOrNull()
                if (calibration == null) {
                    if (binding.effectiveLens == LensType.LENS_0_5X) {
                        runCatching { doBind(LensBinding(CameraSelector.DEFAULT_BACK_CAMERA, null, 1f, "0.5× 启动失败，保持 1×")) }
                            .onFailure { lensStatus = "相机启动失败" }
                    } else lensStatus = "主摄启动失败"
                    return@addListener
                }
                container.bindRecognitionCamera(calibration)
                lensStatus = binding.statusText
                ready.set(calibration)
                AppLogManager.i("DriveScreen", "镜头 ${binding.statusText} · 识别 ${binding.effectiveLens.wireName}")
            }, ContextCompat.getMainExecutor(context))
        }
        val binding = LensCameraResolver.resolve(context, provider, lens)
        runCatching { doBind(binding) }.onFailure { err ->
            AppLogManager.e("DriveScreen", "镜头绑定失败 lens=${lens.wireName}", err)
            if (lens == LensType.LENS_0_5X) {
                runCatching {
                    doBind(LensBinding(CameraSelector.DEFAULT_BACK_CAMERA, null, 1f, "0.5× 启动失败，保持 1×"))
                }.onFailure {
                    lensStatus = "相机启动失败"
                    AppLogManager.e("DriveScreen", "CameraX 检测流绑定失败", it)
                }
            } else {
                lensStatus = "相机启动失败"
            }
        }
    }

    LaunchedEffect(cameraProviderRef, previewViewRef, detectionEnabled, foreground) {
        val provider = cameraProviderRef ?: return@LaunchedEffect
        val previewView = previewViewRef ?: return@LaunchedEffect
        if (!detectionEnabled || !foreground) {
            analysisUseCase = null
            container.bindRecognitionCamera(null)
            provider.unbindAll()
            cameraRef = null
            lensStatus = "已暂停"
            return@LaunchedEffect
        }
        val wide = LensCameraResolver.resolve(context, provider, LensType.LENS_0_5X)
        wideAvailable = wide.effectiveLens == LensType.LENS_0_5X
        wideLabel = if (wide.zoomRatio < 1f) "${wide.zoomRatio}×" else "超广角"
        if (!wideAvailable) container.confirmLegacyMainCamera()
        bindLens(provider, previewView, selectedLens)
    }

    fun requestLens(lens: LensType) {
        if (!detectionEnabled || !foreground || lens == selectedLens) return
        val provider = cameraProviderRef ?: return
        bindLens(provider, previewViewRef ?: return, lens)
    }
    LaunchedEffect(rotation, previewUseCase, analysisUseCase) {
        previewUseCase?.targetRotation = rotation
        analysisUseCase?.targetRotation = rotation
    }

    DisposableEffect(Unit) {
        onDispose {
            analysisUseCase = null
            container.bindRecognitionCamera(null)
            runCatching { cameraProviderRef?.unbindAll() }
            analysisExecutor.shutdown()
        }
    }

    val activeSceneCount = scenes.count { it.enabled }
    val boundDatasetCount = remember(scenes, orbPacks) {
        val byId = orbPacks.associateBy { it.packId }
        scenes.filter { it.enabled }.sumOf { it.plans(byId).size }
    }
    val matchedScene = if (decision.landmarkId != null && decision.suppressReason != "approach_mismatch")
        scenes.firstOrNull { it.sceneId == decision.sceneId } else null

    // 使用 movableContentOf 保持横竖屏切换时 PreviewView 不销毁重建
    val cameraPreviewContent = remember {
        movableContentOf { modifier: Modifier ->
            Box(
                modifier = modifier
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.radialGradient(if (Moonlight) listOf(Color.White, Color(0xFFE1EBF9)) else listOf(Color(0xFF263D5D), Color(0xFF131E30), Color(0xFF0E1726)))
                    )
                    .border(1.dp, Color(0x36B0CDFF), RoundedCornerShape(28.dp))
            ) {
                if (hasCameraPerm) {
                    AndroidView(
                        factory = { ctx ->
                            val previewView = PreviewView(ctx).apply {
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                scaleType = PreviewView.ScaleType.FIT_CENTER
                                setBackgroundColor(android.graphics.Color.BLACK)
                            }
                            previewViewRef = previewView
                            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                            cameraProviderFuture.addListener({
                                runCatching { cameraProviderRef = cameraProviderFuture.get() }
                                    .onFailure { err -> AppLogManager.e("DriveScreen", "CameraX 初始化失败", err) }
                            }, ContextCompat.getMainExecutor(ctx))
                            previewView
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    if (observeBoxes && detectionEnabled && cameraRef != null) {
                        DetectionOverlay(
                            detections = yoloDetections,
                            hit = visualHit,
                            frameWidth = analysisFrame.first,
                            frameHeight = analysisFrame.second,
                            modifier = Modifier.matchParentSize()
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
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
                        Text(if (gatewayCfg.assistBle) "授权相机、定位与蓝牙" else "授权相机与定位", color = TextSecondary, fontSize = 13.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = {
                            val perms = mutableListOf(
                                Manifest.permission.CAMERA,
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                            if (gatewayCfg.assistBle && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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
                    val pulse = if (detectionEnabled) {
                        rememberInfiniteTransition(label = "Detection pulse").animateFloat(
                            initialValue = 1f,
                            targetValue = 0.25f,
                            animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse),
                            label = "Detection dot opacity"
                        )
                    } else {
                        null
                    }
                    val dotColor = if (detectionEnabled) Color(0xFFFF4545) else Color(0xFF9DA3AC)
                    val status = if (detectionEnabled) "视觉识别已开启" else "视觉识别已暂停"
                    Box(
                        Modifier.align(Alignment.TopStart)
                            .padding(14.dp)
                            .size(10.dp)
                            .drawBehind { drawCircle(dotColor, alpha = pulse?.value ?: 1f) }
                            .semantics { contentDescription = status }
                    )
                }

                // 状态信息以半透明小字贴在画面左上，不另占画面外的空间
                if (hasCameraPerm) {
                    val dispatchStatus = when {
                        !gatewayCfg.externalDispatchEnabled -> "语音验证"
                        gatewayCfg.dryRun -> "互通·模拟"
                        else -> "指令外发"
                    }
                    Column(
                        modifier = Modifier.align(Alignment.TopStart)
                            .padding(start = 10.dp, top = 26.dp)
                            .background(Color(0x66000000), RoundedCornerShape(10.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = when {
                                !detectionEnabled -> "已暂停"
                                boundDatasetCount == 0 -> "请先录制路线"
                                matchedScene != null -> "已识别 · ${matchedScene.name}"
                                decision.command != CommandType.NONE -> "路线已确认"
                                decision.suppressReason == "gps_lost_unverified" && !gatewayCfg.assistWifi && !gatewayCfg.assistBle -> "等待 GPS 定位"
                                else -> recognitionStatus(decision.suppressReason)
                            },
                            color = Color(0xE6FFFFFF),
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (indoorMode) "纯视觉测试 · 已跳过围栏"
                                else "$activeSceneCount 场景 · $boundDatasetCount 条线路 · $dispatchStatus",
                            color = Color(0xB3FFFFFF),
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (boundDatasetCount == 0) {
                            TextButton(
                                onClick = onNavigateToScenes,
                                modifier = Modifier.height(20.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp)
                            ) {
                                Text("去录制", fontSize = 10.sp, color = HudBlue)
                            }
                        }
                    }
                }

                // 镜头倍率与检测开关悬浮在取景区右上角，把下方空间留给视频
                if (hasCameraPerm) {
                    Column(
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier.glassSurface(16.dp).padding(horizontal = 4.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            if (wideAvailable && detectionEnabled) {
                            QuickChip(
                                selected = selectedLens == LensType.LENS_1X,
                                onClick = { requestLens(LensType.LENS_1X) }
                            ) { Text("1×", fontSize = 10.sp, maxLines = 1, color = if (selectedLens == LensType.LENS_1X) TextPrimary else TextSecondary) }
                            QuickChip(
                                selected = selectedLens == LensType.LENS_0_5X,
                                onClick = { requestLens(LensType.LENS_0_5X) }
                            ) { Text(wideLabel, fontSize = 10.sp, maxLines = 1, color = if (selectedLens == LensType.LENS_0_5X) TextPrimary else TextSecondary) }
                            }
                            QuickChip(
                                selected = showDebug,
                                onClick = { showDebug = !showDebug }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.BugReport,
                                    contentDescription = if (showDebug) "关闭调试" else "开启调试",
                                    tint = if (showDebug) TextPrimary else TextSecondary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .height(24.dp)
                                    .clip(CircleShape)
                                    .clickable { container.setDetectionEnabled(!detectionEnabled) }
                                    .padding(horizontal = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (detectionEnabled) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (detectionEnabled) "暂停识别" else "开启识别",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        if (lensStatus.isNotEmpty()) {
                            Text(lensStatus, color = Color.White, fontSize = 10.sp, maxLines = 1,
                                modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                        val hit = visualHit
                        if (observeBoxes && hit?.landmarkId != null) {
                            Text(
                                text = if (hit.region != null) {
                                    "命中 ${hit.landmarkId} · ${hit.matchedBy} ${(hit.confidence * 100).toInt()}%"
                                } else {
                                    "命中 ${hit.landmarkId} · ${hit.matchedBy}（全局相似度，无局部框）"
                                },
                                color = HudAmber,
                                fontSize = 10.sp,
                                maxLines = 2,
                                textAlign = TextAlign.End
                            )
                        }
                    }
                }

                // 大号通栏高对比度转向 HUD 横幅
                if (decision.command != CommandType.NONE) {
                    val (hudBg, hudBorder, cmdIcon) = when (decision.command) {
                        CommandType.LEFT_TURN -> Triple(Color(0xF0063834), HudBlue, Icons.AutoMirrored.Filled.ArrowBack)
                        CommandType.RIGHT_TURN -> Triple(Color(0xF03A2906), HudAmber, Icons.AutoMirrored.Filled.ArrowForward)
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

    val debugPanel: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { container.setObservationEnabled(!observeBoxes) }) {
                Text(if (observeBoxes) "隐藏框" else "显示框")
            }
            TextButton(onClick = { container.setIndoorVisualTestMode(!indoorMode) }) {
                Text(if (indoorMode) "结束纯视觉测试" else "纯视觉测试")
            }
        }
        DriveDebugPanel(
            container = container,
            totalDatasets = orbPacks.size,
            gatewayCfg = gatewayCfg,
            decision = decision,
            lastMatchedPackLabel = lastMatchedPackLabel,
            lastOrbStats = lastOrbStats,
            illumination = illumination,
            yoloDetections = yoloDetections,
            orbReady = orbReady,
            gps = gps,
            indoorScan = indoorScan,
            matchedBeacon = matchedBeacon
        )
    }

    if (isLandscape) {
        if (showDebug) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                cameraPreviewContent(Modifier.weight(1.6f).fillMaxHeight())
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    debugPanel()
                }
            }
        } else {
            cameraPreviewContent(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp))
        }
    } else {
        if (showDebug) {
            Column(
                modifier = Modifier.fillMaxSize().padding(start = 12.dp, top = 5.dp, end = 12.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                cameraPreviewContent(
                    Modifier.fillMaxWidth().height((config.screenHeightDp * 0.42f).coerceIn(200f, 420f).dp)
                )
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    debugPanel()
                }
            }
        } else {
            cameraPreviewContent(
                Modifier.fillMaxSize().padding(start = 12.dp, top = 5.dp, end = 12.dp, bottom = 8.dp)
            )
        }
    }
}

// FilterChip/Surface(onClick) 自带 48dp 最小触控尺寸与 16dp 内边距，竖屏窄屏放不下整排控件，改用 foundation clickable 紧凑自绘 chip
@Composable
private fun QuickChip(
    selected: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .height(24.dp)
            .semantics { this.selected = selected }
            .clip(CircleShape)
            .background(if (selected) AccentCyan.copy(alpha = 0.28f) else Color.Transparent)
            .border(1.dp, if (selected) AccentCyan else BorderLine, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun DriveDebugPanel(
    container: AppContainer,
    totalDatasets: Int,
    gatewayCfg: GatewayConfig,
    decision: DecisionOutput,
    lastMatchedPackLabel: String?,
    lastOrbStats: String,
    illumination: IlluminationMetrics,
    yoloDetections: List<YoloDetection>,
    orbReady: Boolean,
    gps: GpsSnapshot,
    indoorScan: IndoorScanSnapshot,
    matchedBeacon: String?
) {
    val logLines by AppLogManager.recentLineFlow.collectAsState()
    val logListState = rememberLazyListState()
    LaunchedEffect(logLines.size) {
        if (logLines.isNotEmpty()) logListState.animateScrollToItem(logLines.size - 1)
    }
    Column(
        modifier = Modifier.fillMaxWidth().height(200.dp)
            .background(CardDark, RoundedCornerShape(14.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("实时日志", color = TextSecondary, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        LazyColumn(
            state = logListState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            items(logLines) { line ->
                Text(
                    line,
                    color = TextSecondary,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().background(CardDark, RoundedCornerShape(14.dp)).padding(12.dp),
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
                Text(
                    text = "GPS: ${if (gps.isFresh()) "%.5f, %.5f (%.0fm)".format(gps.lat, gps.lon, gps.accuracyM) else "失锁或超期"} | " +
                        if (gatewayCfg.assistWifi || gatewayCfg.assistBle)
                            "Wi-Fi ${indoorScan.wifiList.size} · BLE ${indoorScan.bleList.size} (${matchedBeacon ?: "未命中"})"
                        else "信标辅助已关闭",
                    color = TextSecondary,
                    fontSize = 11.sp
                )
    }
}

/** 把检测框与命中区域画在取景画面上：青色=YOLO 目标，琥珀=与命中标地标相关，绿色=ORB 命中区域。 */
@Composable
private fun DetectionOverlay(
    detections: List<YoloDetection>,
    hit: VisualHit?,
    frameWidth: Int,
    frameHeight: Int,
    modifier: Modifier = Modifier
) {
    val paint = remember {
        Paint().apply {
            isAntiAlias = true
            setShadowLayer(4f, 0f, 1f, android.graphics.Color.BLACK)
        }
    }
    Canvas(modifier) {
        val image = fitCenterImageRect(size.width, size.height, frameWidth, frameHeight)
        if (image.right <= image.left || image.bottom <= image.top) return@Canvas
        paint.textSize = (size.width * 0.032f).coerceIn(20f, 44f)
        val hitId = hit?.landmarkId?.lowercase()
        detections.forEach { det ->
            val box = mapYoloBox(image, det.cx, det.cy, det.width, det.height)
            val label = det.label.lowercase()
            val linked = hitId != null && det.confidence >= 0.40f &&
                (hitId.contains(label) || label.contains(hitId))
            drawRect(
                color = if (linked) HudAmber else HudBlue,
                topLeft = Offset(box.left, box.top),
                size = Size(box.right - box.left, box.bottom - box.top),
                style = Stroke(width = if (linked) 6f else 3f)
            )
            paint.color = if (linked) android.graphics.Color.rgb(255, 196, 60)
            else android.graphics.Color.rgb(120, 230, 255)
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawText(
                    "${det.label} ${(det.confidence * 100).toInt()}%",
                    box.left + 4f,
                    (box.top - 6f).coerceAtLeast(image.top + paint.textSize),
                    paint
                )
            }
        }
        val region = hit?.region ?: return@Canvas
        val box = mapRegion(image, region)
        drawRect(
            color = Color(0xFF7CFF6B),
            topLeft = Offset(box.left, box.top),
            size = Size(box.right - box.left, box.bottom - box.top),
            style = Stroke(width = 7f)
        )
        paint.color = android.graphics.Color.rgb(124, 255, 107)
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawText(
                "命中 ${hit.landmarkId ?: "地标"} · ${hit.matchedBy} ${(hit.confidence * 100).toInt()}%",
                box.left + 4f,
                (box.bottom + paint.textSize + 4f).coerceAtMost(image.bottom - 4f),
                paint
            )
        }
    }
}

internal fun recognitionStatus(reason: String) = when (reason) {
    "out_of_fence" -> "待机 · 等待接近场景"
    "gps_lost_unverified" -> "等待定位或信标"
    "no_landmark_match", "no_landmark_match_in_window" -> "正在寻找地标"
    "ambiguous_conflict" -> "路线有歧义，暂停提示"
    "non_trigger_landmark", "awaiting_progress", "insufficient_consecutive_frames" -> "正在确认路线"
    "approach_mismatch" -> "行进方向不符"
    "already_announced", "cooldown_active" -> "已提示 · 继续跟踪"
    else -> if (reason.isEmpty() || '_' in reason) "正在确认路线" else reason
}
