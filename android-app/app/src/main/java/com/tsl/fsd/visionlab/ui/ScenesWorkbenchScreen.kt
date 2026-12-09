package com.tsl.fsd.visionlab.ui

import android.net.Uri
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.gateway.DiscoveredPcServer
import com.tsl.fsd.visionlab.gateway.LanCheckResult
import com.tsl.fsd.visionlab.gateway.PcLanSyncClient
import com.tsl.fsd.visionlab.model.IndoorBeaconFence
import com.tsl.fsd.visionlab.model.TrafficLabelCatalog
import com.tsl.fsd.visionlab.recorder.SceneRecord
import com.tsl.fsd.visionlab.sensor.IndoorScanSnapshot
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.BgDark
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.CardElevated
import com.tsl.fsd.visionlab.ui.theme.DangerRed
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.WarnAmber
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScenesWorkbenchScreen(container: AppContainer) {
    val context = LocalContext.current
    val scenes by container.scenes.collectAsState()
    val selectedSceneId by container.selectedRouteId.collectAsState()
    val orbPacks by container.orbRoutePacks.collectAsState()
    val indoorScan by container.indoorScanSnapshot.collectAsState()

    var showNewSceneDialog by remember { mutableStateOf(false) }
    var showBeaconDialog by remember { mutableStateOf(false) }
    var showVideoLabelDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }

    val currentScene = scenes.firstOrNull { it.sceneId == selectedSceneId }
        ?: scenes.firstOrNull()
        ?: SceneRecord("home_east", "小区东门")

    val scenePacks = orbPacks.filter { it.routeId == currentScene.sceneId }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 场景切换栏 + 新建场景
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("选择或新建场景", color = TextSecondary, fontSize = 12.sp)
            OutlinedButton(onClick = { showNewSceneDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = null)
                Text("新建场景", fontSize = 12.sp)
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            scenes.forEach { sc ->
                FilterChip(
                    selected = sc.sceneId == currentScene.sceneId,
                    onClick = { container.setSelectedRoute(sc.sceneId) },
                    label = { Text(sc.name, fontSize = 12.sp) }
                )
            }
        }

        // 2. 当前场景主卡片（信标 + 标注全在这里加）
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("场景：${currentScene.name}", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("ID: ${currentScene.sceneId}", color = TextSecondary, fontSize = 11.sp)
                    }
                    if (scenes.size > 1) {
                        OutlinedButton(onClick = {
                            container.deleteScene(currentScene.sceneId)
                            Toast.makeText(context, "已删除场景 ${currentScene.name}", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("删除场景", color = DangerRed, fontSize = 11.sp)
                        }
                    }
                }

                // 区块 A：信标数据加入场景
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardElevated),
                    border = BorderStroke(1.dp, BorderLine),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("① 场景信标（室内 Wi-Fi / 蓝牙）", color = AccentCyan, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(
                                text = if (currentScene.indoorFence.isEmpty()) {
                                    "未绑定信标（室外靠 GPS 激活，地库可点右侧加入）"
                                } else {
                                    "已加入 Wi-Fi ${currentScene.indoorFence.wifiBssids.size} 个 · 蓝牙 ${currentScene.indoorFence.bleAddresses.size} 个"
                                },
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Button(onClick = {
                            container.indoorBeaconScanner.start()
                            container.indoorBeaconScanner.refreshNow()
                            showBeaconDialog = true
                        }) {
                            Text("加入信标", fontSize = 12.sp)
                        }
                    }
                }

                // 区块 B：标注数据加入场景
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardElevated),
                    border = BorderStroke(1.dp, BorderLine),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("② 场景标注与路线（多来向 / 昼夜）", color = AccentCyan, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    container.clearCandidateLabels()
                                    container.refreshSessions()
                                    showVideoLabelDialog = true
                                }
                            ) {
                                Text("+ 视频打标加入", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    container.clearCandidateLabels()
                                    showImportDialog = true
                                }
                            ) {
                                Text("+ 扫码/文件导入", fontSize = 12.sp)
                            }
                        }

                        if (scenePacks.isEmpty()) {
                            Text("该场景暂无已加入的视觉路线，点击上方按钮添加第一个来向。", color = TextSecondary, fontSize = 12.sp)
                        } else {
                            scenePacks.forEach { pack ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = CardDark),
                                    border = BorderStroke(1.dp, if (pack.enabled) AccentCyan.copy(alpha = 0.45f) else BorderLine),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${pack.approach} · ${pack.lighting} · ${pack.lens.wireName}",
                                                color = TextPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 13.sp
                                            )
                                            Text(
                                                text = "${pack.triggerSummary()} · ${pack.keyframes.size} 关键帧 · ORB ${pack.totalKeypoints()}",
                                                color = TextSecondary,
                                                fontSize = 11.sp
                                            )
                                        }
                                        Switch(
                                            checked = pack.enabled,
                                            onCheckedChange = { container.toggleOrbPackEnabled(pack.packId, it) }
                                        )
                                        IconButton(onClick = { container.deleteOrbPack(pack.packId) }) {
                                            Icon(Icons.Default.Close, contentDescription = "删除", tint = DangerRed)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewSceneDialog) {
        NewSceneDialog(
            onCreate = { name ->
                container.createScene(name)
                showNewSceneDialog = false
            },
            onDismiss = { showNewSceneDialog = false }
        )
    }

    if (showBeaconDialog) {
        SceneBeaconPickerDialog(
            sceneName = currentScene.name,
            initialFence = currentScene.indoorFence,
            scanSnapshot = indoorScan,
            onRefresh = { container.indoorBeaconScanner.refreshNow() },
            onSave = { newFence ->
                container.updateSceneIndoorFence(currentScene.sceneId, newFence)
                Toast.makeText(context, "已将信标加入场景「${currentScene.name}」", Toast.LENGTH_SHORT).show()
                showBeaconDialog = false
            },
            onDismiss = { showBeaconDialog = false }
        )
    }

    if (showVideoLabelDialog) {
        VideoLabelToSceneDialog(
            scene = currentScene,
            container = container,
            onPublished = {
                showVideoLabelDialog = false
            },
            onDismiss = { showVideoLabelDialog = false }
        )
    }

    if (showImportDialog) {
        ImportPrelabelsToSceneDialog(
            scene = currentScene,
            container = container,
            onPublished = {
                showImportDialog = false
            },
            onDismiss = { showImportDialog = false }
        )
    }
}

