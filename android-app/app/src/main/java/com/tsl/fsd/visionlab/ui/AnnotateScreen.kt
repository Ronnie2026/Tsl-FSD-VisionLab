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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.model.TrafficLabelCatalog
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.BgDark
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.DangerRed
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.WarnAmber
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnnotateScreen(container: AppContainer) {
    val context = LocalContext.current
    val sessions by container.sessions.collectAsState()
    val candidateLabels by container.candidateLabels.collectAsState()
    val selectedUri by container.selectedVideoUri.collectAsState()

    var annotateTab by remember { mutableIntStateOf(0) } // 0=视频打标与建库, 1=导入预标注(扫码/文件)

    var activeSessionDir by remember { mutableStateOf<String?>(null) }
    var activeSessionId by remember { mutableStateOf("manual_video") }
    var routeIdInput by remember { mutableStateOf("home_east") }
    var approachInput by remember { mutableStateOf("南向北") }
    var noteInput by remember { mutableStateOf("") }

    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var durationMs by remember { mutableIntStateOf(0) }
    var positionMs by remember { mutableIntStateOf(0) }
    var sliderFraction by remember { mutableFloatStateOf(0f) }
    var exportedPath by remember { mutableStateOf<String?>(null) }
    var isPublishingOrb by remember { mutableStateOf(false) }
    var publishSummary by remember { mutableStateOf<String?>(null) }
    var bindIndoorBeacons by remember { mutableStateOf(true) }
    var selectedPresetCategory by remember { mutableStateOf(TrafficLabelCatalog.categories.first()) }
    var lightingInput by remember { mutableStateOf("白天") }
    var showPcSyncDialog by remember { mutableStateOf(false) }

    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            activeSessionDir = null
            activeSessionId = "local_import_${System.currentTimeMillis()}"
            container.selectVideoForAnnotation(uri)
        }
    }

    val prelabelJsonPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("无法读取所选文件内容")
            }.onSuccess { text ->
                container.importCandidateLabelsFromJson(text).onSuccess { count ->
                    container.candidateLabels.value.firstOrNull()?.let { first ->
                        routeIdInput = first.routeId
                        approachInput = first.approach
                    }
                    Toast.makeText(context, "已导入 $count 条预标注，可审校后关联视频提取 ORB", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, "预标注解析失败: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }.onFailure { err ->
                Toast.makeText(context, "读取失败: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(selectedUri, videoViewRef, annotateTab) {
        if (annotateTab == 0) {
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
    }

    LaunchedEffect(videoViewRef, selectedUri, annotateTab) {
        while (annotateTab == 0) {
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

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = annotateTab, containerColor = BgDark, contentColor = AccentCyan) {
            Tab(
                selected = annotateTab == 0,
                onClick = { annotateTab = 0 },
                text = { Text("视频打标与建库", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            )
            Tab(
                selected = annotateTab == 1,
                onClick = { annotateTab = 1 },
                text = { Text("导入预标注 (扫码/文件)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (annotateTab == 0) {
                Text("看视频回放打标 & 提取 ORB 建库", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text("选择录制会话或手机视频，拖动时间轴打标后提取 ORB 特征发布；同一场景可按不同来向与光线独立建包。", color = TextSecondary, fontSize = 12.sp)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { videoPicker.launch("video/*") }) {
                        Text("选择手机视频", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = { container.refreshSessions() }) {
                        Text("刷新录制 (${sessions.size})", fontSize = 12.sp)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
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
                            modifier = Modifier.fillMaxWidth().height(190.dp)
                        )
                    } else {
                        Text("请先选择手机本地视频或下方录制会话", color = TextSecondary, fontSize = 13.sp)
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("当前位置: ${"%.2f".format(positionMs / 1000.0)}s / ${"%.2f".format(durationMs / 1000.0)}s", color = AccentCyan, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { videoViewRef?.pause() }) { Text("暂停", fontSize = 12.sp) }
                            OutlinedButton(onClick = { videoViewRef?.start() }) { Text("播放", fontSize = 12.sp) }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = routeIdInput,
                        onValueChange = { routeIdInput = it },
                        label = { Text("路线 ID") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = approachInput,
                        onValueChange = { approachInput = it },
                        label = { Text("来向") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("南向北", "北向南", "东向西", "西向东", "进地库", "出地库").forEach { dirOption ->
                        FilterChip(
                            selected = approachInput == dirOption,
                            onClick = { approachInput = dirOption },
                            label = { Text(dirOption, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    label = { Text("地标备注（可点下方快捷词典）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TrafficLabelCatalog.categories.forEach { cat ->
                        FilterChip(
                            selected = selectedPresetCategory == cat,
                            onClick = { selectedPresetCategory = cat },
                            label = { Text(cat, fontSize = 11.sp) }
                        )
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TrafficLabelCatalog.byCategory(selectedPresetCategory).forEach { preset ->
                        FilterChip(
                            selected = noteInput == preset.labelZh,
                            onClick = { noteInput = preset.labelZh },
                            label = { Text(preset.labelZh, fontSize = 11.sp) }
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("左转", "右转", "直行", "不提示").forEach { dir ->
                        Button(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                videoViewRef?.pause()
                                val sec = if (selectedUri != null) (positionMs / 1000.0) else null
                                container.addCandidateLabel(
                                    sessionId = activeSessionId,
                                    routeId = routeIdInput.trim().ifEmpty { "custom_route" },
                                    approach = approachInput,
                                    videoSeconds = sec?.let { kotlin.math.round(it * 100.0) / 100.0 },
                                    directionZh = dir,
                                    landmarkNote = noteInput
                                )
                                Toast.makeText(context, "已添加标点: $dir", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Text("标$dir", fontSize = 12.sp)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("光线工况：", color = TextPrimary, fontSize = 12.sp)
                    listOf("白天", "夜间", "地库暗光", "雨夜").forEach { lightOpt ->
                        FilterChip(
                            selected = lightingInput == lightOpt,
                            onClick = { lightingInput = lightOpt },
                            label = { Text(lightOpt, fontSize = 11.sp) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("发布时自动抓取强信号 Wi-Fi/BLE 加入场景信标库", color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = bindIndoorBeacons,
                        onCheckedChange = { bindIndoorBeacons = it }
                    )
                }

                Button(
                    enabled = selectedUri != null && candidateLabels.isNotEmpty() && !isPublishingOrb,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val uri = selectedUri ?: return@Button
                        isPublishingOrb = true
                        publishSummary = "正在从视频抽取关键帧并执行 CLAHE 增强与 ORB 建库..."
                        container.publishOrbRoutePack(
                            videoUri = uri,
                            labels = candidateLabels,
                            allowGarageInherit = approachInput.contains("地库"),
                            bindCurrentIndoorBeacons = bindIndoorBeacons,
                            lighting = lightingInput
                        ) { res ->
                            isPublishingOrb = false
                            res.onSuccess { pack ->
                                publishSummary = "发布成功！${pack.displayName}：${pack.keyframes.size} 关键帧，${pack.totalKeypoints()} 个 ORB 特征点"
                                Toast.makeText(context, "ORB 路线包发布成功", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                publishSummary = "ORB 建库失败: ${err.message}"
                                Toast.makeText(context, "ORB 建库失败: ${err.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                ) {
                    Text(if (isPublishingOrb) "正在提取 ORB 关键帧..." else "提取 ORB 关键帧并发布为本机路线 (${candidateLabels.size} 条)")
                }

                publishSummary?.let { msg ->
                    Text(msg, color = AccentCyan, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }

                Text("App 已录制 Session Bundle", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                if (sessions.isEmpty()) {
                    Text("暂无录制会话，请先在「行车」页点击录制路线。", color = TextSecondary, fontSize = 12.sp)
                } else {
                    sessions.forEach { s ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CardDark),
                            border = BorderStroke(1.dp, BorderLine),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    activeSessionDir = s.dirPath
                                    activeSessionId = s.sessionId
                                    routeIdInput = s.routeId
                                    s.videoPath?.let { vp ->
                                        container.selectVideoForAnnotation(Uri.fromFile(File(vp)))
                                    } ?: Toast.makeText(context, "该会话无 video.mp4", Toast.LENGTH_SHORT).show()
                                }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(s.sessionId, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    text = "镜头 ${s.lens} · 路线 ${s.routeId} · 标注 ${s.labelCount} 条 · ${if (s.videoPath != null) "点击回放" else "仅元数据"}",
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            } else {
                // Tab 1: 导入预标注 JSON（PC 扫码 / 本地文件）
                Text("导入预标注 JSON（PC 扫码 / 本地文件）", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text("预标注 JSON 记录了「第几秒、来向、左右转、地标备注」；导入后可在下方审校删改，然后切回「视频打标与建库」关联视频一键提取 ORB。", color = TextSecondary, fontSize = 12.sp)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = { showPcSyncDialog = true }
                    ) {
                        Text("扫码导入 (PC)", fontSize = 13.sp)
                    }
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            prelabelJsonPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                        }
                    ) {
                        Text("文件导入 JSON", fontSize = 13.sp)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = candidateLabels.isNotEmpty(),
                        onClick = {
                            val out = container.exportCandidateLabels(activeSessionDir)
                            exportedPath = out?.absolutePath
                            Toast.makeText(context, "已导出 ${candidateLabels.size} 条标注", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Text("导出本地 JSON (${candidateLabels.size})", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        enabled = candidateLabels.isNotEmpty(),
                        onClick = { container.clearCandidateLabels(); exportedPath = null; publishSummary = null }
                    ) {
                        Text("清空列表", fontSize = 12.sp)
                    }
                }

                exportedPath?.let { path ->
                    Text("已保存至: $path", color = AccentCyan, fontSize = 11.sp)
                }

                if (candidateLabels.isEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        border = BorderStroke(1.dp, BorderLine),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("当前暂无待审校的预标注记录", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("点击上方「扫码导入 (PC)」扫电脑工作台二维码，或点击「文件导入 JSON」选择下载目录中的 .json 文件。", color = TextSecondary, fontSize = 12.sp)
                        }
                    }
                } else {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        border = BorderStroke(1.dp, BorderLine),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("候选标注清单（共 ${candidateLabels.size} 条）", color = WarnAmber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            candidateLabels.forEachIndexed { idx, item ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "#${idx + 1} ${item.videoSeconds?.let { "${it}s" } ?: "-"} · ${item.approach} · ${item.direction} · ${item.landmarkNote.ifBlank { "-" }}",
                                        color = TextPrimary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(onClick = { container.removeCandidateLabelAt(idx) }) {
                                        Text("删除", color = DangerRed, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { annotateTab = 0 }
                    ) {
                        Text("下一步：去关联视频并提取 ORB 关键帧 →")
                    }
                }
            }
        }
    }

    if (showPcSyncDialog) {
        PcLanSyncDialog(
            onImported = { count ->
                container.candidateLabels.value.firstOrNull()?.let { first ->
                    routeIdInput = first.routeId
                    approachInput = first.approach
                }
                Toast.makeText(context, "已从 PC 导入 $count 条标注", Toast.LENGTH_SHORT).show()
                showPcSyncDialog = false
            },
            importJson = { jsonText -> container.importCandidateLabelsFromJson(jsonText) },
            onDismiss = { showPcSyncDialog = false }
        )
    }
}

@Composable
private fun PcLanSyncDialog(
    importJson: (String) -> Result<Int>,
    onImported: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val phoneIp = remember { PcLanSyncClient.getLocalWifiIpv4() }
    var pcAddressInput by remember { mutableStateOf("") }
    var discoveredList by remember { mutableStateOf<List<DiscoveredPcServer>>(emptyList()) }
    var lanCheck by remember { mutableStateOf<LanCheckResult?>(null) }
    var statusText by remember { mutableStateOf("请先扫描 PC 标注工作台二维码，或点击自动发现局域网 PC。") }
    var showQrScanner by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }

    fun runCheckAndDownload(rawTarget: String, autoImport: Boolean) {
        scope.launch {
            isBusy = true
            statusText = "正在检测局域网连通性..."
            val check = PcLanSyncClient.checkPcConnection(rawTarget)
            lanCheck = check
            statusText = check.message
            if (check.reachable && autoImport) {
                statusText = "同局域网连通，正在下载 PC 标注数据..."
                PcLanSyncClient.fetchLatestLabels(check.labelsUrl).onSuccess { body ->
                    importJson(body).onSuccess { count ->
                        isBusy = false
                        onImported(count)
                        return@launch
                    }.onFailure { err ->
                        statusText = "导入解析失败: ${err.message}"
                    }
                }.onFailure { err ->
                    statusText = "下载失败: ${err.message}"
                }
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
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(14.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("从 PC 标注客户端同步（扫码 / 局域网）", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text("手机本机局域网 IP：${phoneIp ?: "未检测到 Wi-Fi IP"}", color = TextSecondary, fontSize = 12.sp)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                        onClick = { showQrScanner = true }
                    ) {
                        Text("扫 PC 二维码", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                isBusy = true
                                statusText = "正在广播搜索局域网内的 PC 标注客户端..."
                                val found = PcLanSyncClient.discoverPcOnLan()
                                discoveredList = found
                                statusText = if (found.isEmpty()) {
                                    "未自动发现 PC，请确认同一 Wi-Fi 且电脑已运行 tools/pc_studio/server.py（也可直接扫码）。"
                                } else {
                                    "发现 ${found.size} 台 PC 工作台，点击下方即可检测并导入。"
                                }
                                isBusy = false
                            }
                        }
                    ) {
                        Text("自动发现局域网 PC", fontSize = 12.sp)
                    }
                }

                if (discoveredList.isNotEmpty()) {
                    discoveredList.forEach { pc ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CardDark),
                            border = BorderStroke(1.dp, if (pc.sameLan) AccentCyan else BorderLine),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    pcAddressInput = pc.labelsUrl
                                    runCheckAndDownload(pc.labelsUrl, autoImport = true)
                                }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "${pc.appName} (${pc.lanIp}:${pc.port})",
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    text = "${if (pc.sameLan) "同局域网" else "跨网段"} · 已发布 ${pc.latestCount} 条 · 点击直接下载导入",
                                    color = AccentCyan,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = pcAddressInput,
                    onValueChange = { pcAddressInput = it },
                    label = { Text("或手动输入 PC 地址（如 192.168.1.10:8765）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !isBusy && pcAddressInput.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        onClick = { runCheckAndDownload(pcAddressInput, autoImport = false) }
                    ) {
                        Text("检测是否同局域网", fontSize = 12.sp)
                    }
                    Button(
                        enabled = !isBusy && pcAddressInput.isNotBlank(),
                        modifier = Modifier.weight(1f),
                        onClick = { runCheckAndDownload(pcAddressInput, autoImport = true) }
                    ) {
                        Text("下载并导入", fontSize = 12.sp)
                    }
                }

                val statusColor = when {
                    lanCheck?.reachable == true && lanCheck?.sameLan == true -> AccentCyan
                    lanCheck?.reachable == false -> DangerRed
                    else -> WarnAmber
                }
                Text(statusText, color = statusColor, fontSize = 12.sp)

                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("关闭")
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
                    runCheckAndDownload(target.labelsUrl, autoImport = true)
                } else {
                    statusText = "二维码内容不是有效的 PC 地址: $decoded"
                }
            },
            onDismiss = { showQrScanner = false }
        )
    }
}
