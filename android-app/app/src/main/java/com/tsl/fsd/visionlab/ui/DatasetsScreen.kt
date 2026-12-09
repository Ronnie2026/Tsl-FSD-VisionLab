package com.tsl.fsd.visionlab.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.engine.FrameQualitySummary
import com.tsl.fsd.visionlab.engine.FrameSemanticAnalyzer
import com.tsl.fsd.visionlab.engine.YoloDetection
import com.tsl.fsd.visionlab.gateway.PcLanSyncClient
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.recorder.OrbRoutePack
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.AccentGreenBg
import com.tsl.fsd.visionlab.ui.theme.BgDark
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.CardElevated
import com.tsl.fsd.visionlab.ui.theme.DangerRed
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.WarnAmber
import com.tsl.fsd.visionlab.ui.theme.WarnAmberBg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class DatasetDraft(
    val editingPackId: String? = null,
    val name: String = "",
    val approach: String = "南向北",
    val lighting: String = "白天",
    val allowGarageInherit: Boolean = false,
    val videoUri: Uri? = null,
    val videoPathHint: String = "",
    val labels: List<LabelEntry> = emptyList(),
    val labelsOrVideoModified: Boolean = true
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DatasetsScreen(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val datasets by container.orbRoutePacks.collectAsState()
    val scenes by container.scenes.collectAsState()

    var draft by remember { mutableStateOf<DatasetDraft?>(null) }
    var deleteConfirmTarget by remember { mutableStateOf<OrbRoutePack?>(null) }
    var semanticPreviewPack by remember { mutableStateOf<OrbRoutePack?>(null) }
    var showQrScanner by remember { mutableStateOf(false) }

    val activeDraft = draft
    if (activeDraft != null) {
        DatasetEditorView(
            container = container,
            initialDraft = activeDraft,
            onBack = { draft = null }
        )
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 顶部栏：新建数据集 + 扫码导入 PC 预标注
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("数据集管理 (${datasets.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("新建名称、录制视频、标定转向点并保存", color = TextSecondary, fontSize = 11.sp)
                }
                Button(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    onClick = { draft = DatasetDraft() }
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新建数据集", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }

            OutlinedButton(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                onClick = { showQrScanner = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("扫码导入 PC 预标注并新建数据集", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }

            if (datasets.isEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderLine),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "暂无数据集。点击右上角「新建数据集」即可录制视频并标定左右转关键帧。",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            datasets.forEach { ds ->
                val linkedSceneNames = scenes.filter { ds.packId in it.datasetIds }.map { it.name }
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderLine),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ds.displayName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(
                                    text = "${ds.approach} · ${ds.lighting} · ${ds.lens.wireName}${if (ds.allowGarageInherit) " · 支持地库续接" else ""}",
                                    color = AccentCyan,
                                    fontSize = 11.sp
                                )
                            }
                            Row {
                                IconButton(onClick = {
                                    val uri = ds.videoPath.takeIf { it.isNotBlank() }?.let { raw ->
                                        runCatching {
                                            if (raw.startsWith("/")) Uri.fromFile(File(raw)) else Uri.parse(raw)
                                        }.getOrNull()
                                    }
                                    draft = DatasetDraft(
                                        editingPackId = ds.packId,
                                        name = ds.displayName,
                                        approach = ds.approach,
                                        lighting = ds.lighting,
                                        allowGarageInherit = ds.allowGarageInherit,
                                        videoUri = uri,
                                        videoPathHint = ds.videoPath,
                                        labels = ds.labels,
                                        labelsOrVideoModified = false
                                    )
                                }) {
                                    Icon(Icons.Default.Edit, contentDescription = "编辑", tint = AccentCyan)
                                }
                                IconButton(onClick = { deleteConfirmTarget = ds }) {
                                    Icon(Icons.Default.Delete, contentDescription = "删除", tint = DangerRed)
                                }
                            }
                        }

                        Text(
                            text = "特征：${ds.keyframes.size} 关键帧 / ${ds.totalKeypoints()} ORB特征点 · ${ds.dlSummary()} · 触发：${ds.triggerSummary()}",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        if ((!ds.hasDlFeatures() && ds.videoPath.isNotBlank()) || ds.semanticJsonPath.isNotBlank()) {
                            var enriching by remember(ds.packId) { mutableStateOf(false) }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (!ds.hasDlFeatures() && ds.videoPath.isNotBlank()) {
                                    OutlinedButton(
                                        enabled = !enriching,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        onClick = {
                                            enriching = true
                                            container.enrichDatasetWithDlFeatures(ds.packId) { res ->
                                                enriching = false
                                                res.onSuccess { updated ->
                                                    Toast.makeText(
                                                        context,
                                                        "已升级 M5 深度特征: ${updated.dlSummary()}",
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }.onFailure { err ->
                                                    Toast.makeText(context, "补提失败: ${err.message}", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                    ) {
                                        Text(
                                            text = if (enriching) "提取中..." else "补提 M5 深度特征 (VPR/XFeat)",
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                if (ds.semanticJsonPath.isNotBlank()) {
                                    OutlinedButton(
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        onClick = { semanticPreviewPack = ds }
                                    ) {
                                        Text("查看语义/检测 JSON", fontSize = 11.sp, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                        Text(
                            text = if (linkedSceneNames.isEmpty()) {
                                "尚未加入任何场景（可前往「场景」页加入）"
                            } else {
                                "已加入场景：${linkedSceneNames.joinToString("、")}"
                            },
                            color = if (linkedSceneNames.isEmpty()) WarnAmber else AccentCyan,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }

    if (showQrScanner) {
        QrScannerDialog(
            onDismiss = { showQrScanner = false },
            onQrDecoded = { rawText ->
                showQrScanner = false
                val target = PcLanSyncClient.parseQrSyncTarget(rawText)
                if (target == null) {
                    Toast.makeText(context, "未识别到 PC 局域网同步地址", Toast.LENGTH_SHORT).show()
                    return@QrScannerDialog
                }
                scope.launch {
                    val fetched = PcLanSyncClient.fetchLatestLabels(target.labelsUrl)
                    fetched.onSuccess { jsonText ->
                        runCatching { LabelEntry.parseFromJsonString(jsonText) }
                            .onSuccess { imported ->
                                val first = imported.firstOrNull()
                                draft = DatasetDraft(
                                    name = first?.routeId ?: "PC预标注导入",
                                    approach = first?.approach ?: "南向北",
                                    labels = imported,
                                    labelsOrVideoModified = true
                                )
                                Toast.makeText(context, "已导入 ${imported.size} 条 PC 预标注，请选配视频后保存", Toast.LENGTH_LONG).show()
                            }
                            .onFailure { err ->
                                Toast.makeText(context, "预标注 JSON 解析失败: ${err.message}", Toast.LENGTH_SHORT).show()
                            }
                    }.onFailure { err ->
                        Toast.makeText(context, "拉取 PC 数据失败: ${err.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        )
    }

    semanticPreviewPack?.let { target ->
        val jsonText = remember(target.semanticJsonPath) {
            runCatching { File(target.semanticJsonPath).readText() }.getOrElse { "未找到语义/检测标注文件：${target.semanticJsonPath}" }
        }
        AlertDialog(
            onDismissRequest = { semanticPreviewPack = null },
            title = { Text("语义与目标检测标注 (${target.displayName})", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "文件：${target.semanticJsonPath}",
                        color = TextSecondary,
                        fontSize = 10.sp
                    )
                    Surface(
                        color = CardElevated,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, BorderLine),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(8.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = jsonText,
                                color = TextPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                lineHeight = 14.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { semanticPreviewPack = null }) {
                    Text("关闭")
                }
            }
        )
    }

    deleteConfirmTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmTarget = null },
            title = { Text("删除数据集「${target.displayName}」？") },
            text = { Text("删除后将移除该数据集及 ORB 特征文件，并自动从已关联的场景中取消引用。") },
            confirmButton = {
                TextButton(onClick = {
                    container.deleteDataset(target.packId)
                    deleteConfirmTarget = null
                    Toast.makeText(context, "已删除数据集「${target.displayName}」", Toast.LENGTH_SHORT).show()
                }) {
                    Text("确认删除", color = DangerRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmTarget = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DatasetEditorView(
    container: AppContainer,
    initialDraft: DatasetDraft,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var name by remember(initialDraft) { mutableStateOf(initialDraft.name) }
    var approach by remember(initialDraft) { mutableStateOf(initialDraft.approach) }
    var lighting by remember(initialDraft) { mutableStateOf(initialDraft.lighting) }
    var allowGarage by remember(initialDraft) { mutableStateOf(initialDraft.allowGarageInherit) }
    var videoUri by remember(initialDraft) { mutableStateOf(initialDraft.videoUri) }
    var videoPathHint by remember(initialDraft) { mutableStateOf(initialDraft.videoPathHint) }
    var labels by remember(initialDraft) { mutableStateOf(initialDraft.labels) }
    var needReextract by remember(initialDraft) { mutableStateOf(initialDraft.labelsOrVideoModified) }

    var durationSec by remember { mutableFloatStateOf(0f) }
    var sliderSec by remember { mutableFloatStateOf(0f) }
    var isPlaying by remember { mutableStateOf(false) }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var previewFrame by remember { mutableStateOf<ImageBitmap?>(null) }
    var semanticAssistEnabled by remember { mutableStateOf(true) }
    var frameQuality by remember { mutableStateOf<FrameQualitySummary?>(null) }
    var frameDetections by remember { mutableStateOf<List<YoloDetection>>(emptyList()) }
    var datasetPurposeNote by remember(initialDraft) {
        mutableStateOf(
            initialDraft.labels.firstOrNull()?.landmarkNote.orEmpty()
        )
    }
    var saving by remember { mutableStateOf(false) }
    var showRecorderDialog by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    val allScenes by container.scenes.collectAsState()
    var attachSceneIds by remember(initialDraft) { mutableStateOf(emptySet<String>()) }

    BackHandler(enabled = !saving) {
        if (needReextract) {
            showDiscardDialog = true
        } else {
            onBack()
        }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            videoUri = uri
            videoPathHint = uri.toString()
            needReextract = true
        }
    }

    val jsonPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText().orEmpty()
                LabelEntry.parseFromJsonString(text)
            }.onSuccess { imported ->
                labels = labels + imported
                needReextract = true
                Toast.makeText(context, "已叠加 ${imported.size} 条 JSON 标定", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, "JSON 解析失败: ${err.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // 读取视频总时长
    LaunchedEffect(videoUri) {
        val uri = videoUri ?: run {
            durationSec = 0f
            previewFrame = null
            return@LaunchedEffect
        }
        val dur = withContext(Dispatchers.IO) {
            runCatching {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(context, uri)
                    val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    (ms / 1000f).coerceAtLeast(1f)
                } finally {
                    runCatching { r.release() }
                }
            }.getOrDefault(0f)
        }
        durationSec = dur
        if (sliderSec > dur) sliderSec = 0f
    }

    // 播放期间同步进度滑块
    LaunchedEffect(isPlaying, videoUri) {
        if (!isPlaying) return@LaunchedEffect
        while (isPlaying) {
            val posMs = videoViewRef?.currentPosition ?: -1
            if (posMs >= 0) {
                sliderSec = (posMs / 1000f).coerceIn(0f, durationSec.coerceAtLeast(1f))
            }
            delay(150L)
        }
    }

    // 暂停时按时间抽帧预览（防抖 120ms）
    val quantizedTenthSec = (sliderSec * 5f).toInt()
    LaunchedEffect(videoUri, quantizedTenthSec, isPlaying, semanticAssistEnabled) {
        if (isPlaying) return@LaunchedEffect
        val uri = videoUri ?: return@LaunchedEffect
        if (durationSec <= 0f) return@LaunchedEffect
        delay(120L)
        val analyzed = withContext(Dispatchers.IO) {
            val bmp = runCatching {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(context, uri)
                    val timeUs = (sliderSec * 1_000_000f).toLong()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        r.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 640, 360)
                    } else {
                        r.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                } finally {
                    runCatching { r.release() }
                }
            }.getOrNull()
            if (bmp == null) {
                Triple(null, null, emptyList<YoloDetection>())
            } else if (semanticAssistEnabled) {
                val (q, dets) = FrameSemanticAnalyzer.analyzeBitmap(
                    bitmap = bmp,
                    orbEngine = container.orbEngine,
                    onnxEngine = container.onnxVisualEngine,
                    includeSemanticBoxes = true
                )
                Triple(bmp.asImageBitmap(), q, dets)
            } else {
                Triple(bmp.asImageBitmap(), null, emptyList())
            }
        }
        previewFrame = analyzed.first
        frameQuality = analyzed.second
        frameDetections = analyzed.third
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 顶部返回与标题
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = AccentCyan)
            }
            Text(
                text = if (initialDraft.editingPackId == null) "新建标定数据集" else "编辑数据集",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp
            )
        }

        // 1. 数据集名称与属性
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. 数据集名称与环境属性", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("数据集名称（如：小区东门左转）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = datasetPurposeNote,
                    onValueChange = { datasetPurposeNote = it },
                    label = { Text("用途备注（可选，说明此数据集适用的场景/路段）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = approach,
                    onValueChange = { approach = it },
                    label = { Text("来向说明") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("南向北", "北向南", "进地库", "出地库").forEach { opt ->
                        FilterChip(selected = approach == opt, onClick = { approach = opt }, label = { Text(opt, fontSize = 11.sp) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("白天", "阴天", "夜间", "地库弱光").forEach { opt ->
                        FilterChip(selected = lighting == opt, onClick = { lighting = opt }, label = { Text(opt, fontSize = 11.sp) })
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("地库失锁允许视觉续接", color = TextSecondary, fontSize = 12.sp)
                    Switch(checked = allowGarage, onCheckedChange = { allowGarage = it })
                }
            }
        }

        // 2. 录制或选择视频
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("2. 录制或导入视频", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        onClick = { showRecorderDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FiberManualRecord, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("录制视频", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        onClick = { videoPicker.launch(arrayOf("video/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.VideoFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("选已有视频", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
                Text(
                    text = if (videoUri != null) {
                        "已选视频：${videoPathHint.takeLast(36)} · 时长 ${"%.1f".format(durationSec)}s"
                    } else {
                        "尚未选择视频，请录制新视频或选择手机已有视频"
                    },
                    color = if (videoUri != null) AccentCyan else WarnAmber,
                    fontSize = 11.sp
                )
            }
        }

        // 3. 标定视频
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "3. 标定视频关键点 (${labels.size})",
                        color = AccentCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        onClick = { jsonPicker.launch("application/json") }
                    ) {
                        Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("导入 JSON", fontSize = 11.sp, maxLines = 1, softWrap = false)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("开启辅助语义与帧质识别", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text("预览实时提示清晰度/地标框，保存时双份导出序列包 + 语义/检测 JSON", color = TextSecondary, fontSize = 10.sp)
                    }
                    Switch(checked = semanticAssistEnabled, onCheckedChange = { semanticAssistEnabled = it })
                }

                if (videoUri != null && durationSec > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(185.dp)
                            .background(Color.Black, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isPlaying) {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        setVideoURI(videoUri)
                                        setOnPreparedListener { mp ->
                                            mp.isLooping = false
                                            seekTo((sliderSec * 1000f).toInt())
                                            start()
                                        }
                                        setOnCompletionListener {
                                            isPlaying = false
                                        }
                                        videoViewRef = this
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            val img = previewFrame
                            if (img != null) {
                                Image(
                                    bitmap = img,
                                    contentDescription = "视频帧预览",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (semanticAssistEnabled && frameDetections.isNotEmpty()) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        frameDetections.forEach { det ->
                                            val bw = det.width * size.width
                                            val bh = det.height * size.height
                                            val left = (det.cx * size.width - bw * 0.5f).coerceIn(0f, size.width)
                                            val top = (det.cy * size.height - bh * 0.5f).coerceIn(0f, size.height)
                                            drawRect(
                                                color = if (det.classId >= 0) Color(0xFF00E5FF) else Color(0xFFFFB300),
                                                topLeft = Offset(left, top),
                                                size = Size(bw, bh),
                                                style = Stroke(width = 3f)
                                            )
                                        }
                                    }
                                }
                            } else {
                                Text("点击下方「播放」或拖动滑块预览", color = TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }

                    if (semanticAssistEnabled && !isPlaying && frameQuality != null) {
                        val fq = frameQuality!!
                        val detHint = if (frameDetections.isNotEmpty()) {
                            " · 识别框:${frameDetections.joinToString("/") { it.label }}"
                        } else {
                            ""
                        }
                        Text(
                            text = "${fq.qualitySummaryZh}$detHint",
                            color = if (fq.suitableForKeypoint) AccentCyan else WarnAmber,
                            fontSize = 11.sp
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("当前时间：${"%.1f".format(sliderSec)}s", color = AccentCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("总长：${"%.1f".format(durationSec)}s", color = TextSecondary, fontSize = 12.sp)
                    }

                    Slider(
                        value = sliderSec,
                        onValueChange = {
                            isPlaying = false
                            sliderSec = it
                        },
                        valueRange = 0f..durationSec
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            onClick = { isPlaying = !isPlaying },
                            modifier = Modifier.weight(1.2f)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isPlaying) "暂停" else "播放", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            onClick = {
                                isPlaying = false
                                sliderSec = (sliderSec - 0.5f).coerceIn(0f, durationSec)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("-0.5s", fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            onClick = {
                                isPlaying = false
                                sliderSec = (sliderSec + 0.5f).coerceIn(0f, durationSec)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("+0.5s", fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                    }

                    Text("方式 A · 播放或拖动到路口瞬间直接打点：", color = TextSecondary, fontSize = 11.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "左转" to CommandType.LEFT_TURN,
                            "右转" to CommandType.RIGHT_TURN,
                            "直行" to CommandType.STRAIGHT,
                            "过渡地标" to CommandType.NONE
                        ).forEach { (btnLabel, cmd) ->
                            Button(
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = {
                                    val secRounded = (sliderSec * 10f).toInt() / 10.0
                                    val entry = LabelEntry(
                                        sessionId = "dataset_editor",
                                        routeId = name.trim().ifBlank { "dataset" },
                                        scenario = "road_recording",
                                        lens = container.selectedLens.value.wireName,
                                        approach = approach,
                                        videoSeconds = secRounded,
                                        replayStep = null,
                                        direction = cmd.labelZh,
                                        command = cmd.wireName,
                                        leadTimeMs = 2500,
                                        landmarkNote = datasetPurposeNote.trim(),
                                        state = "candidate"
                                    )
                                    labels = (labels + entry).sortedBy { it.videoSeconds ?: 0.0 }
                                    needReextract = true
                                }
                            ) {
                                Text("+ $btnLabel", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }

                    Text("方式 B · 整段视频就是单一动作（免逐帧，一键自动抽帧）：", color = TextSecondary, fontSize = 11.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "整段→左转" to CommandType.LEFT_TURN,
                            "整段→右转" to CommandType.RIGHT_TURN,
                            "整段→直行" to CommandType.STRAIGHT
                        ).forEach { (btnLabel, cmd) ->
                            OutlinedButton(
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                onClick = {
                                    val route = name.trim().ifBlank { "dataset" }
                                    val lensWire = container.selectedLens.value.wireName
                                    val note = datasetPurposeNote.trim()
                                    val t1 = ((durationSec * 0.25f) * 10f).toInt() / 10.0
                                    val t2 = ((durationSec * 0.55f) * 10f).toInt() / 10.0
                                    val t3 = ((durationSec * 0.78f) * 10f).toInt() / 10.0
                                    labels = listOf(t1 to CommandType.NONE, t2 to CommandType.NONE, t3 to cmd)
                                        .distinctBy { it.first }
                                        .map { (sec, c) ->
                                            LabelEntry(
                                                sessionId = "dataset_auto_seq",
                                                routeId = route,
                                                scenario = "road_recording",
                                                lens = lensWire,
                                                approach = approach,
                                                videoSeconds = sec,
                                                replayStep = null,
                                                direction = c.labelZh,
                                                command = c.wireName,
                                                leadTimeMs = 2500,
                                                landmarkNote = note,
                                                state = "candidate"
                                            )
                                        }
                                    needReextract = true
                                    Toast.makeText(context, "已自动生成 ${labels.size} 个序列关键点", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text(btnLabel, fontSize = 11.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                } else {
                    Text("选择或录制视频后，可直接播放视频打点或一键整段自动抽帧。", color = TextSecondary, fontSize = 11.sp)
                }

                // 智能打标体检提醒
                val (healthOk, healthMsg) = remember(labels, durationSec) {
                    evaluateLabelHealth(labels, durationSec)
                }
                Surface(
                    color = if (healthOk) AccentGreenBg else WarnAmberBg,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, if (healthOk) AccentCyan else WarnAmber),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = healthMsg,
                        color = if (healthOk) AccentCyan else WarnAmber,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }

                if (labels.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        labels.forEachIndexed { idx, entry ->
                            Surface(
                                color = CardElevated,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, BorderLine),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        entry.videoSeconds?.let { sec ->
                                            if (sec.toFloat() <= durationSec) sliderSec = sec.toFloat()
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "@ ${"%.1f".format(entry.videoSeconds ?: 0.0)}s · ${entry.direction}${if (entry.landmarkNote.isNotBlank()) " · ${entry.landmarkNote}" else ""}",
                                        color = TextPrimary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        modifier = Modifier.size(36.dp),
                                        onClick = {
                                            labels = labels.toMutableList().apply { removeAt(idx) }
                                            needReextract = true
                                        }
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "删除标定", tint = DangerRed, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. 保存操作
        if (allScenes.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.dp, BorderLine),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("保存后顺手加入场景（可选）", color = TextSecondary, fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        allScenes.forEach { sc ->
                            val selected = sc.sceneId in attachSceneIds
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    attachSceneIds = if (selected) attachSceneIds - sc.sceneId else attachSceneIds + sc.sceneId
                                },
                                label = { Text(sc.name, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }

        if (initialDraft.editingPackId != null && !needReextract) {
            OutlinedButton(
                enabled = !saving && name.trim().isNotEmpty(),
                onClick = {
                    val updated = container.updateDatasetMetadata(
                        packId = initialDraft.editingPackId,
                        newName = name.trim(),
                        approach = approach,
                        lighting = lighting,
                        allowGarageInherit = allowGarage
                    )
                    if (updated != null) {
                        if (attachSceneIds.isNotEmpty()) {
                            allScenes.filter { it.sceneId in attachSceneIds }.forEach { sc ->
                                if (updated.packId !in sc.datasetIds) {
                                    container.updateSceneDatasets(sc.sceneId, sc.datasetIds + updated.packId)
                                }
                            }
                        }
                        Toast.makeText(context, "已保存数据集信息", Toast.LENGTH_SHORT).show()
                        onBack()
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("仅保存名称与属性")
            }
        }

        Button(
            enabled = !saving && name.trim().isNotEmpty() && videoUri != null && labels.isNotEmpty(),
            onClick = {
                val targetUri = videoUri ?: return@Button
                saving = true
                container.saveDataset(
                    existingPackId = initialDraft.editingPackId,
                    datasetName = name.trim(),
                    videoUri = targetUri,
                    videoPathHint = videoPathHint,
                    labels = labels,
                    approach = approach,
                    lighting = lighting,
                    allowGarageInherit = allowGarage,
                    attachSceneIds = attachSceneIds.toList(),
                    enableSemanticExport = semanticAssistEnabled
                ) { res ->
                    saving = false
                    res.onSuccess { pack ->
                        val extra = if (pack.semanticJsonPath.isNotBlank()) " + 语义/检测JSON" else ""
                        Toast.makeText(
                            context,
                            "保存成功：${pack.displayName} (${pack.keyframes.size} 关键帧$extra)",
                            Toast.LENGTH_LONG
                        ).show()
                        onBack()
                    }.onFailure { err ->
                        Toast.makeText(context, "保存失败：${err.message}", Toast.LENGTH_LONG).show()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            if (saving) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.height(18.dp).width(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("正在提取视觉特征并保存...")
            } else {
                Text("提取视觉特征 (ORB+XFeat+VPR) 并保存")
            }
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("放弃当前未保存改动？") },
            text = { Text("当前录制/标定的变更尚未保存，返回后将不会写入数据集。") },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardDialog = false
                    onBack()
                }) {
                    Text("放弃并返回", color = DangerRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("继续编辑")
                }
            }
        )
    }

    if (showRecorderDialog) {
        VideoRecorderDialog(
            outputFile = remember(name) { container.createDatasetVideoOutputFile(name.ifBlank { "dataset" }) },
            onDismiss = { showRecorderDialog = false },
            onRecorded = { file, marks ->
                videoUri = Uri.fromFile(file)
                videoPathHint = file.absolutePath
                if (marks.isNotEmpty()) {
                    val route = name.trim().ifBlank { "dataset" }
                    val lensWire = container.selectedLens.value.wireName
                    val note = datasetPurposeNote.trim()
                    val newEntries = marks.map { (sec, cmd) ->
                        LabelEntry(
                            sessionId = "in_car_record",
                            routeId = route,
                            scenario = "road_recording",
                            lens = lensWire,
                            approach = approach,
                            videoSeconds = sec,
                            replayStep = null,
                            direction = cmd.labelZh,
                            command = cmd.wireName,
                            leadTimeMs = 2500,
                            landmarkNote = note,
                            state = "candidate"
                        )
                    }
                    labels = (labels + newEntries).sortedBy { it.videoSeconds ?: 0.0 }
                }
                needReextract = true
                showRecorderDialog = false
                val msg = if (marks.isNotEmpty()) {
                    "录制完成并已自动带入 ${marks.size} 个车内打点，可直接保存"
                } else {
                    "视频录制完成，可点「整段→左/右转」或播放打点"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        )
    }
}

internal fun evaluateLabelHealth(labels: List<LabelEntry>, durationSec: Float): Pair<Boolean, String> {
    if (labels.isEmpty()) {
        return false to "尚未打点：单弯可直接点「整段→左转/右转」；多路口请播放视频，在转弯前 2~3 秒点对应方向。"
    }
    val sorted = labels.sortedBy { it.videoSeconds ?: 0.0 }
    val hasTrigger = sorted.any {
        it.command != CommandType.NONE.wireName && it.command != CommandType.CANCEL.wireName
    }
    if (!hasTrigger) {
        return false to "⚠️ 当前仅含过渡地标，请在转弯前 2~3 秒补标「左转 / 右转 / 直行」，否则经过时不会播报。"
    }
    if (sorted.size == 1) {
        val sec = sorted.first().videoSeconds ?: 0.0
        if (sec < 2.0) {
            return false to "⚠️ 唯一标点在 ${"%.1f".format(sec)}s（2 秒内），系统无法自动向前补全前置帧，请在前段补 1 个「过渡地标」或改用「整段→…」。"
        }
        return true to "✓ 已标 1 个触发点（保存时将自动向前 2 秒抽取前置过渡帧）；也可手动再补 1 个「过渡地标」更稳。"
    }
    var maxGap = 0.0
    for (i in 1 until sorted.size) {
        val prev = sorted[i - 1].videoSeconds ?: 0.0
        val cur = sorted[i].videoSeconds ?: 0.0
        val gap = cur - prev
        if (gap > maxGap) maxGap = gap
    }
    if (maxGap > 5.0) {
        return false to "⚠️ 相邻标点最大间隔 ${"%.1f".format(maxGap)}s（超过 5 秒时序窗口），行车经过可能断开序列，建议在中间补 1 个「过渡地标」。"
    }
    val lastSec = sorted.last().videoSeconds ?: 0.0
    if (durationSec > 2f && (durationSec - lastSec) < 0.8) {
        return false to "💡 最后一个标点太靠近视频结尾（距结束不足 0.8s），若此时车已开始转弯，建议提前 1~2 秒在直行逼近段打点。"
    }
    return true to "✓ 标定结构健康：${sorted.size} 个连续关键点（最大间隔 ${"%.1f".format(maxGap)}s ≤ 5s），可直接保存并开「纯视觉」验证。"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoRecorderDialog(
    outputFile: File,
    onDismiss: () -> Unit,
    onRecorded: (File, List<Pair<Double, CommandType>>) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPerm = granted
    }

    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var videoCaptureRef by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var recordStartMs by remember { mutableStateOf(0L) }
    var recordedMarks by remember { mutableStateOf<List<Pair<Double, CommandType>>>(emptyList()) }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            elapsedSec = 0
            while (isRecording) {
                delay(1000L)
                elapsedSec++
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeRecording?.stop() }
            runCatching { cameraProviderRef?.unbindAll() }
        }
    }

    Dialog(
        onDismissRequest = {
            if (!isRecording) onDismiss()
        },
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
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("录制数据集视频", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .background(Color.Black, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (hasCameraPerm) {
                        AndroidView(
                            factory = { ctx ->
                                val previewView = PreviewView(ctx)
                                val future = ProcessCameraProvider.getInstance(ctx)
                                future.addListener({
                                    runCatching {
                                        val provider = future.get()
                                        cameraProviderRef = provider
                                        val preview = Preview.Builder().build().also {
                                            it.setSurfaceProvider(previewView.surfaceProvider)
                                        }
                                        val recorder = Recorder.Builder()
                                            .setQualitySelector(QualitySelector.from(Quality.HD))
                                            .build()
                                        val vc = VideoCapture.withOutput(recorder)
                                        videoCaptureRef = vc
                                        provider.unbindAll()
                                        provider.bindToLifecycle(
                                            lifecycleOwner,
                                            CameraSelector.DEFAULT_BACK_CAMERA,
                                            preview,
                                            vc
                                        )
                                    }.onFailure { err ->
                                        AppLogManager.e("VideoRecorderDialog", "录像相机绑定失败", err)
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                previewView
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("需要相机权限以录制视频", color = TextSecondary, fontSize = 13.sp)
                            Button(onClick = { permLauncher.launch(Manifest.permission.CAMERA) }) {
                                Text("授予相机权限")
                            }
                        }
                    }
                    if (isRecording) {
                        Surface(
                            color = DangerRed,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = "● REC ${elapsedSec}s" + if (recordedMarks.isNotEmpty()) " · 已打点 ${recordedMarks.size}" else "",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (isRecording) {
                    Text(
                        text = "车内快捷打点（可选）：接近路口时顺手点一下，录完直接带入标定",
                        color = AccentCyan,
                        fontSize = 11.sp
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "记:过渡" to CommandType.NONE,
                            "记:左转" to CommandType.LEFT_TURN,
                            "记:右转" to CommandType.RIGHT_TURN,
                            "记:直行" to CommandType.STRAIGHT
                        ).forEach { (btnLabel, cmd) ->
                            OutlinedButton(
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                onClick = {
                                    val sec = (((System.currentTimeMillis() - recordStartMs).coerceAtLeast(100L)) / 100.0).toInt() / 10.0
                                    recordedMarks = recordedMarks + (sec to cmd)
                                    Toast.makeText(context, "已记录 ${btnLabel.removePrefix("记:")} @ ${sec}s", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text(btnLabel, fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        enabled = !isRecording,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("取消")
                    }
                    Button(
                        enabled = hasCameraPerm && videoCaptureRef != null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRecording) DangerRed else AccentCyan,
                            contentColor = if (isRecording) Color.White else Color(0xFF071B17)
                        ),
                        onClick = {
                            if (!isRecording) {
                                val vc = videoCaptureRef ?: return@Button
                                val opts = FileOutputOptions.Builder(outputFile).build()
                                recordedMarks = emptyList()
                                recordStartMs = System.currentTimeMillis()
                                isRecording = true
                                activeRecording = vc.output
                                    .prepareRecording(context, opts)
                                    .start(ContextCompat.getMainExecutor(context)) { ev ->
                                        if (ev is VideoRecordEvent.Finalize) {
                                            isRecording = false
                                            if (ev.hasError()) {
                                                AppLogManager.e("VideoRecorderDialog", "录像结束异常: ${ev.error}")
                                                Toast.makeText(context, "录制失败: ${ev.error}", Toast.LENGTH_SHORT).show()
                                            } else {
                                                onRecorded(outputFile, recordedMarks)
                                            }
                                        }
                                    }
                            } else {
                                activeRecording?.stop()
                                activeRecording = null
                            }
                        },
                        modifier = Modifier.weight(1.5f)
                    ) {
                        Icon(if (isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(if (isRecording) "停止并采用" else "开始录制")
                    }
                }
            }
        }
    }
}
