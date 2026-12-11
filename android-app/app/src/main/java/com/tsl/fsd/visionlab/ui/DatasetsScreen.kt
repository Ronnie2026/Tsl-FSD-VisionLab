package com.tsl.fsd.visionlab.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.tsl.fsd.visionlab.model.VoiceMemoEntry
import com.tsl.fsd.visionlab.recorder.OrbRoutePack
import com.tsl.fsd.visionlab.recorder.SceneRecord
import com.tsl.fsd.visionlab.recorder.DatasetCapture
import com.tsl.fsd.visionlab.recorder.VoiceMemoRecognizer
import com.tsl.fsd.visionlab.sensor.OrientationSensorHelper
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.AccentGreenBg
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.CardElevated
import com.tsl.fsd.visionlab.ui.theme.DangerRed
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.WarnAmber
import com.tsl.fsd.visionlab.ui.theme.WarnAmberBg
import com.tsl.fsd.visionlab.ui.theme.glassSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
private val datasetFrameDispatcher = Dispatchers.IO.limitedParallelism(1)

private data class CaptureExportAction(val busy: Boolean, val launch: (File) -> Unit)

@Composable
private fun rememberCaptureExport(): CaptureExportAction {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingDirectory by rememberSaveable { mutableStateOf<String?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val directory = pendingDirectory?.let(::File)
        pendingDirectory = null
        if (uri != null && directory != null) {
            exporting = true
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { DatasetCapture.export(context, directory, uri) }
                }
                exporting = false
                Toast.makeText(context, if (result.isSuccess) "采集包已导出" else "导出失败，可重试", Toast.LENGTH_SHORT).show()
            }
        }
    }
    return CaptureExportAction(exporting) { directory ->
        pendingDirectory = directory.absolutePath
        picker.launch("${directory.name}.zip")
    }
}

