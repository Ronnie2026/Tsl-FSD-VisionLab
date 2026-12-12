package com.tsl.fsd.visionlab.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.gateway.PcLanSyncClient
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.recorder.OrbRoutePack
import com.tsl.fsd.visionlab.recorder.plans
import com.tsl.fsd.visionlab.recorder.planNumber
import com.tsl.fsd.visionlab.recorder.SceneRecord
import com.tsl.fsd.visionlab.recorder.DatasetCapture
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.CardElevated
import com.tsl.fsd.visionlab.ui.theme.DangerRed
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.WarnAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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

internal data class DatasetDraft(
    val parentRoute: OrbRoutePack? = null,
    val editingPackId: String? = null,
    val name: String = "",
    val approach: String = "南向北",
    val lighting: String = "白天",
    val allowGarageInherit: Boolean = false,
    val videoUri: Uri? = null,
    val labels: List<LabelEntry> = emptyList(),
    val recordingScene: SceneRecord? = null,
    val excludedReferenceSignals: Set<String> = emptySet()
)

private fun OrbRoutePack.toDraft() = DatasetDraft(
    parentRoute = this,
    editingPackId = packId,
    name = displayName,
    approach = approach,
    lighting = lighting,
    allowGarageInherit = allowGarageInherit,
    videoUri = videoPath.takeIf { it.isNotBlank() }?.let {
        if (it.startsWith("/")) Uri.fromFile(File(it)) else Uri.parse(it)
    },
    labels = labels,
    excludedReferenceSignals = excludedReferenceSignals
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DatasetsScreen(
    container: AppContainer,
    parentRoute: OrbRoutePack? = null,
    recordingScene: SceneRecord? = null,
    editingPack: OrbRoutePack? = null,
    onExit: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val datasets by container.orbRoutePacks.collectAsState()
    val scenes by container.scenes.collectAsState()

    var draft by remember(recordingScene, editingPack) {
        mutableStateOf(editingPack?.toDraft() ?: recordingScene?.let {
            DatasetDraft(
                parentRoute = parentRoute,
                name = parentRoute?.let { route ->
                    "${route.routeName} · 视角 ${datasets.count { d -> d.routeGroupId == route.routeGroupId } + 1}"
                } ?: run {
                    val plans = it.plans(datasets.associateBy { pack -> pack.packId })
                    val next = generateSequence(plans.size + 1) { n -> n + 1 }
                        .map(::planNumber).first { name -> plans.none { plan -> plan.name.removePrefix(it.name + " · ") == name } }
                    "${it.name} · $next"
                },
                approach = "",
                recordingScene = it
            )
        })
    }
    var deleteConfirmTarget by remember { mutableStateOf<OrbRoutePack?>(null) }
    var semanticPreviewPack by remember { mutableStateOf<OrbRoutePack?>(null) }
    var showQrScanner by remember { mutableStateOf(false) }
    var captureBundles by remember { mutableStateOf<List<File>?>(null) }
    val captureExport = rememberCaptureExport()

    val activeDraft = draft
    if (activeDraft != null) {
        RouteEditor(
            container = container,
            initial = activeDraft,
            onExit = {
                if (recordingScene != null || editingPack != null) onExit() else draft = null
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
                    TextButton(onClick = onExit) { Text("返回场景") }
                    Text("素材库", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 25.sp)
                    Text("${datasets.size} 段标定录像", color = TextSecondary, fontSize = 12.sp)
                }
                Button(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    onClick = { draft = DatasetDraft() }
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新建标定", fontSize = 12.sp, maxLines = 1, softWrap = false)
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
                    Text("还没有标定录像", color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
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
                                Text(if (ds.enabled) "已启用 · ${ds.routeName}" else "待验证 · ${ds.routeName}", color = AccentCyan, fontSize = 12.sp)
                                Text(ds.displayName, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(
                                    text = "${ds.approach} · ${ds.lighting} · ${ds.lens.wireName}${if (ds.allowGarageInherit) " · 支持地库续接" else ""}",
                                    color = AccentCyan,
                                    fontSize = 11.sp
                                )
                            }
                            Row {
                                IconButton(onClick = { draft = ds.toDraft() }) {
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
                                            text = if (enriching) "提取中..." else "补充暗光特征",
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
                                "尚未加入场景，可在「场景」中从素材库加入"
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
                            Text(directory.name, color = TextSecondary, fontSize = 11.sp)
                            Row {
                                TextButton(enabled = !captureExport.busy, onClick = {
                                    val video = File(directory, DatasetCapture.VIDEO)
                                    captureBundles = null
                                    draft = DatasetDraft(name = "采集路线", videoUri = Uri.fromFile(video))
                                }) { Text("开始标注") }
                                TextButton(enabled = !captureExport.busy, onClick = {
                                    captureExport.launch(directory)
                                }) { Text("导出") }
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
                                    labels = imported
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

internal fun evaluateLabelHealth(labels: List<LabelEntry>, durationSec: Float): Pair<Boolean, String> {
    if (labels.isEmpty()) {
        return false to "尚未打点：请先添加地标和转向提示。"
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
            return false to "⚠️ 唯一标点在 ${"%.1f".format(sec)}s（2 秒内），系统无法自动向前补全前置帧，请在前段补 1 个「过渡地标」。"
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