@Composable
private fun NewSceneDialog(
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var nameInput by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = BgDark,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("新建场景", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("场景名称（如：北门地库 / 公司西门）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = onDismiss) { Text("取消") }
                    Button(
                        enabled = nameInput.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        onClick = { onCreate(nameInput.trim()) }
                    ) { Text("创建") }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoLabelToSceneDialog(
    scene: SceneRecord,
    container: AppContainer,
    onPublished: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sessions by container.sessions.collectAsState()
    val candidateLabels by container.candidateLabels.collectAsState()
    val selectedUri by container.selectedVideoUri.collectAsState()

    var activeSessionId by remember { mutableStateOf("scene_video") }
    var approachInput by remember { mutableStateOf("南向北") }
    var lightingInput by remember { mutableStateOf("白天") }
    var noteInput by remember { mutableStateOf("") }
    var selectedPresetCategory by remember { mutableStateOf(TrafficLabelCatalog.categories.first()) }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var durationMs by remember { mutableIntStateOf(0) }
    var positionMs by remember { mutableIntStateOf(0) }
    var sliderFraction by remember { mutableFloatStateOf(0f) }
    var isPublishing by remember { mutableStateOf(false) }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            activeSessionId = "local_${System.currentTimeMillis()}"
            container.selectVideoForAnnotation(uri)
        }
    }

    LaunchedEffect(selectedUri, videoViewRef) {
        val vv = videoViewRef
        val uri = selectedUri
        if (vv != null && uri != null) {
            vv.setVideoURI(uri)
            vv.setOnPreparedListener { mp ->
                durationMs = mp.duration.coerceAtLeast(1)
                vv.start()
            }
        }
    }

    LaunchedEffect(videoViewRef, selectedUri) {
        while (true) {
            val vv = videoViewRef
            if (vv != null && selectedUri != null) {
                runCatching {
                    val dur = vv.duration
                    val pos = vv.currentPosition
                    if (dur > 0) {
                        durationMs = dur
                        positionMs = pos
                        sliderFraction = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    }
                }
            }
            delay(250L)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = BgDark,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("视频打标加入「${scene.name}」", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "关闭", tint = TextPrimary) }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { videoPicker.launch("video/*") }) { Text("选手机视频", fontSize = 12.sp) }
                    val latestRecorded = sessions.firstOrNull { it.videoPath != null }
                    if (latestRecorded != null) {
                        OutlinedButton(onClick = {
                            activeSessionId = latestRecorded.sessionId
                            container.selectVideoForAnnotation(Uri.fromFile(File(latestRecorded.videoPath!!)))
                        }) {
                            Text("用最近录制", fontSize = 12.sp)
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp)
                        .background(Color(0xFF0A1017), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (selectedUri != null) {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    setMediaController(MediaController(ctx))
                                    videoViewRef = this
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(175.dp)
                        )
                    } else {
                        Text("请选择视频或点击「用最近录制」", color = TextSecondary, fontSize = 12.sp)
                    }
                }

                if (selectedUri != null && durationMs > 0) {
                    Slider(
                        value = sliderFraction,
                        onValueChange = { frac ->
                            sliderFraction = frac
                            val target = (frac * durationMs).toInt()
                            positionMs = target
                            videoViewRef?.seekTo(target)
                        }
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${"%.2f".format(positionMs / 1000.0)}s / ${"%.2f".format(durationMs / 1000.0)}s", color = AccentCyan, fontSize = 11.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { videoViewRef?.pause() }) { Text("暂停", fontSize = 11.sp) }
                            OutlinedButton(onClick = { videoViewRef?.start() }) { Text("播放", fontSize = 11.sp) }
                        }
                    }
                }

                OutlinedTextField(
                    value = approachInput,
                    onValueChange = { approachInput = it },
                    label = { Text("来向") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("南向北", "北向南", "东向西", "西向东", "进地库", "出地库").forEach { d ->
                        FilterChip(selected = approachInput == d, onClick = { approachInput = d }, label = { Text(d, fontSize = 11.sp) })
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("白天", "夜间", "地库暗光", "雨夜").forEach { l ->
                        FilterChip(selected = lightingInput == l, onClick = { lightingInput = l }, label = { Text(l, fontSize = 11.sp) })
                    }
                }

                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    label = { Text("地标备注（点下方词典快填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TrafficLabelCatalog.categories.forEach { cat ->
                        FilterChip(selected = selectedPresetCategory == cat, onClick = { selectedPresetCategory = cat }, label = { Text(cat, fontSize = 11.sp) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TrafficLabelCatalog.byCategory(selectedPresetCategory).forEach { p ->
                        FilterChip(selected = noteInput == p.labelZh, onClick = { noteInput = p.labelZh }, label = { Text(p.labelZh, fontSize = 11.sp) })
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("左转", "右转", "直行", "不提示").forEach { dir ->
                        Button(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                videoViewRef?.pause()
                                val sec = if (selectedUri != null) kotlin.math.round((positionMs / 1000.0) * 100.0) / 100.0 else null
                                container.addCandidateLabel(
                                    sessionId = activeSessionId,
                                    routeId = scene.sceneId,
                                    approach = approachInput,
                                    videoSeconds = sec,
                                    directionZh = dir,
                                    landmarkNote = noteInput
                                )
                                Toast.makeText(context, "已标: $dir", Toast.LENGTH_SHORT).show()
                            }
                        ) { Text("标$dir", fontSize = 11.sp) }
                    }
                }

                if (candidateLabels.isNotEmpty()) {
                    Text("已打标 ${candidateLabels.size} 个点", color = WarnAmber, fontSize = 12.sp)
                }

                Button(
                    enabled = selectedUri != null && candidateLabels.isNotEmpty() && !isPublishing,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val uri = selectedUri ?: return@Button
                        isPublishing = true
                        container.publishOrbRoutePack(
                            videoUri = uri,
                            labels = candidateLabels,
                            allowGarageInherit = approachInput.contains("地库"),
                            bindCurrentIndoorBeacons = false,
                            lighting = lightingInput
                        ) { res ->
                            isPublishing = false
                            res.onSuccess { pack ->
                                Toast.makeText(context, "已加入场景（${pack.keyframes.size} 关键帧）", Toast.LENGTH_SHORT).show()
                                onPublished()
                            }.onFailure { err ->
                                Toast.makeText(context, "建库失败: ${err.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                ) {
                    Text(if (isPublishing) "正在提取 ORB..." else "完成并加入场景「${scene.name}」")
                }
            }
        }
    }
}

@Composable
private fun ImportPrelabelsToSceneDialog(
    scene: SceneRecord,
    container: AppContainer,
    onPublished: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val candidateLabels by container.candidateLabels.collectAsState()
    val selectedUri by container.selectedVideoUri.collectAsState()
    val sessions by container.sessions.collectAsState()

    var pcAddressInput by remember { mutableStateOf("") }
    var discoveredList by remember { mutableStateOf<List<DiscoveredPcServer>>(emptyList()) }
    var lanCheck by remember { mutableStateOf<LanCheckResult?>(null) }
    var statusText by remember { mutableStateOf("先扫码或选 JSON 导入标注，再关联视频加入本场景。") }
    var showQrScanner by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var lightingInput by remember { mutableStateOf("白天") }

    val jsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("读取失败")
            }.onSuccess { text ->
                container.importCandidateLabelsFromJson(text).onSuccess { count ->
                    statusText = "已从文件导入 $count 条记录，请选择对应视频后加入场景。"
                }.onFailure { err ->
                    statusText = "解析失败: ${err.message}"
                }
            }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) container.selectVideoForAnnotation(uri)
    }

    fun downloadFromPc(rawTarget: String) {
        scope.launch {
            isBusy = true
            statusText = "正在检测局域网并下载..."
            val check = PcLanSyncClient.checkPcConnection(rawTarget)
            lanCheck = check
            if (!check.reachable) {
                statusText = check.message
                isBusy = false
                return@launch
            }
            PcLanSyncClient.fetchLatestLabels(check.labelsUrl).onSuccess { body ->
                container.importCandidateLabelsFromJson(body).onSuccess { count ->
                    statusText = "已从 PC 同步 $count 条标注！请选择对应视频后点击加入场景。"
                }.onFailure { err ->
                    statusText = "解析失败: ${err.message}"
                }
            }.onFailure { err ->
                statusText = "下载失败: ${err.message}"
            }
            isBusy = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = BgDark,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("导入标注加入「${scene.name}」", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "关闭", tint = TextPrimary) }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !isBusy, modifier = Modifier.weight(1f), onClick = { showQrScanner = true }) {
                        Text("扫 PC 二维码", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                        onClick = { jsonPicker.launch(arrayOf("application/json", "text/plain", "*/*")) }
                    ) { Text("文件导入 JSON", fontSize = 12.sp) }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !isBusy,
                        onClick = {
                            scope.launch {
                                isBusy = true
                                discoveredList = PcLanSyncClient.discoverPcOnLan()
                                statusText = if (discoveredList.isEmpty()) "未发现局域网 PC，请直接扫码或手动输入地址" else "发现 ${discoveredList.size} 台 PC"
                                isBusy = false
                            }
                        }
                    ) { Text("自动发现 PC", fontSize = 11.sp) }
                    OutlinedTextField(
                        value = pcAddressInput,
                        onValueChange = { pcAddressInput = it },
                        label = { Text("PC 地址") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(enabled = !isBusy && pcAddressInput.isNotBlank(), onClick = { downloadFromPc(pcAddressInput) }) {
                        Text("拉取", fontSize = 12.sp)
                    }
                }

                discoveredList.forEach { pc ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        border = BorderStroke(1.dp, AccentCyan),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                pcAddressInput = pc.labelsUrl
                                downloadFromPc(pc.labelsUrl)
                            }
                    ) {
                        Text(
                            text = "${pc.appName} (${pc.lanIp}:${pc.port}) · 已发布 ${pc.latestCount} 条 · 点击拉取",
                            color = AccentCyan,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Text(statusText, color = if (lanCheck?.reachable == false) DangerRed else WarnAmber, fontSize = 12.sp)

                if (candidateLabels.isNotEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        border = BorderStroke(1.dp, BorderLine),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("已导入 ${candidateLabels.size} 条（将自动归属到场景：${scene.name}）", color = AccentCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            candidateLabels.forEachIndexed { idx, item ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "#${idx + 1} ${item.videoSeconds ?: "-"}s · ${item.approach} · ${item.direction} · ${item.landmarkNote}",
                                        color = TextPrimary,
                                        fontSize = 11.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(onClick = { container.removeCandidateLabelAt(idx) }) {
                                        Text("删", color = DangerRed, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { videoPicker.launch("video/*") }) {
                            Text(if (selectedUri == null) "选择对应视频" else "已选视频 (重选)", fontSize = 12.sp)
                        }
                        val latest = sessions.firstOrNull { it.videoPath != null }
                        if (latest != null) {
                            OutlinedButton(onClick = { container.selectVideoForAnnotation(Uri.fromFile(File(latest.videoPath!!))) }) {
                                Text("用最近录制", fontSize = 12.sp)
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("白天", "夜间", "地库暗光", "雨夜").forEach { l ->
                            FilterChip(selected = lightingInput == l, onClick = { lightingInput = l }, label = { Text(l, fontSize = 11.sp) })
                        }
                    }

                    Button(
                        enabled = selectedUri != null && !isBusy,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val uri = selectedUri ?: return@Button
                            isBusy = true
                            val rebound = candidateLabels.map { it.copy(routeId = scene.sceneId) }
                            container.publishOrbRoutePack(
                                videoUri = uri,
                                labels = rebound,
                                allowGarageInherit = rebound.any { it.approach.contains("地库") },
                                bindCurrentIndoorBeacons = false,
                                lighting = lightingInput
                            ) { res ->
                                isBusy = false
                                res.onSuccess { pack ->
                                    Toast.makeText(context, "已导入并加入场景「${scene.name}」(${pack.keyframes.size}帧)", Toast.LENGTH_SHORT).show()
                                    onPublished()
                                }.onFailure { err ->
                                    statusText = "提取 ORB 失败: ${err.message}"
                                }
                            }
                        }
                    ) {
                        Text(if (isBusy) "正在提取 ORB..." else "关联视频提取 ORB 并加入场景「${scene.name}」")
                    }
                }
            }
        }
    }

    if (showQrScanner) {
        QrScannerDialog(
            onQrDecoded = { decoded ->
                showQrScanner = false
                val target = PcLanSyncClient.parseQrSyncTarget(decoded)
                if (target != null) {
                    pcAddressInput = target.labelsUrl
                    downloadFromPc(target.labelsUrl)
                } else {
                    statusText = "无效二维码: $decoded"
                }
            },
            onDismiss = { showQrScanner = false }
        )
    }
}

@Composable
private fun SceneBeaconPickerDialog(
    sceneName: String,
    initialFence: IndoorBeaconFence,
    scanSnapshot: IndoorScanSnapshot,
    onRefresh: () -> Unit,
    onSave: (IndoorBeaconFence) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedWifis by remember(sceneName) { mutableStateOf(initialFence.wifiBssids) }
    var selectedBles by remember(sceneName) { mutableStateOf(initialFence.bleAddresses) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = BgDark,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("加入信标到场景：$sceneName", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("BLE 强信号 1 个即可激活；Wi-Fi 贴脸 1 个或强信号 2 个激活。", color = TextSecondary, fontSize = 11.sp)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRefresh) { Text("刷新扫描 (${scanSnapshot.status})", fontSize = 12.sp) }
                    OutlinedButton(onClick = { selectedWifis = emptySet(); selectedBles = emptySet() }) {
                        Text("清空", fontSize = 12.sp)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("蓝牙信标 (${scanSnapshot.bleList.size})", color = AccentCyan, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    val bleDisplay = (scanSnapshot.bleList.map { it.id to "${it.name} (${it.rssiDbm} dBm)" } +
                        selectedBles.filter { id -> scanSnapshot.bleList.none { it.id == id } }.map { it to "已绑定离线信标" })
                    if (bleDisplay.isEmpty()) {
                        Text("暂未扫到 BLE 信标", color = TextSecondary, fontSize = 11.sp)
                    } else {
                        bleDisplay.forEach { (mac, desc) ->
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = mac in selectedBles,
                                    onCheckedChange = { c -> selectedBles = if (c) selectedBles + mac else selectedBles - mac }
                                )
                                Column {
                                    Text(desc, color = TextPrimary, fontSize = 12.sp)
                                    Text(mac, color = TextSecondary, fontSize = 10.sp)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.padding(4.dp))
                    Text("Wi-Fi 热点 (${scanSnapshot.wifiList.size})", color = AccentCyan, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    val wifiDisplay = (scanSnapshot.wifiList.map { it.id to "${it.name} (${it.rssiDbm} dBm)" } +
                        selectedWifis.filter { id -> scanSnapshot.wifiList.none { it.id == id } }.map { it to "已绑定离线 AP" })
                    if (wifiDisplay.isEmpty()) {
                        Text("暂未扫到 Wi-Fi", color = TextSecondary, fontSize = 11.sp)
                    } else {
                        wifiDisplay.forEach { (bssid, desc) ->
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = bssid in selectedWifis,
                                    onCheckedChange = { c -> selectedWifis = if (c) selectedWifis + bssid else selectedWifis - bssid }
                                )
                                Column {
                                    Text(desc, color = TextPrimary, fontSize = 12.sp)
                                    Text(bssid, color = TextSecondary, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = onDismiss) { Text("取消") }
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = { onSave(IndoorBeaconFence(wifiBssids = selectedWifis, bleAddresses = selectedBles)) }
                    ) { Text("保存到场景 (${selectedWifis.size + selectedBles.size})") }
                }
            }
        }
    }
}