private data class DatasetDraft(
    val editingPackId: String? = null,
    val name: String = "",
    val approach: String = "南向北",
    val lighting: String = "白天",
    val allowGarageInherit: Boolean = false,
    val videoUri: Uri? = null,
    val videoPathHint: String = "",
    val labels: List<LabelEntry> = emptyList(),
    val labelsOrVideoModified: Boolean = true,
    val recordingScene: SceneRecord? = null
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DatasetsScreen(
    container: AppContainer,
    recordingScene: SceneRecord? = null,
    onExit: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val datasets by container.orbRoutePacks.collectAsState()
    val scenes by container.scenes.collectAsState()

    var draft by remember(recordingScene) {
        mutableStateOf(recordingScene?.let {
            DatasetDraft(name = "${it.name}路线", recordingScene = it)
        })
    }
    var deleteConfirmTarget by remember { mutableStateOf<OrbRoutePack?>(null) }
    var semanticPreviewPack by remember { mutableStateOf<OrbRoutePack?>(null) }
    var showQrScanner by remember { mutableStateOf(false) }
    var captureBundles by remember { mutableStateOf<List<File>?>(null) }
    val captureExport = rememberCaptureExport()

    val activeDraft = draft
    if (activeDraft != null) {
        DatasetEditorView(
            container = container,
            initialDraft = activeDraft,
            onBack = {
                if (recordingScene != null) onExit() else draft = null
            }
        )
    } else {
        BackHandler(onBack = onExit)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 5.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 顶部栏：新建数据集 + 扫码导入 PC 预标注
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    TextButton(onClick = onExit) { Text("返回路线") }
                    Text("路线样本库", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 25.sp)
                    Text("${datasets.size} 个样本", color = TextSecondary, fontSize = 12.sp)
                }
                Button(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    onClick = { draft = DatasetDraft() }
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新建样本", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }

            OutlinedButton(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                onClick = { showQrScanner = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("扫码导入 PC 标注", fontSize = 13.sp)
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        captureBundles = withContext(Dispatchers.IO) { DatasetCapture.listBundles(context) }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("已录采集包")
            }

            if (datasets.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 44.dp, horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.VideoFile, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(30.dp))
                    Text("还没有数据集", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text(
                        text = "新建后可录制视频、标记路线提示。",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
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

    captureBundles?.let { bundles ->
        AlertDialog(
            onDismissRequest = { if (!captureExport.busy) captureBundles = null },
            title = { Text("已录采集包") },
            text = {
                if (bundles.isEmpty()) {
                    Text("完成一次录像后即可在这里导出。")
                } else {
                    Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                        bundles.forEach { directory ->
                            TextButton(
                                enabled = !captureExport.busy,
                                onClick = { captureExport.launch(directory) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(directory.name)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !captureExport.busy, onClick = { captureBundles = null }) {
                    Text(if (captureExport.busy) "正在导出…" else "关闭")
                }
            }
        )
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
    val captureDirectory = remember(videoUri) {
        videoUri?.takeIf { it.scheme == "file" }?.path?.let { DatasetCapture.bundleDirectory(context, File(it)) }
    }
    val captureExport = rememberCaptureExport()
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
    var showRecorderDialog by remember(initialDraft) { mutableStateOf(initialDraft.recordingScene != null) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var voiceMemos by remember(initialDraft) { mutableStateOf<List<VoiceMemoEntry>>(emptyList()) }
    val allScenes by container.scenes.collectAsState()
    var attachSceneIds by remember(initialDraft) {
        mutableStateOf(setOfNotNull(initialDraft.recordingScene?.sceneId))
    }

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
    LaunchedEffect(videoUri, quantizedTenthSec, isPlaying, semanticAssistEnabled, showRecorderDialog, saving) {
        if (isPlaying || showRecorderDialog || saving) return@LaunchedEffect
        val uri = videoUri ?: return@LaunchedEffect
        if (durationSec <= 0f) return@LaunchedEffect
        delay(120L)
        val analyzed = withContext(datasetFrameDispatcher) {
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
            if (!isActive) {
                bmp?.recycle()
                ensureActive()
            }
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
                text = when {
                    initialDraft.recordingScene != null -> "${initialDraft.recordingScene.name} · 路线标记"
                    initialDraft.editingPackId == null -> "新建路线样本"
                    else -> "编辑路线样本"
                },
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
                Text("数据集信息", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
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
                Text("视频", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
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
                if (captureDirectory != null) {
                    OutlinedButton(
                        enabled = !captureExport.busy,
                        onClick = { captureExport.launch(captureDirectory) }
                    ) {
                        Text(if (captureExport.busy) "正在导出…" else "导出采集包")
                    }
                }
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
                                modifier = Modifier.fillMaxSize(),
                                onReset = null,
                                onRelease = { player ->
                                    player.setOnPreparedListener(null)
                                    player.setOnCompletionListener(null)
                                    player.stopPlayback()
                                    if (videoViewRef === player) videoViewRef = null
                                }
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

                    // 🎤 语音备注书签：录制时口述的备注，点击直接跳转对应画面（长视频免逐帧回看）
                    if (voiceMemos.isNotEmpty()) {
                        Text(
                            text = "🎤 语音备注书签（${voiceMemos.size} 条，点击跳转；识别出方向的备注可一键转标定点）：",
                            color = AccentCyan,
                            fontSize = 11.sp
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            voiceMemos.sortedBy { it.videoSeconds }.forEach { memo ->
                                val suggested = runCatching { CommandType.valueOf(memo.suggestedCommand) }
                                    .getOrElse { CommandType.NONE }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Surface(
                                        color = CardElevated,
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, if (suggested != CommandType.NONE) AccentCyan else BorderLine),
                                        modifier = Modifier.clickable {
                                            isPlaying = false
                                            sliderSec = memo.videoSeconds.toFloat().coerceIn(0f, durationSec.coerceAtLeast(1f))
                                        }
                                    ) {
                                        Text(
                                            text = "🎤${"%.1f".format(memo.videoSeconds)}s ${memo.text.take(12)}",
                                            color = TextPrimary,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                    if (suggested != CommandType.NONE) {
                                        TextButton(
                                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                            onClick = {
                                                val entry = LabelEntry(
                                                    sessionId = "voice_memo",
                                                    routeId = name.trim().ifBlank { "dataset" },
                                                    scenario = "road_recording",
                                                    lens = container.selectedLens.value.wireName,
                                                    approach = approach,
                                                    videoSeconds = (memo.videoSeconds * 10f).toInt() / 10.0,
                                                    replayStep = null,
                                                    direction = suggested.labelZh,
                                                    command = suggested.wireName,
                                                    leadTimeMs = 2500,
                                                    landmarkNote = memo.text,
                                                    state = "candidate"
                                                )
                                                labels = (labels + entry).sortedBy { it.videoSeconds ?: 0.0 }
                                                needReextract = true
                                                Toast.makeText(context, "已按语音备注加入「${suggested.labelZh}」标定点 @ ${memo.videoSeconds}s", Toast.LENGTH_SHORT).show()
                                            }
                                        ) {
                                            Text("+${suggested.labelZh}", fontSize = 10.sp, color = AccentCyan)
                                        }
                                    }
                                }
                            }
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
        if (allScenes.isNotEmpty() && initialDraft.recordingScene == null) {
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
                    enableSemanticExport = semanticAssistEnabled,
                    voiceMemos = voiceMemos
                ) { res ->
                    saving = false
                    res.onSuccess { pack ->
                        Toast.makeText(
                            context,
                            initialDraft.recordingScene?.let { "路线已保存到「${it.name}」" }
                                ?: "路线样本已保存：${pack.displayName}",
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
                Text("正在保存路线样本…")
            } else {
                Text(if (initialDraft.recordingScene != null) "保存到${initialDraft.recordingScene.name}" else "保存路线样本")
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
            newOutputFile = { container.createDatasetVideoOutputFile(name.ifBlank { "dataset" }) },
            onDismiss = { showRecorderDialog = false },
            onRecorded = { file, marks, memos ->
                videoUri = Uri.fromFile(file)
                videoPathHint = file.absolutePath
                voiceMemos = memos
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
                val msg = buildString {
                    append(if (marks.isNotEmpty()) {
                        "录制完成并已自动带入 ${marks.size} 个车内打点，可直接保存"
                    } else {
                        "视频录制完成，可点「整段→左/右转」或播放打点"
                    })
                    if (memos.isNotEmpty()) append("；🎤 语音备注 ${memos.size} 条已生成回放书签")
                }
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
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

private enum class RecordingAudioMode(val label: String) {
    VOICE_MEMOS("语音备注"),
    ORIGINAL_AUDIO("录制原声"),
    SILENT("无声")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoRecorderDialog(
    newOutputFile: () -> File,
    onDismiss: () -> Unit,
    onRecorded: (File, List<Pair<Double, CommandType>>, List<VoiceMemoEntry>) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewHeight = (LocalConfiguration.current.screenHeightDp * 0.39f).coerceIn(150f, 322f).dp

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var hasMicPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var audioMode by remember { mutableStateOf(RecordingAudioMode.VOICE_MEMOS) }
    var captureWifi by remember { mutableStateOf(false) }
    var captureBle by remember { mutableStateOf(false) }
    val locationPermissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    var hasPreciseLocation by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED)
    }
    val sensorPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasPreciseLocation = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }
    val micPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasMicPerm = granted
    }
    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPerm = granted
        if (granted && !hasMicPerm && audioMode != RecordingAudioMode.SILENT) {
            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var videoCaptureRef by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var activeCapture by remember { mutableStateOf<DatasetCapture?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var isFinalizing by remember { mutableStateOf(false) }
    var dialogActive by remember { mutableStateOf(true) }
    var recordingError by remember { mutableStateOf<String?>(null) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var recordedMarks by remember { mutableStateOf<List<Pair<Long, CommandType>>>(emptyList()) }

    // 采集端水平/垂直姿态（录制前调平 + 录制中十字参考线）
    val orientationHelper = remember { OrientationSensorHelper(context) }
    val attitude by orientationHelper.attitude.collectAsState()
    DisposableEffect(Unit) {
        orientationHelper.start()
        onDispose { orientationHelper.stop() }
    }

    // 录制阶段语音备注自动识别
    val voiceMemoHelper = remember { VoiceMemoRecognizer(context) }
    val memoStatus by voiceMemoHelper.statusText.collectAsState()
    val memoPartial by voiceMemoHelper.partialText.collectAsState()
    val memoList by voiceMemoHelper.memos.collectAsState()
    DisposableEffect(Unit) {
        onDispose { voiceMemoHelper.stop() }
    }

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
            dialogActive = false
            activeCapture?.abort()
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
        Box(
            modifier = Modifier
                .widthIn(max = 540.dp)
                .fillMaxWidth()
                .padding(14.dp)
                .glassSurface(radius = 29.dp, elevation = 16.dp)
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("录制视频", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 23.sp)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(previewHeight)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    if (hasCameraPerm) {
                        AndroidView(
                            factory = { ctx ->
                                val previewView = PreviewView(ctx).apply {
                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                }
                                val future = ProcessCameraProvider.getInstance(ctx)
                                future.addListener({
                                    if (!dialogActive) return@addListener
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
                                        provider.unbindAll()
                                        provider.bindToLifecycle(
                                            lifecycleOwner,
                                            CameraSelector.DEFAULT_BACK_CAMERA,
                                            preview,
                                            vc
                                        )
                                        videoCaptureRef = vc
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
                            Button(onClick = { cameraPermLauncher.launch(Manifest.permission.CAMERA) }) {
                                Text("授予相机权限")
                            }
                        }
                    }

                    // 十字参考线 + 调平指示（录制前与录制中常显）
                    if (hasCameraPerm) {
                        val levelColor = if (attitude.isLevel) AccentCyan else WarnAmber
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            // 中心点 + 圆环
                            drawCircle(color = levelColor, radius = 4f, center = Offset(cx, cy), style = Stroke(width = 3f))
                            drawCircle(color = levelColor, radius = 16f, center = Offset(cx, cy), style = Stroke(width = 2.5f))
                            // 中心十字（与圆环留间隙）
                            drawLine(levelColor, Offset(cx - 40f, cy), Offset(cx - 24f, cy), strokeWidth = 2.5f)
                            drawLine(levelColor, Offset(cx + 24f, cy), Offset(cx + 40f, cy), strokeWidth = 2.5f)
                            drawLine(levelColor, Offset(cx, cy - 40f), Offset(cx, cy - 24f), strokeWidth = 2.5f)
                            drawLine(levelColor, Offset(cx, cy + 24f), Offset(cx, cy + 40f), strokeWidth = 2.5f)
                            // 水平气泡线：随 roll 倾角左右偏移（±15° 满偏）
                            val rollOffset = (attitude.rollDeg / 15f).coerceIn(-1f, 1f) * 56f
                            val bubbleY = cy + 64f
                            drawLine(
                                levelColor,
                                Offset(cx - 56f + rollOffset, bubbleY),
                                Offset(cx + 56f + rollOffset, bubbleY),
                                strokeWidth = 3f
                            )
                            drawLine(Color.White.copy(alpha = 0.4f), Offset(cx - 56f, bubbleY), Offset(cx + 56f, bubbleY), strokeWidth = 1f)
                            // 四角取景框
                            val inset = 18f
                            val len = 26f
                            val corners = listOf(
                                Offset(inset, inset) to Offset(inset + len, inset),
                                Offset(inset, inset) to Offset(inset, inset + len),
                                Offset(size.width - inset, inset) to Offset(size.width - inset - len, inset),
                                Offset(size.width - inset, inset) to Offset(size.width - inset, inset + len),
                                Offset(inset, size.height - inset) to Offset(inset + len, size.height - inset),
                                Offset(inset, size.height - inset) to Offset(inset, size.height - inset - len),
                                Offset(size.width - inset, size.height - inset) to Offset(size.width - inset - len, size.height - inset),
                                Offset(size.width - inset, size.height - inset) to Offset(size.width - inset, size.height - inset - len)
                            )
                            corners.forEach { (a, b) -> drawLine(Color.White.copy(alpha = 0.5f), a, b, strokeWidth = 2f) }
                        }
                        // 姿态读数
                        Surface(
                            color = Color.Black.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                        ) {
                            Text(
                                text = if (attitude.available) {
                                    val rollTxt = "%.1f".format(attitude.rollDeg)
                                    val pitchTxt = "%.1f".format(attitude.pitchDeg)
                                    (if (attitude.isLevel) "✓ 已调平 " else "未调平 ") +
                                        "水平 ${if (rollTxt.startsWith("-")) "" else "±"}${rollTxt}° · 俯仰 ${pitchTxt}°"
                                } else {
                                    "姿态传感器不可用"
                                },
                                color = if (attitude.isLevel) AccentCyan else WarnAmber,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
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
                        // 语音备注实时反馈
                        if (audioMode == RecordingAudioMode.VOICE_MEMOS && hasMicPerm) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 8.dp)
                            ) {
                                if (memoPartial.isNotBlank()) {
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.6f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "🎤 $memoPartial",
                                            color = AccentCyan,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                if (memoList.isNotEmpty()) {
                                    Text(
                                        text = "已记 ${memoList.size} 条语音备注",
                                        color = TextSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }

                // 录制前调平提示卡：仅在未调平时出现，避免与预览内读数重复
                if (!isRecording && hasCameraPerm && attitude.available && !attitude.isLevel) {
                    Surface(
                        color = WarnAmberBg,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        ) {
                            Text("⚠", color = WarnAmber, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "请先调平支架：水平 ${"%.1f".format(attitude.rollDeg)}°（≤3°）· 俯仰 ${"%.1f".format(attitude.pitchDeg)}°（≤12°）",
                                color = WarnAmber,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("录制声音", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .background(Color(0xFF111A2A), RoundedCornerShape(18.dp))
                            .padding(horizontal = 4.dp, vertical = 3.dp)
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        RecordingAudioMode.entries.forEach { mode ->
                            val selected = audioMode == mode
                            val selectionFill by animateColorAsState(
                                if (selected) CardElevated else Color.Transparent,
                                label = "Recording sound selection"
                            )
                            Box(
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(selectionFill)
                                    .selectable(
                                        selected = selected,
                                        enabled = !isRecording,
                                        role = Role.RadioButton,
                                        onClick = {
                                            audioMode = mode
                                            recordingError = null
                                            if (!hasMicPerm && mode != RecordingAudioMode.SILENT) {
                                                micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            }
                                        }
                                    )
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    mode.label,
                                    color = if (selected) AccentCyan else TextSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                    Text(
                        text = when (audioMode) {
                            RecordingAudioMode.VOICE_MEMOS -> when {
                                !hasMicPerm -> "授权麦克风后可生成回放书签"
                                isRecording -> memoStatus
                                else -> "将口述备注转成回放书签"
                            }
                            RecordingAudioMode.ORIGINAL_AUDIO -> if (hasMicPerm) {
                                "原声随视频保存，可离线录制"
                            } else {
                                "录制原声需要麦克风权限"
                            }
                            RecordingAudioMode.SILENT -> "只保存画面"
                        },
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                if (!isRecording) {
                    Text(
                        "随录像保存姿态和惯性数据，定位按系统权限采集",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!hasPreciseLocation) {
                            OutlinedButton(onClick = { sensorPermLauncher.launch(locationPermissions) }) {
                                Text("授权定位")
                            }
                        }
                        FilterChip(
                            selected = captureWifi,
                            onClick = {
                                captureWifi = !captureWifi
                                if (captureWifi && !hasPreciseLocation) sensorPermLauncher.launch(locationPermissions)
                            },
                            label = { Text("Wi-Fi 观测") }
                        )
                        FilterChip(
                            selected = captureBle,
                            onClick = {
                                captureBle = !captureBle
                                if (captureBle) {
                                    val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
                                    } else {
                                        locationPermissions
                                    }
                                    if (permissions.any {
                                        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                                    }) sensorPermLauncher.launch(permissions)
                                }
                            },
                            label = { Text("蓝牙观测") }
                        )
                    }
                }
                recordingError?.let { Text(it, color = WarnAmber, fontSize = 12.sp) }

                if (isRecording && !isFinalizing) {
                    Text(
                        text = "快速标记",
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            "过渡" to CommandType.NONE,
                            "左转" to CommandType.LEFT_TURN,
                            "右转" to CommandType.RIGHT_TURN,
                            "直行" to CommandType.STRAIGHT
                        ).forEach { (btnLabel, cmd) ->
                            OutlinedButton(
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                onClick = {
                                    recordedMarks = recordedMarks + (SystemClock.elapsedRealtimeNanos() to cmd)
                                    Toast.makeText(context, "已标记$btnLabel", Toast.LENGTH_SHORT).show()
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
                        shape = CircleShape,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text("取消")
                    }
                    Button(
                        enabled = hasCameraPerm && videoCaptureRef != null && !isFinalizing,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isRecording) DangerRed else AccentCyan,
                            contentColor = Color(0xFF152132)
                        ),
                        onClick = {
                            if (!isRecording) {
                                val vc = videoCaptureRef ?: return@Button
                                val captureAudio = audioMode == RecordingAudioMode.ORIGINAL_AUDIO
                                val micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                    PackageManager.PERMISSION_GRANTED
                                hasMicPerm = micGranted
                                if (captureAudio && !micGranted) {
                                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    return@Button
                                }
                                val recognizeMemos = audioMode == RecordingAudioMode.VOICE_MEMOS && micGranted
                                recordingError = null
                                recordedMarks = emptyList()
                                runCatching {
                                    val outputFile = newOutputFile()
                                    val session = DatasetCapture(
                                        context, outputFile, SystemClock.elapsedRealtimeNanos(),
                                        audioMode.name.lowercase(), captureWifi, captureBle
                                    )
                                    activeCapture = session
                                    val opts = FileOutputOptions.Builder(outputFile).build()
                                    val pending = vc.output.prepareRecording(context, opts)
                                    if (captureAudio) pending.withAudioEnabled()
                                    activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                                        if (!dialogActive) return@start
                                        val now = SystemClock.elapsedRealtimeNanos()
                                        val duration = event.recordingStats.recordedDurationNanos
                                        when (event) {
                                            is VideoRecordEvent.Start -> session.recordStart(now)
                                            is VideoRecordEvent.Status -> session.recordProgress(now, duration)
                                        }
                                        if (event is VideoRecordEvent.Finalize) {
                                            activeRecording = null
                                            isFinalizing = true
                                            session.stopSampling(now)
                                            if (recognizeMemos) voiceMemoHelper.stop()
                                            val audio = event.recordingStats.audioStats
                                            recordingError = when {
                                                event.hasError() -> "录制失败（错误 ${event.error}），请重试"
                                                captureAudio && !audio.hasAudio() ->
                                                    "原声未录入，请检查麦克风权限和系统麦克风开关后重录"
                                                else -> null
                                            }
                                            if (recordingError != null) {
                                                AppLogManager.e("VideoRecorderDialog", "录制未采用，录像错误 ${event.error}，音频状态 ${audio.audioState}", event.cause)
                                                session.abort()
                                                activeCapture = null
                                                isRecording = false
                                                isFinalizing = false
                                            } else {
                                                val marks = recordedMarks.map { (timestamp, command) ->
                                                    session.timeline.videoSeconds(timestamp, duration) to command
                                                }
                                                val memos = if (recognizeMemos) voiceMemoHelper.memos.value.map { memo ->
                                                    val timestamp = session.requestedNs + (memo.videoSeconds * 1_000_000_000).toLong()
                                                    memo.copy(videoSeconds = session.timeline.videoSeconds(timestamp, duration))
                                                } else emptyList()
                                                session.finish(duration) { saved ->
                                                    if (!dialogActive) return@finish
                                                    activeCapture = null
                                                    isRecording = false
                                                    isFinalizing = false
                                                    if (!saved) {
                                                        Toast.makeText(context, "视频已保存，传感器记录写入失败", Toast.LENGTH_LONG).show()
                                                    }
                                                    onRecorded(outputFile, marks, memos)
                                                }
                                            }
                                        }
                                    }
                                    isRecording = true
                                    if (recognizeMemos) voiceMemoHelper.start(session.requestedNs / 1_000_000L)
                                }.onFailure { error ->
                                    activeCapture?.abort()
                                    activeCapture = null
                                    AppLogManager.e("VideoRecorderDialog", "无法开始录制", error)
                                    recordingError = if (captureAudio) {
                                        "无法开启原声录制，请检查麦克风权限后重试"
                                    } else {
                                        "无法开始录制，请重试"
                                    }
                                }
                            } else {
                                isFinalizing = true
                                activeCapture?.stopSampling()
                                activeRecording?.stop()
                            }
                        },
                        modifier = Modifier.weight(1.5f).heightIn(min = 48.dp)
                    ) {
                        Icon(if (isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            when {
                                isFinalizing -> "正在保存"
                                isRecording -> "停止并采用"
                                else -> "开始录制"
                            }
                        )
                    }
                }
            }
        }
    }
}
