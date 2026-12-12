package com.tsl.fsd.visionlab.ui

import android.content.Intent
import android.content.res.Configuration
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.engine.YoloDetection
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoFence
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.recorder.CaptureReferences
import com.tsl.fsd.visionlab.recorder.DatasetCapture
import com.tsl.fsd.visionlab.recorder.VideoIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun RouteEditor(container: AppContainer, initial: DatasetDraft, onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scenes by container.scenes.collectAsState()
    val samples by container.orbRoutePacks.collectAsState()
    var parent by remember(initial) { mutableStateOf(initial.parentRoute) }
    var activate by remember(initial) { mutableStateOf(false) }
    var health by remember { mutableStateOf("") }
    var undo by remember(initial) { mutableStateOf<List<LabelEntry>?>(null) }
    var uri by remember(initial) { mutableStateOf(initial.videoUri) }
    var marks by remember(initial) { mutableStateOf(initial.labels) }
    fun replaceMarks(next: List<LabelEntry>) {
        undo = marks
        marks = next
    }
    var name by remember(initial) { mutableStateOf(initial.name) }
    var approach by remember(initial) { mutableStateOf(initial.approach) }
    var recorder by remember(initial) { mutableStateOf(initial.recordingScene != null && initial.videoUri == null) }
    var exclusions by remember(initial) { mutableStateOf(initial.excludedReferenceSignals) }
    var confirmExit by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var chosenScene by remember(initial) { mutableStateOf(initial.recordingScene?.sceneId) }
    val dirty = uri != initial.videoUri || marks != initial.labels || exclusions != initial.excludedReferenceSignals
    val requestExit: () -> Unit = { if (dirty) confirmExit = true else onExit() }
    var readingReferences by remember(uri) { mutableStateOf(uri != null) }
    var declaredLens by remember(uri) { mutableStateOf<LensType?>(null) }
    var recordedLens by remember(uri) { mutableStateOf<LensType?>(null) }
    val references by produceState<CaptureReferences?>(null, uri) {
        value = null
        recordedLens = withContext(Dispatchers.IO) {
            uri?.let { runCatching { container.recordedCamera(it)?.first }.getOrNull() }
                ?: container.orbRoutePacks.value.firstOrNull {
                    uri == initial.videoUri && it.packId == initial.editingPackId
                }?.lens
        }
        value = withContext(Dispatchers.IO) {
            val current = uri ?: return@withContext null
            val path = current.path ?: return@withContext null
            if (current.scheme != "file") return@withContext null
            DatasetCapture.bundleDirectory(context, File(path))?.let {
                runCatching { CaptureReferences.load(it) }.getOrNull()
            }
        }
        readingReferences = false
    }
    suspend fun matchesVideo(video: Uri, entries: List<LabelEntry>): Boolean {
        val ids = entries.mapNotNull { it.videoFingerprint }.distinct()
        if (ids.isEmpty()) return true
        if (ids.size != 1) return false
        return withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.openInputStream(video)?.use { VideoIdentity.fingerprint(it) } == ids.single() }
                .getOrDefault(false)
        }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selected ->
        if (selected != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(selected, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            scope.launch {
                if (uri == null && !matchesVideo(selected, marks)) {
                    Toast.makeText(context, "与标注不匹配，请选择原始录像", Toast.LENGTH_LONG).show()
                    return@launch
                }
                if (uri != null && uri != selected) marks = emptyList()
                undo = null
                uri = selected
                exclusions = emptySet()
            }
        }
    }
    val labelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selected ->
        if (selected != null) scope.launch {
            val targetVideo = uri
            runCatching {
                val imported = withContext(Dispatchers.IO) {
                    val stream = checkNotNull(context.contentResolver.openInputStream(selected))
                    LabelEntry.parseFromJsonString(stream.bufferedReader().use { it.readText() })
                }
                if (targetVideo != null && !matchesVideo(targetVideo, imported)) {
                    Toast.makeText(context, "标注与录像不匹配，已取消导入", Toast.LENGTH_LONG).show()
                    return@launch
                }
                if (targetVideo != uri) return@launch
                val merged = mergeRouteMarks(marks, imported)
                val added = merged.size - marks.size
                if (added > 0) replaceMarks(merged)
                Toast.makeText(context, "新增 $added 条，跳过重复或相邻口令 ${imported.size - added} 条", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "导入失败，请检查 JSON 格式和视频时间", Toast.LENGTH_SHORT).show()
            }
        }
    }

    if (recorder) {
        RouteRecorder(
            container, initial.recordingScene?.name?.let { "录制 · $it" } ?: "录制路线",
            newOutputFile = { container.createDatasetVideoOutputFile(name.ifBlank { "route" }) },
            onDismiss = {
                recorder = false
                if (initial.recordingScene != null && uri == null) onExit()
            },
            onRecorded = {
                uri = Uri.fromFile(it)
                marks = emptyList()
                exclusions = emptySet()
                recorder = false
            }
        )
        return
    }

    val source = uri
    if (source != null) {
        RouteVideoReview(
            container = container,
            uri = source,
            title = "标注 · ${initial.recordingScene?.name ?: name.ifBlank { "路线" }}",
            marks = marks,
            references = references,
            exclusions = exclusions,
            onExclusions = { exclusions = it },
            onMarks = { replaceMarks(it) },
            onUndo = undo?.let { old -> { marks = old; undo = null } },
            onMark = { command, timeMs ->
                val seconds = timeMs / 1_000.0
                val mark = LabelEntry(
                    sessionId = "route_review",
                    routeId = initial.recordingScene?.sceneId ?: name.ifBlank { "route" },
                    scenario = "road_recording",
                    lens = (recordedLens ?: declaredLens)?.wireName.orEmpty(),
                    approach = approach,
                    videoSeconds = seconds,
                    replayStep = null,
                    direction = command.labelZh,
                    command = command.wireName,
                    leadTimeMs = 2_500,
                    landmarkNote = "",
                    state = "candidate"
                )
                replaceMarks((marks.filter { abs((it.videoSeconds ?: -1.0) - seconds) >= 0.10 } + mark)
                    .sortedBy { it.videoSeconds })
            },
            onSave = { seconds ->
                health = evaluateLabelHealth(marks, seconds).second
                showSave = true
                saveError = null
            },
            referencesReady = !readingReferences,
            onImport = { labelPicker.launch(arrayOf("application/json", "text/*")) },
            onSelectVideo = { videoPicker.launch(arrayOf("video/*")) },
            onExit = requestExit
        )
    } else {
        AlertDialog(
            onDismissRequest = requestExit,
            title = { Text("路线标注") },
            text = {
                Column {
                    Button(onClick = { videoPicker.launch(arrayOf("video/*")) }) { Text("选择已有视频") }
                    TextButton(onClick = { recorder = true }) { Text("录制路线") }
                    TextButton(onClick = { labelPicker.launch(arrayOf("application/json", "text/*")) }) { Text("导入标注 JSON") }
                    if (marks.isNotEmpty()) Text("已载入 ${marks.size} 条标注")
                    if (initial.editingPackId != null) TextButton(onClick = { showSave = true }) { Text("编辑路线名称") }
                }
            },
            confirmButton = { TextButton(onClick = requestExit) { Text("返回") } }
        )
    }

    if (confirmExit) {
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("退出标注？") },
            text = { Text("已录制的原视频可在「已录采集包」重新打开。未保存的标注和参考信号修改会丢失。") },
            confirmButton = { TextButton(onClick = onExit) { Text("退出") } },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("继续标注") } }
        )
    }

    if (showSave) {
        AlertDialog(
            onDismissRequest = { if (!saving) showSave = false },
            title = { Text("保存路线") },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    if (initial.recordingScene == null && initial.editingPackId == null && scenes.isNotEmpty()) {
                        Text("加入场景", modifier = Modifier.padding(top = 8.dp))
                        scenes.forEach { scene ->
                            TextButton(onClick = { if (chosenScene != scene.sceneId) parent = null; chosenScene = scene.sceneId }) {
                                Text(if (chosenScene == scene.sceneId) "${scene.name} · 已选" else scene.name)
                            }
                        }
                    }
                    if (source != null) {
                        Text(health, style = MaterialTheme.typography.bodySmall)
                        if (initial.recordingScene != null) Text("所属场景 · ${initial.recordingScene.name}")
                        val sceneIds = scenes.filter { it.sceneId == chosenScene ||
                            (initial.editingPackId != null && initial.editingPackId in it.datasetIds) }
                            .flatMap { it.datasetIds }.toSet()
                        val routes = samples.filter { it.packId in sceneIds }.distinctBy { it.routeGroupId }
                        var open by remember { mutableStateOf(false) }
                        if (initial.recordingScene != null) {
                            Text(parent?.let { "补录视角 · ${it.routeName}" } ?: "录制新线路")
                        } else if (routes.isNotEmpty()) Box {
                            TextButton(onClick = { open = true }) { Text("路线方案 · ${parent?.routeName ?: "新线路"} ▾") }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                DropdownMenuItem(text = { Text("新线路") }, onClick = { parent = null; open = false })
                                routes.forEach { route ->
                                    DropdownMenuItem(text = { Text(route.routeName) }, onClick = { parent = route; open = false })
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = activate, onCheckedChange = { activate = it })
                            Text("已核对并启用，否则保存为待验证")
                        }
                        val known = recordedLens
                        if (known != null) {
                            Text("采集镜头 · ${known.wireName.replace('x', '×')}")
                        } else {
                            Text("视频缺少镜头记录，请选择拍摄倍率")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LensType.values().forEach { lens ->
                                    FilterChip(selected = declaredLens == lens, onClick = { declaredLens = lens },
                                        label = { Text(lens.wireName.replace('x', '×')) })
                                }
                            }
                        }
                    }
                    if (marks.isNotEmpty() && marks.all { it.command == CommandType.NONE.wireName }) {
                        Text("全部标注均为「不提示」，这条路线不会播报方向。", color = MaterialTheme.colorScheme.error)
                    }
                    OutlinedTextField(name, { name = it }, label = { Text(if (parent == null) "路线名称" else "视角名称") }, singleLine = true)
                    OutlinedTextField(approach, { approach = it }, label = { Text("来向（可选）") }, singleLine = true)
                    saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = !saving && name.isNotBlank() &&
                    (source == null || recordedLens != null || declaredLens != null), onClick = {
                    if (source == null && initial.editingPackId != null) {
                        val result = container.updateDatasetMetadata(
                            initial.editingPackId, name.trim(), approach, initial.lighting, initial.allowGarageInherit
                        )
                        if (result != null) onExit() else saveError = "路线保存失败，请重试。"
                    } else if (source != null) {
                        saving = true
                        container.saveDataset(
                            existingPackId = initial.editingPackId,
                            datasetName = name.trim(),
                            videoUri = source,
                            declaredLens = declaredLens,
                            groupId = parent?.routeGroupId ?: java.util.UUID.randomUUID().toString(),
                            groupName = parent?.routeName ?: name.trim(),
                            activate = activate,
                            videoPathHint = source.path.orEmpty().takeIf { source.scheme == "file" } ?: source.toString(),
                            labels = marks,
                            approach = approach,
                            lighting = initial.lighting,
                            allowGarageInherit = initial.allowGarageInherit,
                            attachSceneIds = listOfNotNull(chosenScene),
                            enableSemanticExport = false,
                            excludedReferenceSignals = exclusions,
                            routeReferenceSignals = references?.takeIf { it.supportsRouteMatching }?.signals
                                ?.map { it.key }?.filterNot { it in exclusions }?.toSet()
                                ?: emptySet<String>().takeIf { source != initial.videoUri || initial.editingPackId == null },
                            recordedFence = if (initial.editingPackId == null || source != initial.videoUri) {
                                references?.startLocation?.let { GeoFence(it.latitude, it.longitude, 150.0) }
                                    ?: GeoFence(0.0, 0.0, 0.0)
                            } else null
                        ) { result ->
                            saving = false
                            result.onSuccess {
                                Toast.makeText(context, "路线已保存", Toast.LENGTH_SHORT).show()
                                onExit()
                            }.onFailure { saveError = it.message ?: "路线保存失败，请重试。" }
                        }
                    }
                }) { Text(if (saving) "正在保存…" else "保存") }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = { showSave = false }) { Text("取消") } }
        )
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun RouteVideoReview(
    container: AppContainer,
    uri: Uri,
    title: String,
    marks: List<LabelEntry>,
    references: CaptureReferences?,
    exclusions: Set<String>,
    onExclusions: (Set<String>) -> Unit,
    onMarks: (List<LabelEntry>) -> Unit,
    onMark: (CommandType, Long) -> Unit,
    onUndo: (() -> Unit)?,
    onSave: (Float) -> Unit,
    referencesReady: Boolean,
    onImport: () -> Unit,
    onSelectVideo: () -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    var view by remember(uri) { mutableStateOf<VideoView?>(null) }
    var player by remember(uri) { mutableStateOf<MediaPlayer?>(null) }
    var duration by remember(uri) { mutableIntStateOf(0) }
    var position by remember(uri) { mutableIntStateOf(0) }
    var frameMs by remember(uri) { mutableIntStateOf(0) }
    LaunchedEffect(uri) {
        frameMs = withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val reader = android.media.MediaExtractor()
                try {
                    reader.setDataSource(context, uri, null)
                    val key = android.media.MediaFormat.KEY_FRAME_RATE
                    val format = (0 until reader.trackCount).map { reader.getTrackFormat(it) }
                        .first { it.getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/") == true && it.containsKey(key) }
                    val fps = format.getInteger(key)
                    if (fps in 1..240) (1000 + fps / 2) / fps else 0
                } finally { reader.release() }
            }.getOrDefault(0)
        }
    }
    var dragging by remember { mutableStateOf(false) }
    var aspect by remember(uri) { mutableFloatStateOf(16f / 9f) }
    var playing by remember(uri) { mutableStateOf(false) }
    var rate by remember { mutableFloatStateOf(1f) }
    var rateMenu by remember { mutableStateOf(false) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    var showTargets by remember { mutableStateOf(false) }
    var targets by remember(uri) { mutableStateOf(emptyList<YoloDetection>()) }
    var confirmedFrame by remember(uri) { mutableIntStateOf(-1) }
    var manageSignals by remember { mutableStateOf(false) }

    var markFeedback by remember(uri) { mutableStateOf<String?>(null) }
    LaunchedEffect(markFeedback) {
        if (markFeedback != null) {
            delay(800)
            markFeedback = null
        }
    }

    fun applyRate(media: MediaPlayer, speed: Float) {
        val applied = runCatching {
            media.playbackParams = media.playbackParams.setSpeed(speed)
            media.playbackParams.speed
        }.getOrNull()
        rate = applied ?: runCatching { media.playbackParams.speed }.getOrDefault(1f)
        if (applied == null || abs(rate - speed) > 0.01f) {
            Toast.makeText(context, "无法切换到 ${speed}×，当前 ${rate}×", Toast.LENGTH_SHORT).show()
        }
    }

    fun seek(newPosition: Int) {
        val target = newPosition.coerceIn(0, duration)
        position = target
        player?.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST) ?: view?.seekTo(target)
    }
    fun pause() {
        if (playing) position = view?.currentPosition ?: position
        view?.pause()
        playing = false
    }

    DisposableEffect(view) {
        val video = view
        onDispose { video?.stopPlayback() }
    }
    LaunchedEffect(playing, view) {
        while (playing && isActive) {
            val video = view
            if (!dragging && video?.isPlaying == true) position = video.currentPosition
            delay(100)
        }
    }
    val sampleAt = if (playing) position / 600 * 600 else position
    LaunchedEffect(uri, showTargets, sampleAt, dragging, duration) {
        if (!showTargets || dragging || duration <= 0) return@LaunchedEffect
        targets = withContext(routeTargetDispatcher) {
            runCatching {
                val decoder = MediaMetadataRetriever()
                try {
                    decoder.setDataSource(context, uri)
                    val frameTime = sampleAt.coerceAtMost((duration - 1).coerceAtLeast(0)) * 1_000L
                    val frame = if (Build.VERSION.SDK_INT >= 27) {
                        val width = if (aspect >= 1f) 640 else (640 * aspect).toInt().coerceAtLeast(1)
                        val height = if (aspect >= 1f) (640 / aspect).toInt().coerceAtLeast(1) else 640
                        decoder.getScaledFrameAtTime(frameTime, MediaMetadataRetriever.OPTION_CLOSEST, width, height)
                    } else {
                        decoder.getFrameAtTime(frameTime, MediaMetadataRetriever.OPTION_CLOSEST)
                    }
                    frame?.let {
                        try { detectRouteTargets(it, container.onnxVisualEngine) }
                        finally { it.recycle() }
                    }.orEmpty()
                } finally {
                    decoder.release()
                }
            }.onFailure {
                AppLogManager.e("RouteReview", "无法检测回放帧", it)
            }.getOrDefault(emptyList())
        }
        confirmedFrame = sampleAt
    }
    val targetFrameReady = !dragging && confirmedFrame >= 0 &&
        abs(position - confirmedFrame) <= if (playing) 700 else 0
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val drawTitle: @Composable (Modifier) -> Unit = { modifier ->
        Text(
            title, modifier = modifier, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground
        )
    }

    Dialog(
        onDismissRequest = onExit,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(Modifier.fillMaxSize().background(com.tsl.fsd.visionlab.ui.theme.VideoPanel).safeDrawingPadding().padding(horizontal = 12.dp)) {
            if (!landscape) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onExit) { Text("返回") }
                    drawTitle(Modifier.weight(1f))
                }
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)
            ) {
                if (landscape) {
                    TextButton(onClick = onExit) { Text("返回") }
                    drawTitle(Modifier.weight(1f).align(Alignment.CenterVertically))
                }
                TextButton(enabled = onUndo != null, onClick = {
                    onUndo?.invoke()
                    markFeedback = "已撤销"
                }) { Text("撤销") }
                if (references != null) TextButton(onClick = { pause(); manageSignals = true }) { Text("信标捕获") }
                TextButton(onClick = {
                    showTargets = !showTargets
                    targets = emptyList()
                    confirmedFrame = -1
                }) { Text(when {
                    !showTargets -> "目标检测"
                    !targetFrameReady -> "检测中…"
                    targets.isEmpty() -> "目标检测 · 0"
                    else -> "目标检测 · ${targets.size}"
                }) }
                Button(enabled = duration > 0 && marks.isNotEmpty() && referencesReady, onClick = {
                    pause()
                    val beyondEnd = marks.count { (it.videoSeconds ?: 0.0) > duration / 1000.0 }
                    if (beyondEnd > 0) {
                        Toast.makeText(context, "有 $beyondEnd 条标注超出视频时长，请核对录像或删除超时标注", Toast.LENGTH_LONG).show()
                    } else {
                        onSave(duration / 1000f)
                    }
                }) {
                    Text("保存路线")
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val sideBySide = maxWidth >= 520.dp
                val gutter = 10.dp
                val marksWidth = 152.dp
                val controlsHeight = 52.dp
                val availableVideoHeight = (maxHeight - controlsHeight).coerceAtLeast(0.dp)
                val videoHeight = if (sideBySide) {
                    availableVideoHeight
                } else {
                    (maxWidth / aspect).coerceAtMost((availableVideoHeight - 96.dp).coerceAtLeast(0.dp))
                }
                val videoModifier = if (sideBySide) {
                    Modifier.width(maxWidth - marksWidth - gutter)
                } else {
                    Modifier.fillMaxWidth()
                }
                Box(videoModifier.height(videoHeight).background(Color.Black), contentAlignment = Alignment.Center) {
                    key(uri) {
                        AndroidView(factory = { ctx ->
                            VideoView(ctx).apply {
                                view = this
                                setOnPreparedListener { prepared ->
                                    player = prepared
                                    duration = prepared.duration.coerceAtLeast(0)
                                    if (prepared.videoWidth > 0 && prepared.videoHeight > 0) {
                                        aspect = prepared.videoWidth.toFloat() / prepared.videoHeight
                                    }
                                    prepared.seekTo(position.coerceIn(0, duration).toLong(), MediaPlayer.SEEK_CLOSEST)
                                    if (playing) {
                                        start()
                                        applyRate(prepared, rate)
                                    }
                                }
                                setOnCompletionListener { playing = false; position = duration }
                                setOnErrorListener { _, _, _ ->
                                    playing = false
                                    duration = 0
                                    error = "视频无法播放，请检查原文件。"
                                    true
                                }
                                setVideoURI(uri)
                            }
                        }, modifier = Modifier.fillMaxSize())
                    }
                    if (showTargets && targetFrameReady) {
                        RouteTargetOverlay(targets, Modifier.matchParentSize(), aspect)
                    }
                    if (references != null) {
                        ReferenceHud(
                            references, position.toLong(), exclusions,
                            Modifier.align(Alignment.TopStart).padding(6.dp)
                        )
                    }
                    markFeedback?.let {
                        Text(it, color = Color.White, style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                                .background(Color.Black.copy(alpha = 0.72f), MaterialTheme.shapes.small)
                                .padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                    error?.let {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(it, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = onSelectVideo) { Text("选择视频") }
                        }
                    }
                }
                val marksModifier = if (sideBySide) {
                    Modifier.align(Alignment.TopEnd).width(marksWidth).height(videoHeight)
                } else {
                    val marksTop = videoHeight + controlsHeight + gutter
                    Modifier.offset(y = marksTop).fillMaxWidth().height((maxHeight - marksTop).coerceAtLeast(0.dp))
                }
                Column(marksModifier.verticalScroll(rememberScrollState())) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val buttonModifier = if (sideBySide) Modifier.fillMaxWidth() else Modifier.weight(1f)
                        listOf(CommandType.LEFT_TURN, CommandType.STRAIGHT, CommandType.RIGHT_TURN, CommandType.NONE).forEach { command ->
                            OutlinedButton(
                                enabled = duration > 0,
                                onClick = {
                                    val time = if (playing) view?.currentPosition ?: position else position
                                    // Read the player clock directly without interrupting playback or a paused seek.
                                    onMark(command, time.toLong())
                                    val label = if (command == CommandType.NONE) "地标" else command.labelZh
                                    markFeedback = "✓ $label · %.2f 秒".format(time / 1000.0)
                                },
                                modifier = buttonModifier,
                                contentPadding = PaddingValues(horizontal = 6.dp)
                            ) { Text(if (command == CommandType.NONE) "地标" else command.labelZh) }
                        }
                    }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        val steps = if (frameMs > 0) listOf(-500, -frameMs, frameMs, 500) else listOf(-500, 500)
                        steps.forEach { step ->
                            TextButton(onClick = { pause(); seek(position + step) }) {
                                Text((if (step < 0) "−" else "+") + if (abs(step) == 500) "0.5s" else "1帧")
                            }
                        }
                    }
                    TextButton(onClick = { pause(); onImport() }) { Text("导入标注 JSON") }
                    marks.forEachIndexed { index, mark ->
                        var editing by remember(mark) { mutableStateOf(false) }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { pause(); seek(((mark.videoSeconds ?: 0.0) * 1_000).roundToInt()) },
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                modifier = Modifier.weight(1f)
                            ) { Text("%.2fs".format(mark.videoSeconds ?: 0.0), maxLines = 1) }
                            Box {
                                TextButton(onClick = { pause(); editing = true }, contentPadding = PaddingValues(2.dp)) {
                                    Text("${mark.direction} ▾")
                                }
                                DropdownMenu(expanded = editing, onDismissRequest = { editing = false }) {
                                    listOf(CommandType.LEFT_TURN, CommandType.STRAIGHT, CommandType.RIGHT_TURN, CommandType.NONE).forEach { type ->
                                        DropdownMenuItem(text = { Text(type.labelZh) }, onClick = {
                                            editing = false
                                            onMarks(marks.toMutableList().apply { this[index] = mark.withDirection(type) })
                                        })
                                    }
                                    DropdownMenuItem(text = { Text("删除", color = MaterialTheme.colorScheme.error) }, onClick = {
                                        editing = false
                                        onMarks(marks.toMutableList().apply { removeAt(index) })
                                    })
                                }
                            }
                        }
                        if (mark.landmarkNote.isNotBlank()) {
                            Text(mark.landmarkNote, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Row(
                    Modifier.offset(y = videoHeight).fillMaxWidth().height(controlsHeight),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(enabled = duration > 0, onClick = {
                        if (playing) pause() else {
                            if (position >= duration) seek(0)
                            view?.start()
                            player?.let { applyRate(it, rate) }
                            playing = true
                        }
                    }) { Text(if (playing) "暂停" else "播放") }
                    Box {
                        TextButton(onClick = { rateMenu = true }) { Text(if (rate == 1f) "1×" else "${rate}×") }
                        DropdownMenu(expanded = rateMenu, onDismissRequest = { rateMenu = false }) {
                            listOf(0.25f, 0.5f, 0.8f, 1f).forEach { speed ->
                                DropdownMenuItem(text = { Text(if (speed == 1f) "1×" else "${speed}×") }, onClick = {
                                    val media = player
                                    if (playing && media != null) applyRate(media, speed) else rate = speed
                                    rateMenu = false
                                })
                            }
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(6.dp).padding(horizontal = 10.dp)) {
                            if (duration > 0) marks.forEach { mark ->
                                val x = ((mark.videoSeconds ?: 0.0) * 1000 / duration).toFloat().coerceIn(0f, 1f)
                                drawCircle(if (mark.command == "NONE") Color.Gray else Color(0xFF17BFA4),
                                    3.dp.toPx(), androidx.compose.ui.geometry.Offset(size.width * x, size.height / 2))
                            }
                        }
                    Slider(
                        value = position.toFloat(),
                        onValueChange = { if (!dragging) pause(); dragging = true; position = it.roundToInt() },
                        onValueChangeFinished = { seek(position); dragging = false },
                        valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                        enabled = duration > 0,
                        modifier = Modifier.fillMaxWidth()
                    )
                    }
                    Text(
                        "%.1f / %.1f 秒".format(position / 1_000f, duration / 1_000f),
                        modifier = Modifier.padding(start = 8.dp), color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }
    }

    if (manageSignals && references != null) {
        AlertDialog(
            onDismissRequest = { manageSignals = false },
            title = { Text("信标捕获") },
            text = {
                Column(Modifier.heightIn(max = 210.dp).verticalScroll(rememberScrollState())) {
                    if (references.signals.isEmpty()) Text("这段视频没有收到可审校的 Wi-Fi 或蓝牙信号。")
                    references.signals.forEach { signal ->
                        val excluded = signal.key in exclusions
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(signal.label, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                onExclusions(if (excluded) exclusions - signal.key else exclusions + signal.key)
                            }) { Text(if (excluded) "恢复" else "移除") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { manageSignals = false }) { Text("完成") } }
        )
    }
}

@Composable
private fun ReferenceHud(references: CaptureReferences, time: Long, exclusions: Set<String>, modifier: Modifier) {
    val gps = references.locationAt(time)
    val radios = references.radiosAt(time, exclusions)
    if (!references.gpsEnabled && !references.wifiEnabled && !references.bleEnabled && gps == null && radios.isEmpty()) return
    Surface(modifier, color = Color.Black.copy(alpha = 0.72f)) {
        Column(Modifier.padding(7.dp)) {
            if (references.gpsEnabled || gps != null) {
                Text(if (gps == null) "GPS 暂无定位" else "GPS %.5f, %.5f".format(gps.latitude, gps.longitude),
                    color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
            radios.take(3).forEach {
                Text("${it.label}  ${it.dbm} dBm", color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
            if (radios.size > 3) Text("另有 ${radios.size - 3} 个信号", color = Color.White, style = MaterialTheme.typography.labelSmall)
            if (radios.isEmpty() && (references.wifiEnabled || references.bleEnabled)) {
                Text("当前无保留的无线观测", color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
