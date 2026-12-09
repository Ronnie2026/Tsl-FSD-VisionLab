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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.SimScenario
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.AccentGreenBg
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.WarnAmber
import com.tsl.fsd.visionlab.ui.theme.WarnAmberBg
import java.util.concurrent.Executors

@OptIn(ExperimentalLayoutApi::class)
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
    var showDebug by remember { mutableStateOf(false) }

    LaunchedEffect(selectedLens, cameraRef) {
        runCatching { cameraRef?.cameraControl?.setZoomRatio(selectedLens.zoomRatio) }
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
                                    cameraProviderRef = cameraProvider
                                    val preview = Preview.Builder().build().also {
                                        it.setSurfaceProvider(previewView.surfaceProvider)
                                    }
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
                                        imageAnalysis
                                    )
                                    cameraRef = cam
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
                        Icon(Icons.Default.Videocam, contentDescription = null, tint = AccentCyan)
                        Spacer(Modifier.height(6.dp))
                        Text("请授权相机、定位与蓝牙以开启启动自动检测", color = TextSecondary, fontSize = 13.sp)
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
                            Text("一键授权开启检测")
                        }
                    }
                }

                // 顶部状态角标
                Surface(
                    color = Color(0xCC101922),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, BorderLine),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(10.dp)
                ) {
                    Text(
                        text = "${selectedLens.wireName} · ${decision.geoState.labelZh} · ${lastMatchedPackLabel ?: "待匹配"}",
                        color = TextPrimary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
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
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val controlsAndStatusPanel: @Composable (Modifier) -> Unit = { panelModifier ->
        Column(
            modifier = panelModifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 顶部实时 HUD 状态卡
            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.dp, BorderLine),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (detectionEnabled) "实时视频识别 · 运行中（常亮）" else "实时视频识别 · 已暂停",
                            color = if (detectionEnabled) AccentCyan else WarnAmber,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "启用场景 $activeSceneCount 个 · 关联数据集 $boundDatasetCount 个 · 已保存共 ${orbPacks.size} 个",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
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
                            !gatewayCfg.externalDispatchEnabled -> "语音验证"
                            gatewayCfg.dryRun -> "互通·模拟"
                            else -> "指令外发"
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
            }

            // 快捷控制栏：倍率 + 纯视觉测试 + 暂停/恢复检测
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = selectedLens == LensType.LENS_1X,
                    onClick = { container.setLens(LensType.LENS_1X) },
                    label = { Text("1×") }
                )
                FilterChip(
                    selected = selectedLens == LensType.LENS_0_5X,
                    onClick = { container.setLens(LensType.LENS_0_5X) },
                    label = { Text("0.5×") }
                )
                FilterChip(
                    selected = indoorMode,
                    onClick = { container.setIndoorVisualTestMode(!indoorMode) },
                    label = { Text("纯视觉", fontSize = 12.sp) }
                )
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = { container.setDetectionEnabled(!detectionEnabled) }) {
                    Icon(
                        imageVector = if (detectionEnabled) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = null
                    )
                    Text(if (detectionEnabled) "暂停" else "检测", fontSize = 12.sp)
                }
            }

            // 状态提示条（无关联数据集时直接提供「去关联」入口）
            val active = decision.command != CommandType.NONE
            Surface(
                color = CardDark,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, BorderLine),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (active) {
                                "✓ ${decision.command.ttsText} (${decision.routeId} · ${decision.approach})"
                            } else {
                                "状态：${decision.geoState.labelZh} · ${decision.suppressReason.ifEmpty { "检测中" }}"
                            },
                            color = if (active) AccentCyan else TextPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        if (boundDatasetCount == 0) {
                            TextButton(onClick = onNavigateToScenes) {
                                Text("去场景页关联 →", fontSize = 11.sp, color = AccentCyan)
                            }
                        }
                    }
                    Text(
                        text = lastOrbStats,
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            // 默认折叠的离线仿真验证
            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.dp, BorderLine),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDebug = !showDebug },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (showDebug) "▾ 收起传感器与离线仿真" else "▸ 传感器与离线仿真验证",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "ORB:${if (orbReady) "OK" else "NO"}",
                            color = if (orbReady) AccentCyan else WarnAmber,
                            fontSize = 11.sp
                        )
                    }

                    if (showDebug) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("跳过围栏直接纯视觉识别（室内桌面测试）", color = TextPrimary, fontSize = 12.sp)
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
                                    label = { Text(sc.label.substringBefore(" ·"), fontSize = 11.sp) }
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { container.stepSimulation() }) {
                                Text("前进一步 ($simStep)", fontSize = 12.sp)
                            }
                            OutlinedButton(onClick = { container.resetSimulation() }) {
                                Text("重置", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    if (isLandscape) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            cameraPreviewContent(
                Modifier
                    .weight(1.15f)
                    .fillMaxHeight()
            )
            controlsAndStatusPanel(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            cameraPreviewContent(
                Modifier
                    .fillMaxWidth()
                    .height(310.dp)
            )
            // 竖屏下外层已有 verticalScroll，内部面板不再嵌套滚动
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderLine),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (detectionEnabled) "实时视频识别 · 运行中（常亮）" else "实时视频识别 · 已暂停",
                                color = if (detectionEnabled) AccentCyan else WarnAmber,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = "启用场景 $activeSceneCount 个 · 关联数据集 $boundDatasetCount 个 · 已保存共 ${orbPacks.size} 个",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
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
                                !gatewayCfg.externalDispatchEnabled -> "语音验证"
                                gatewayCfg.dryRun -> "互通·模拟"
                                else -> "指令外发"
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
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = selectedLens == LensType.LENS_1X,
                        onClick = { container.setLens(LensType.LENS_1X) },
                        label = { Text("1×") }
                    )
                    FilterChip(
                        selected = selectedLens == LensType.LENS_0_5X,
                        onClick = { container.setLens(LensType.LENS_0_5X) },
                        label = { Text("0.5×") }
                    )
                    FilterChip(
                        selected = indoorMode,
                        onClick = { container.setIndoorVisualTestMode(!indoorMode) },
                        label = { Text("纯视觉", fontSize = 12.sp) }
                    )
                    Spacer(Modifier.weight(1f))
                    OutlinedButton(onClick = { container.setDetectionEnabled(!detectionEnabled) }) {
                        Icon(
                            imageVector = if (detectionEnabled) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null
                        )
                        Text(if (detectionEnabled) "暂停检测" else "开启检测", fontSize = 12.sp)
                    }
                }

                val active = decision.command != CommandType.NONE
                Surface(
                    color = CardDark,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, BorderLine),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (active) {
                                    "✓ ${decision.command.ttsText} (${decision.routeId} · ${decision.approach})"
                                } else {
                                    "状态：${decision.geoState.labelZh} · ${decision.suppressReason.ifEmpty { "检测中" }}"
                                },
                                color = if (active) AccentCyan else TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            if (boundDatasetCount == 0) {
                                TextButton(onClick = onNavigateToScenes) {
                                    Text("去场景页关联 →", fontSize = 11.sp, color = AccentCyan)
                                }
                            }
                        }
                        Text(
                            text = lastOrbStats,
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderLine),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showDebug = !showDebug },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (showDebug) "▾ 收起传感器与离线仿真" else "▸ 传感器与离线仿真验证",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "ORB:${if (orbReady) "OK" else "NO"}",
                                color = if (orbReady) AccentCyan else WarnAmber,
                                fontSize = 11.sp
                            )
                        }

                        if (showDebug) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("跳过围栏直接纯视觉识别（室内桌面测试）", color = TextPrimary, fontSize = 12.sp)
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
                                        label = { Text(sc.label.substringBefore(" ·"), fontSize = 11.sp) }
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { container.stepSimulation() }) {
                                    Text("前进一步 ($simStep)", fontSize = 12.sp)
                                }
                                OutlinedButton(onClick = { container.resetSimulation() }) {
                                    Text("重置", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
