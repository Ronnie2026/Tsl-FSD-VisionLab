package com.tsl.fsd.visionlab

import android.content.Context
import android.net.Uri
import com.tsl.fsd.visionlab.engine.DecisionOutput
import com.tsl.fsd.visionlab.camera.CameraCalibration
import com.tsl.fsd.visionlab.engine.HybridVisualEngine
import com.tsl.fsd.visionlab.engine.IlluminationMetrics
import com.tsl.fsd.visionlab.engine.MultiPackMatchInput
import com.tsl.fsd.visionlab.engine.OnnxModelKind
import com.tsl.fsd.visionlab.engine.OnnxModelManager
import com.tsl.fsd.visionlab.engine.OnnxModelStatus
import com.tsl.fsd.visionlab.engine.OnnxVisualEngine
import com.tsl.fsd.visionlab.engine.OrbFeatureEngine
import com.tsl.fsd.visionlab.engine.SelfCheckResult
import com.tsl.fsd.visionlab.engine.VisionBackendMode
import com.tsl.fsd.visionlab.engine.VisionStateMachine
import com.tsl.fsd.visionlab.engine.VisualMatchInput
import com.tsl.fsd.visionlab.engine.VisualHit
import com.tsl.fsd.visionlab.engine.YoloDetection
import com.tsl.fsd.visionlab.gateway.CommandDispatcher
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GatewayConfig
import com.tsl.fsd.visionlab.model.GeoFence
import com.tsl.fsd.visionlab.model.GeoState
import com.tsl.fsd.visionlab.model.IndoorBeaconFence
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.recorder.DatasetCapture
import com.tsl.fsd.visionlab.model.RouteDefinition
import com.tsl.fsd.visionlab.model.VoiceMemoEntry
import com.tsl.fsd.visionlab.model.SessionInfo
import com.tsl.fsd.visionlab.recorder.BeaconGroup
import com.tsl.fsd.visionlab.recorder.CaptureSignalIds
import com.tsl.fsd.visionlab.recorder.OrbRoutePack
import com.tsl.fsd.visionlab.recorder.RoutePackStore
import com.tsl.fsd.visionlab.recorder.SceneRecord
import com.tsl.fsd.visionlab.recorder.SessionRecorder
import com.tsl.fsd.visionlab.sensor.GpsSnapshot
import com.tsl.fsd.visionlab.sensor.IndoorBeaconMatcher
import com.tsl.fsd.visionlab.sensor.IndoorBeaconScanner
import com.tsl.fsd.visionlab.sensor.IndoorScanSnapshot
import com.tsl.fsd.visionlab.sensor.LocationTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val stateMachine = VisionStateMachine()
    val orbEngine = OrbFeatureEngine()
    val dispatcher = CommandDispatcher(appContext)
    val onnxModelManager = OnnxModelManager(appContext).apply {
        init(useNnapi = dispatcher.config.value.nnapiEnabled)
    }
    val onnxVisualEngine = OnnxVisualEngine(onnxModelManager)
    val hybridEngine = HybridVisualEngine(orbEngine, onnxVisualEngine)
    val recorder = SessionRecorder(appContext)
    val routePackStore = RoutePackStore(appContext)
    val locationTracker = LocationTracker(appContext)
    val indoorBeaconScanner = IndoorBeaconScanner(appContext)

    val onnxModelStatuses: StateFlow<Map<OnnxModelKind, OnnxModelStatus>> = onnxModelManager.statuses

    private val _illumination = MutableStateFlow(IlluminationMetrics())
    val illumination: StateFlow<IlluminationMetrics> = _illumination.asStateFlow()

    private val _yoloDetections = MutableStateFlow<List<YoloDetection>>(emptyList())
    val yoloDetections: StateFlow<List<YoloDetection>> = _yoloDetections.asStateFlow()

    private val _visualHit = MutableStateFlow<VisualHit?>(null)
    val visualHit: StateFlow<VisualHit?> = _visualHit.asStateFlow()

    // 目标检测开关：开启才跑 YOLO 并画框，日常识别关掉可省算力
    private val _observationEnabled = MutableStateFlow(true)
    val observationEnabled: StateFlow<Boolean> = _observationEnabled.asStateFlow()

    private val _orbReady = MutableStateFlow(orbEngine.init())
    val orbReady: StateFlow<Boolean> = _orbReady.asStateFlow()

    @Volatile private var legacyMainOnly = false
    private val _orbRoutePacks = MutableStateFlow<List<OrbRoutePack>>(loadRoutePacks())

    private fun loadRoutePacks() = routePackStore.loadAllPacks().map(::resolvePackLens)

    private fun resolvePackLens(pack: OrbRoutePack): OrbRoutePack {
        if (pack.calibration != null) return pack
        val (actual, calibration) = runCatching {
            DatasetCapture.recordedCamera(appContext, File(pack.videoPath), legacyMainOnly)
        }.getOrElse { return pack.copy(enabled = false) } ?: return pack
        return pack.copy(lens = actual, calibration = calibration, labels = pack.labels.map { it.copy(lens = actual.wireName) })
    }

    fun confirmLegacyMainCamera() {
        if (legacyMainOnly) return
        legacyMainOnly = true
        _orbRoutePacks.value = _orbRoutePacks.value.map(::resolvePackLens)
    }
    val orbRoutePacks: StateFlow<List<OrbRoutePack>> = _orbRoutePacks.asStateFlow()

    private val _beaconGroups = MutableStateFlow<List<BeaconGroup>>(routePackStore.loadAllBeaconGroups())
    private val captureSignalIds by lazy { runCatching { CaptureSignalIds.load(appContext.noBackupFilesDir) }.getOrNull() }
    private var lastRawReferenceScan: IndoorScanSnapshot? = null
    private var lastReferenceScan: IndoorScanSnapshot = IndoorScanSnapshot()

    private val _scenes = MutableStateFlow<List<SceneRecord>>(routePackStore.loadAllScenes())
    val scenes: StateFlow<List<SceneRecord>> = _scenes.asStateFlow()

    private val _detectionEnabled = MutableStateFlow(true)
    val detectionEnabled: StateFlow<Boolean> = _detectionEnabled.asStateFlow()

    private val _selectedRouteId = MutableStateFlow(_scenes.value.firstOrNull()?.sceneId ?: "home_east")
    val selectedRouteId: StateFlow<String> = _selectedRouteId.asStateFlow()

    private val _lastMatchedPackLabel = MutableStateFlow<String?>("等待激活识别")
    val lastMatchedPackLabel: StateFlow<String?> = _lastMatchedPackLabel.asStateFlow()

    private val _lastOrbStats = MutableStateFlow("识别已就绪，请先在「路线」录制并标注")
    val lastOrbStats: StateFlow<String> = _lastOrbStats.asStateFlow()

    private val _indoorVisualTestMode = MutableStateFlow(false)
    val indoorVisualTestMode: StateFlow<Boolean> = _indoorVisualTestMode.asStateFlow()

    private val _selectedLens = MutableStateFlow(LensType.LENS_1X)
    val selectedLens: StateFlow<LensType> = _selectedLens.asStateFlow()

    private val _decision = MutableStateFlow(
        DecisionOutput(suppressReason = "等待进入地理围栏或识别已启用 ORB 路线")
    )
    val decision: StateFlow<DecisionOutput> = _decision.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _activeSessionDir = MutableStateFlow<File?>(null)
    val activeSessionDir: StateFlow<File?> = _activeSessionDir.asStateFlow()

    private val _sessions = MutableStateFlow<List<SessionInfo>>(recorder.listSessions())
    val sessions: StateFlow<List<SessionInfo>> = _sessions.asStateFlow()

    private val _candidateLabels = MutableStateFlow<List<LabelEntry>>(emptyList())
    val candidateLabels: StateFlow<List<LabelEntry>> = _candidateLabels.asStateFlow()

    private val _selectedVideoUri = MutableStateFlow<Uri?>(null)
    val selectedVideoUri: StateFlow<Uri?> = _selectedVideoUri.asStateFlow()

    private val _selfCheckResults = MutableStateFlow<List<SelfCheckResult>>(emptyList())
    val selfCheckResults: StateFlow<List<SelfCheckResult>> = _selfCheckResults.asStateFlow()

    val gpsSnapshot: StateFlow<GpsSnapshot> = locationTracker.snapshot
    val indoorScanSnapshot: StateFlow<IndoorScanSnapshot> = indoorBeaconScanner.snapshot
    private val _matchedIndoorBeaconText = MutableStateFlow<String?>(null)
    val matchedIndoorBeaconText: StateFlow<String?> = _matchedIndoorBeaconText.asStateFlow()
    val gatewayConfig: StateFlow<GatewayConfig> = dispatcher.config
    val dispatchLogs = dispatcher.logs
    val lastEsp32Hex = dispatcher.lastEsp32Hex
    val wsState = dispatcher.wsState

    private val voiceLock = Any()
    private var lastGeoStateForVoice: GeoState = GeoState.OUT_OF_FENCE
    private var lastVisualLockedRouteKey: String? = null
    private var lastActivationVoiceAtMs: Long = 0L

    @Volatile private var activeCamera: CameraCalibration? = null
    var lastBoundCamera: CameraCalibration? = null
        private set

    fun bindRecognitionCamera(camera: CameraCalibration?) {
        activeCamera = null
        stateMachine.resetSession()
        _visualHit.value = null
        _yoloDetections.value = emptyList()
        _matchedIndoorBeaconText.value = null
        _decision.value = DecisionOutput(suppressReason = "等待镜头就绪")
        if (camera != null) {
            _selectedLens.value = camera.lens
            lastBoundCamera = camera
        }
        activeCamera = camera
    }

    fun setDetectionEnabled(enabled: Boolean) {
        _detectionEnabled.value = enabled
        AppLogManager.i("AppContainer", if (enabled) "开启实时视频检测" else "暂停实时视频检测")
        if (!enabled) {
            _lastOrbStats.value = "视频检测已手动暂停"
            _visualHit.value = null
            _yoloDetections.value = emptyList()
        }
    }

    fun setIndoorVisualTestMode(enabled: Boolean) {
        _indoorVisualTestMode.value = enabled
        stateMachine.resetSession()
        lastVisualLockedRouteKey = null
        if (enabled && gatewayConfig.value.visualActivationVoiceEnabled) {
            dispatcher.speakActivationNotice("VISUAL_MODE", "已开启纯视觉场景识别")
        }
    }

    fun setSelectedRoute(routeId: String) {
        _selectedRouteId.value = routeId
    }

    fun createScene(name: String): SceneRecord {
        val cleanName = name.trim().ifBlank { "新场景" }
        val ascii = cleanName.replace(Regex("[^a-zA-Z0-9._-]"), "")
        val sceneId = if (ascii.length >= 2) ascii.lowercase() else "scene_${System.currentTimeMillis() % 100000}"
        val created = routePackStore.createOrUpdateScene(sceneId, cleanName)
        _scenes.value = routePackStore.loadAllScenes()
        _selectedRouteId.value = created.sceneId
        AppLogManager.i("AppContainer", "新建场景: ${created.name} (${created.sceneId})")
        return created
    }

    fun toggleSceneEnabled(sceneId: String, enabled: Boolean) {
        routePackStore.toggleSceneEnabled(sceneId, enabled)
        _scenes.value = routePackStore.loadAllScenes()
        stateMachine.resetSession()
        AppLogManager.i("AppContainer", "场景状态切换: $sceneId -> enabled=$enabled")
    }

    fun updateSceneDatasets(sceneId: String, datasetIds: List<String>) {
        routePackStore.setSceneDatasets(sceneId, datasetIds)
        _scenes.value = routePackStore.loadAllScenes()
        stateMachine.resetSession()
        AppLogManager.i("AppContainer", "场景 $sceneId 关联数据集: ${datasetIds.size} 个")
    }

    fun updateSceneGeoFenceToCurrentGps(sceneId: String, radiusMeters: Double = 150.0): Boolean {
        val gps = gpsSnapshot.value
        if (!gps.isFresh()) {
            return false
        }
        val fence = GeoFence(gps.lat, gps.lon, radiusMeters)
        routePackStore.updateSceneGeoFence(sceneId, fence)
        _scenes.value = routePackStore.loadAllScenes()
        stateMachine.resetSession()
        AppLogManager.i("AppContainer", "更新场景 $sceneId GPS围栏: ${gps.lat}, ${gps.lon} (R=${radiusMeters}m)")
        return true
    }

    fun clearSceneGeoFence(sceneId: String) {
        routePackStore.updateSceneGeoFence(sceneId, null)
        _scenes.value = routePackStore.loadAllScenes()
        stateMachine.resetSession()
        AppLogManager.i("AppContainer", "清除场景 $sceneId GPS围栏")
    }

    fun deleteScene(sceneId: String) {
        routePackStore.deleteScene(sceneId)
        val loaded = routePackStore.loadAllScenes()
        _scenes.value = loaded
        if (_selectedRouteId.value == sceneId) {
            _selectedRouteId.value = loaded.firstOrNull()?.sceneId ?: "home_east"
        }
        stateMachine.resetSession()
        AppLogManager.i("AppContainer", "已删除场景: $sceneId")
    }

    // -------------------- 数据集录制与标定 CRUD --------------------

    fun createDatasetVideoOutputFile(datasetName: String): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeName = datasetName.trim().take(40).replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "dataset" }
        val id = UUID.randomUUID().toString().take(8)
        val dir = File(appContext.noBackupFilesDir, "dataset_captures/${stamp}_${safeName}_$id")
        check(dir.mkdirs()) { "无法创建录制目录" }
        return File(dir, "video.mp4")
    }

    fun saveDataset(
        existingPackId: String? = null,
        datasetName: String,
        videoUri: Uri,
        declaredLens: LensType?,
        videoPathHint: String = "",
        labels: List<LabelEntry>,
        approach: String = "南向北",
        lighting: String = "白天",
        allowGarageInherit: Boolean = false,
        attachSceneIds: List<String> = emptyList(),
        enableSemanticExport: Boolean = true,
        voiceMemos: List<VoiceMemoEntry> = emptyList(),
        excludedReferenceSignals: Set<String> = emptySet(),
        routeReferenceSignals: Set<String>? = null,
        recordedFence: GeoFence? = null,
        onComplete: (Result<OrbRoutePack>) -> Unit
    ) {
        ioScope.launch {
            val gps = gpsSnapshot.value
            val existing = existingPackId?.let { id -> _orbRoutePacks.value.firstOrNull { it.packId == id } }
            val sameVideo = existing?.takeIf { it.videoPath == videoPathHint }
            val recorded = runCatching { recordedCamera(videoUri) }.getOrElse {
                withContext(Dispatchers.Main) { onComplete(Result.failure(IllegalArgumentException("采集镜头信息无效，请核对原视频"))) }
                return@launch
            }
            val sourceLens = recorded?.first ?: sameVideo?.lens ?: declaredLens
            if (sourceLens == null) {
                withContext(Dispatchers.Main) { onComplete(Result.failure(IllegalArgumentException("请选择视频采集倍率"))) }
                return@launch
            }
            val fence = recordedFence ?: existing?.fence ?: if (gps.isFresh()) {
                GeoFence(gps.lat, gps.lon, 150.0)
            } else {
                GeoFence(0.0, 0.0, 0.0)
            }
            val result = routePackStore.saveDatasetFromVideo(
                context = appContext,
                orbEngine = orbEngine,
                existingPackId = existingPackId,
                datasetName = datasetName,
                videoUri = videoUri,
                videoPathHint = videoPathHint,
                labels = labels,
                fence = fence,
                allowGarageInherit = allowGarageInherit,
                approach = approach,
                lighting = lighting,
                lens = sourceLens,
                calibration = recorded?.second ?: sameVideo?.calibration,
                onnxEngine = onnxVisualEngine,
                enableSemanticExport = enableSemanticExport,
                voiceMemos = voiceMemos,
                excludedReferenceSignals = excludedReferenceSignals,
                routeReferenceSignals = routeReferenceSignals
            )
            result.onSuccess { pack ->
                if (attachSceneIds.isNotEmpty()) {
                    val allScenes = routePackStore.loadAllScenes()
                    attachSceneIds.forEach { targetSceneId ->
                        val sc = allScenes.firstOrNull { it.sceneId == targetSceneId }
                        if (sc != null && pack.packId !in sc.datasetIds) {
                            routePackStore.setSceneDatasets(targetSceneId, sc.datasetIds + pack.packId)
                        }
                    }
                }
                _orbReady.value = orbEngine.isReady
                _orbRoutePacks.value = loadRoutePacks()
                _scenes.value = routePackStore.loadAllScenes()
                _lastOrbStats.value = "数据集「${pack.displayName}」已保存: ${pack.keyframes.size} 关键帧"
                AppLogManager.i(
                    "AppContainer",
                    "保存标定数据集成功: ${pack.displayName}, packId=${pack.packId}, 关键帧=${pack.keyframes.size}"
                )
            }.onFailure { err ->
                AppLogManager.e("AppContainer", "保存标定数据集失败: $datasetName", err)
            }
            withContext(Dispatchers.Main) {
                onComplete(result)
            }
        }
    }

    fun updateDatasetMetadata(
        packId: String,
        newName: String,
        approach: String,
        lighting: String,
        allowGarageInherit: Boolean
    ): OrbRoutePack? {
        val updated = routePackStore.updateDatasetMetadata(packId, newName, approach, lighting, allowGarageInherit)
        _orbRoutePacks.value = loadRoutePacks()
        stateMachine.resetSession()
        if (updated != null) {
            AppLogManager.i("AppContainer", "更新数据集信息: ${updated.displayName} ($packId)")
        }
        return updated
    }

    fun enrichDatasetWithDlFeatures(
        packId: String,
        onComplete: (Result<OrbRoutePack>) -> Unit
    ) {
        ioScope.launch {
            val result = routePackStore.enrichPackWithDlFeatures(appContext, packId, onnxVisualEngine)
            result.onSuccess { updated ->
                _orbRoutePacks.value = loadRoutePacks()
                stateMachine.resetSession()
                AppLogManager.i("AppContainer", "补提 M5 深度特征成功: ${updated.displayName} (${updated.dlSummary()})")
            }.onFailure { err ->
                AppLogManager.e("AppContainer", "补提 M5 深度特征失败: $packId", err)
            }
            withContext(Dispatchers.Main) {
                onComplete(result)
            }
        }
    }

    fun setVisionBackendMode(mode: VisionBackendMode) {
        dispatcher.updateConfig { it.copy(visionBackendMode = mode) }
        stateMachine.resetSession()
        AppLogManager.i("AppContainer", "切换视觉识别引擎模式: ${mode.labelZh}")
    }

    fun setAdaptiveLowLightEnabled(enabled: Boolean) {
        dispatcher.updateConfig { it.copy(adaptiveLowLightEnabled = enabled) }
    }

    fun setNnapiEnabled(enabled: Boolean) {
        dispatcher.updateConfig { it.copy(nnapiEnabled = enabled) }
        ioScope.launch {
            onnxModelManager.setNnapiEnabled(enabled)
        }
    }

    fun setObservationEnabled(enabled: Boolean) {
        _observationEnabled.value = enabled
        if (!enabled) _yoloDetections.value = emptyList()
    }

    fun setYoloAssistEnabled(enabled: Boolean) {
        dispatcher.updateConfig { it.copy(yoloAssistEnabled = enabled) }
        if (!enabled && !gatewayConfig.value.yoloTt100kEnabled) _yoloDetections.value = emptyList()
    }

    fun setYoloTt100kEnabled(enabled: Boolean) {
        dispatcher.updateConfig { it.copy(yoloTt100kEnabled = enabled) }
        if (!enabled && !gatewayConfig.value.yoloAssistEnabled) _yoloDetections.value = emptyList()
    }

    fun importOnnxModel(kind: OnnxModelKind, uri: Uri, onComplete: (Result<OnnxModelStatus>) -> Unit) {
        ioScope.launch {
            val res = onnxModelManager.importCustomModel(kind, uri)
            withContext(Dispatchers.Main) {
                onComplete(res)
            }
        }
    }

    fun removeCustomOnnxModel(kind: OnnxModelKind) {
        ioScope.launch {
            onnxModelManager.removeCustomModel(kind)
        }
    }

    fun deleteDataset(packId: String) {
        routePackStore.deleteDataset(packId)
        _orbRoutePacks.value = loadRoutePacks()
        _scenes.value = routePackStore.loadAllScenes()
        stateMachine.resetSession()
        AppLogManager.i("AppContainer", "已删除数据集: $packId")
    }

    fun toggleOrbPackEnabled(packId: String, enabled: Boolean) {
        routePackStore.togglePackEnabled(packId, enabled)
        _orbRoutePacks.value = loadRoutePacks()
        stateMachine.resetSession()
    }

    fun deleteOrbPack(packId: String) {
        routePackStore.deletePack(packId)
        _orbRoutePacks.value = loadRoutePacks()
        stateMachine.resetSession()
    }

    fun startAllSensors() {
        locationTracker.start()
        indoorBeaconScanner.start()
    }

    fun updatePackIndoorFence(packId: String, fence: IndoorBeaconFence) {
        routePackStore.updateIndoorFence(packId, fence)
        _orbRoutePacks.value = loadRoutePacks()
        _scenes.value = routePackStore.loadAllScenes()
        stateMachine.resetSession()
    }

    fun updateSceneIndoorFence(routeId: String, fence: IndoorBeaconFence) {
        routePackStore.updateSceneIndoorFence(routeId, fence)
        _orbRoutePacks.value = loadRoutePacks()
        _scenes.value = routePackStore.loadAllScenes()
        stateMachine.resetSession()
    }

    fun buildCurrentTopIndoorFence(): IndoorBeaconFence {
        val snap = indoorScanSnapshot.value
        val wifis = snap.wifiList.filter { it.rssiDbm >= -85 }.take(3).map { it.id }.toSet()
        val bles = snap.bleList.filter { it.rssiDbm >= -85 }.take(3).map { it.id }.toSet()
        return IndoorBeaconFence(wifiBssids = wifis, bleAddresses = bles, minRssiDbm = -88)
    }

    fun publishOrbRoutePack(
        videoUri: Uri,
        labels: List<LabelEntry>,
        allowGarageInherit: Boolean,
        bindCurrentIndoorBeacons: Boolean = false,
        lighting: String = "白天",
        onComplete: (Result<OrbRoutePack>) -> Unit
    ) {
        ioScope.launch {
            val gps = gpsSnapshot.value
            val fence = if (gps.valid) {
                GeoFence(gps.lat, gps.lon, 150.0)
            } else {
                GeoFence(31.2304, 121.4737, 150.0)
            }
            val indoorFence = if (bindCurrentIndoorBeacons) buildCurrentTopIndoorFence() else IndoorBeaconFence()
            val result = routePackStore.buildAndSaveFromVideo(
                context = appContext,
                orbEngine = orbEngine,
                videoUri = videoUri,
                labels = labels,
                fence = fence,
                allowGarageInherit = allowGarageInherit,
                indoorFence = indoorFence,
                lighting = lighting
            )
            result.onSuccess { pack ->
                _orbReady.value = orbEngine.isReady
                _orbRoutePacks.value = loadRoutePacks()
                _scenes.value = routePackStore.loadAllScenes()
                _lastMatchedPackLabel.value = pack.displayName
                _lastOrbStats.value = "已发布 ${pack.displayName}: ${pack.keyframes.size} 关键帧 / ${pack.totalKeypoints()} ORB特征点"
                AppLogManager.i(
                    "AppContainer",
                    "ORB 路线包发布成功: ${pack.displayName}, 关键帧=${pack.keyframes.size}, 特征点=${pack.totalKeypoints()}"
                )
            }.onFailure { err ->
                AppLogManager.e("AppContainer", "ORB 路线包发布失败", err)
            }
            withContext(Dispatchers.Main) {
                onComplete(result)
            }
        }
    }

    fun startRecordingSession(): File {
        val dir = recorder.startSession(_selectedRouteId.value, _selectedLens.value)
        _activeSessionDir.value = dir
        _isRecording.value = true
        AppLogManager.i("AppContainer", "开始录制采集会话: scene=${_selectedRouteId.value}, dir=${dir.name}")
        return dir
    }

    fun stopRecordingSession() {
        recorder.stopSession()
        _isRecording.value = false
        _activeSessionDir.value = null
        refreshSessions()
        AppLogManager.i("AppContainer", "停止录制采集会话")
    }

    fun refreshSessions() {
        _sessions.value = recorder.listSessions()
    }

    fun recordedCamera(uri: Uri) = if (uri.scheme == "file") {
        uri.path?.let { DatasetCapture.recordedCamera(appContext, File(it), legacyMainOnly) }
    } else null

    fun onCameraYPlaneFrame(yPlane: ByteBuffer, width: Int, height: Int, rowStride: Int, camera: CameraCalibration) {
        if (activeCamera !== camera) return
        val lens = camera.lens
        val gps = gpsSnapshot.value
        val now = System.currentTimeMillis()
        if (_isRecording.value) {
            recorder.appendTelemetry(now, lens, gps.valid, gps.lat, gps.lon, gps.accuracyM)
        }
        if (!_detectionEnabled.value) {
            return
        }

        val allPacksById = _orbRoutePacks.value.associateBy { it.packId }
        val groups = _beaconGroups.value
        val activeScenes = _scenes.value.filter { it.enabled }
        val gpsEffectiveValid = gps.isFresh(now)

        data class ActiveCandidate(
            val scene: SceneRecord,
            val pack: OrbRoutePack,
            val indoorFence: IndoorBeaconFence,
            val effectiveGeoFence: GeoFence
        ) {
            val logicalKey: String get() = "${scene.sceneId}::${pack.packId}"
        }

        val sceneBoundCandidates = activeScenes.flatMap { scene ->
            val effectiveIndoor = RoutePackStore.resolveEffectiveIndoorFence(scene, groups)
            scene.datasetIds.mapNotNull { dsId ->
                val pack = allPacksById[dsId]
                if (pack != null && pack.enabled && camera.matches(pack.lens, pack.calibration)) {
                    val effectiveGeo = when {
                        scene.geoFence != null && scene.geoFence.radiusMeters > 0.0 -> scene.geoFence
                        pack.fence.radiusMeters > 0.0 -> pack.fence
                        else -> GeoFence(0.0, 0.0, 0.0)
                    }
                    ActiveCandidate(scene, pack, effectiveIndoor, effectiveGeo)
                } else {
                    null
                }
            }
        }

        if (sceneBoundCandidates.isNotEmpty() && orbEngine.init()) {
            _orbReady.value = true
            val scanSnap = indoorScanSnapshot.value
            val referenceScan = if (sceneBoundCandidates.any { !it.pack.routeReferenceSignals.isNullOrEmpty() }) {
                referenceScan(scanSnap)
            } else IndoorScanSnapshot()
            val beaconScores = sceneBoundCandidates.associate { item ->
                val key = "${item.scene.sceneId}::${item.pack.packId}"
                val references = item.pack.routeReferenceSignals
                val match = if (references == null) {
                    IndoorBeaconMatcher.evaluateFence(item.indoorFence, scanSnap)
                } else {
                    IndoorBeaconMatcher.evaluateFence(
                        IndoorBeaconFence(
                            wifiBssids = references.filter { it.startsWith("wifi:") }.map { it.substringAfter(':') }.toSet(),
                            bleAddresses = references.filter { it.startsWith("ble:") }.map { it.substringAfter(':') }.toSet(),
                            minRssiDbm = -88
                        ),
                        referenceScan
                    )
                }
                key to match
            }
            val bestScoreHit = beaconScores.values.filter { it.matched }.maxByOrNull { it.totalScore }
            _matchedIndoorBeaconText.value = bestScoreHit?.summary

            val candidateList = when {
                _indoorVisualTestMode.value -> sceneBoundCandidates
                else -> sceneBoundCandidates.filter { item ->
                    val inGps = gpsEffectiveValid && item.effectiveGeoFence.radiusMeters > 0.0 &&
                        VisionStateMachine.haversineDistanceMeters(
                            gps.lat,
                            gps.lon,
                            item.effectiveGeoFence.centerLat,
                            item.effectiveGeoFence.centerLon
                        ) <= item.effectiveGeoFence.radiusMeters
                    val key = "${item.scene.sceneId}::${item.pack.packId}"
                    val inBeacon = beaconScores[key]?.matched == true
                    inGps || inBeacon || (!gpsEffectiveValid && item.pack.allowGarageInherit)
                }
            }

            if (candidateList.isEmpty()) {
                _lastMatchedPackLabel.value = "已关联 ${sceneBoundCandidates.size} 个同镜头样本"
                val out = DecisionOutput(
                    command = CommandType.NONE,
                    geoState = if (gpsEffectiveValid) GeoState.OUT_OF_FENCE else GeoState.GPS_LOST_UNVERIFIED,
                    suppressReason = if (gpsEffectiveValid) "out_of_fence" else "gps_lost_unverified"
                )
                updateDecisionAndNotifyActivation(out, now)
                _visualHit.value = null
                _lastOrbStats.value = "OpenCV ORB | 等待接近已录制场景"
                return
            }

            val cfg = gatewayConfig.value
            val observe = _observationEnabled.value
            val hybrid = hybridEngine.matchAcrossPacks(
                yPlane = yPlane,
                width = width,
                height = height,
                rowStride = rowStride,
                packs = candidateList.map {
                    MultiPackMatchInput(
                        packId = "${it.scene.sceneId}::${it.pack.packId}",
                        templates = it.pack.keyframes,
                        logicalRouteKey = it.logicalKey
                    )
                },
                mode = cfg.visionBackendMode,
                adaptiveLowLight = cfg.adaptiveLowLightEnabled,
                yoloAssistEnabled = cfg.yoloAssistEnabled && observe,
                yoloTt100kEnabled = cfg.yoloTt100kEnabled && observe
            )
            if (activeCamera !== camera) return
            _illumination.value = hybrid.illumination
            _yoloDetections.value = hybrid.yoloDetections

            if (hybrid.ambiguousConflict) {
                val bestConfPct = ((hybrid.bestDetail?.fusedConfidence ?: 0.0) * 100).toInt()
                val secondConfPct = (hybrid.secondBestScore * 100).toInt()
                _lastOrbStats.value =
                    "${hybrid.backendUsed.labelZh} | ${hybrid.illumination.level.labelZh} | 多场景候选冲突静默 ($bestConfPct% vs $secondConfPct%) | ${"%.1f".format(hybrid.latencyMs)}ms"
                _decision.value = DecisionOutput(
                    command = CommandType.NONE,
                    geoState = if (gpsEffectiveValid) GeoState.IN_FENCE else if (bestScoreHit != null) GeoState.INDOOR_BEACON_FENCE else GeoState.GPS_LOST_UNVERIFIED,
                    suppressReason = "ambiguous_conflict",
                    latencyMs = hybrid.latencyMs
                )
                _visualHit.value = null
                return
            }

            val detail = hybrid.bestDetail
            val activeKey = stateMachine.currentActiveRouteId()
            val matchedItem = if (detail?.bestLandmarkId != null) {
                candidateList.firstOrNull {
                    "${it.scene.sceneId}::${it.pack.packId}" == hybrid.bestPackId
                } ?: candidateList.first()
            } else {
                // 单帧未命中时，优先沿用状态机当前活跃路线，避免切走 routeId 打断地库续接与时序窗口
                candidateList.firstOrNull { it.logicalKey == activeKey }
                    ?: candidateList.firstOrNull {
                        "${it.scene.sceneId}::${it.pack.packId}" == hybrid.bestPackId
                    }
                    ?: candidateList.first()
            }
            val matchedPack = matchedItem.pack
            _lastMatchedPackLabel.value = if (detail?.bestLandmarkId != null) {
                "${matchedItem.scene.name} · ${matchedPack.displayName} [${detail.matchedBy}]"
            } else {
                "检测 ${candidateList.size} 个场景数据集中"
            }

            val dlTelemetry = buildString {
                if ((detail?.xfeatInliers ?: 0) > 0) append(" XF:${detail?.xfeatInliers}")
                if ((detail?.vprCosine ?: 0.0) > 0.01) append(" VPR:${"%.2f".format(detail?.vprCosine ?: 0.0)}")
                if (hybrid.yoloDetections.isNotEmpty()) {
                    append(" YOLO:${hybrid.yoloDetections.take(2).joinToString(",") { it.label }}")
                }
            }
            val hitText = if (detail?.bestLandmarkId != null) {
                "命中 ${matchedItem.scene.name}/${matchedPack.displayName} [${detail.matchedBy}] (ORB:${detail.orbInliers}$dlTelemetry)"
            } else {
                "未命中 (${candidateList.size}集, ORB:${detail?.orbInliers ?: 0}$dlTelemetry)"
            }
            _lastOrbStats.value = "${hybrid.backendUsed.labelZh} | ${hybrid.illumination.level.labelZh}(L=${"%.0f".format(hybrid.illumination.meanLuma)}) | KP:${hybrid.orbKeypoints} | $hitText | ${"%.1f".format(hybrid.latencyMs)}ms"

            val matchedKey = "${matchedItem.scene.sceneId}::${matchedPack.packId}"
            val out = stateMachine.processVisualMatch(
                VisualMatchInput(
                    timestampMs = now,
                    lens = lens,
                    lensVerified = true,
                    gpsValid = gpsEffectiveValid,
                    lat = gps.lat,
                    lon = gps.lon,
                    bypassGeoFenceForIndoorTest = _indoorVisualTestMode.value,
                    indoorBeaconMatched = beaconScores[matchedKey]?.matched == true,
                    routeId = matchedItem.logicalKey,
                    routeVersion = matchedPack.routeVersion,
                    approach = "${matchedPack.approach}(${matchedPack.lighting})",
                    allowGarageInherit = matchedPack.allowGarageInherit,
                    fence = matchedItem.effectiveGeoFence,
                    matchedLandmarkId = detail?.bestLandmarkId,
                    matchedSequenceIndex = detail?.bestSequenceIndex ?: -1,
                    confidence = detail?.fusedConfidence ?: 0.0,
                    isTriggerPoint = detail?.isTriggerPoint ?: false,
                    triggerCommand = detail?.triggerCommand ?: CommandType.NONE,
                    leadTimeMs = detail?.leadTimeMs ?: 0,
                    latencyMs = hybrid.latencyMs
                )
            )
            if (activeCamera !== camera) return
            updateDecisionAndNotifyActivation(out, now)
            _visualHit.value = VisualHit(
                region = detail?.hitRegion,
                landmarkId = detail?.bestLandmarkId,
                matchedBy = detail?.matchedBy ?: "NONE",
                confidence = detail?.fusedConfidence ?: 0.0,
                command = out.command
            )
            if (out.command != CommandType.NONE) {
                dispatcher.dispatch(
                    command = out.command,
                    routeId = matchedItem.scene.sceneId,
                    routeVersion = matchedPack.routeVersion,
                    approach = matchedPack.approach,
                    lens = lens,
                    confidence = out.confidence,
                    matchedFrames = out.matchedFrames,
                    leadTimeMs = out.leadTimeMs,
                    geoState = out.geoState,
                    landmarkId = out.landmarkId,
                    latencyMs = out.latencyMs
                )
            }
            return
        }

        if (activeCamera !== camera) return
        val enabledPacks = activeScenes.flatMap { it.datasetIds }.mapNotNull(allPacksById::get).filter { it.enabled }
        _lastMatchedPackLabel.value = when {
            _orbRoutePacks.value.isEmpty() -> "尚未建立数据集"
            sceneBoundCandidates.isNotEmpty() -> "ORB 未就绪"
            enabledPacks.any { it.lens == lens } -> "倍率相同，摄像头配置不同"
            enabledPacks.isNotEmpty() -> "当前 ${lens.wireName} 与样本镜头 ${enabledPacks.map { it.lens.wireName }.distinct().joinToString()} 不符"
            else -> "启用场景没有可用样本"
        }
        _lastOrbStats.value = if (_orbRoutePacks.value.isEmpty()) {
            "打开「路线」，选择场景并录制路线"
        } else {
            "已有 ${_orbRoutePacks.value.size} 个路线样本，请检查场景关联、启用状态和镜头"
        }
        _decision.value = DecisionOutput(suppressReason = _lastMatchedPackLabel.value.orEmpty())
        _matchedIndoorBeaconText.value = null
        _yoloDetections.value = emptyList()
        _visualHit.value = null
    }

    @Synchronized
    private fun referenceScan(snapshot: IndoorScanSnapshot): IndoorScanSnapshot {
        val ids = captureSignalIds ?: return IndoorScanSnapshot()
        if (lastRawReferenceScan !== snapshot) {
            lastReferenceScan = snapshot.copy(
                wifiList = snapshot.wifiList.map { it.copy(id = ids.identify("wifi", it.id)) },
                bleList = snapshot.bleList.map { it.copy(id = ids.identify("ble", it.id)) }
            )
            lastRawReferenceScan = snapshot
        }
        return lastReferenceScan
    }

    private fun updateDecisionAndNotifyActivation(newOut: DecisionOutput, nowMs: Long) {
        val cfg = gatewayConfig.value
        var noticeToSpeak: Pair<String, String>? = null
        synchronized(voiceLock) {
            val prevGeo = lastGeoStateForVoice
            lastGeoStateForVoice = newOut.geoState
            _decision.value = newOut

            val routeKey = if (newOut.landmarkId != null) "${newOut.routeId}:${newOut.approach}" else null
            val canSpeakNow = (nowMs - lastActivationVoiceAtMs) >= 6_000L

            // 若本帧直接触发转向播报（LEFT/RIGHT/STRAIGHT），优先播报转向本身，不打断语音
            if (newOut.command != CommandType.NONE) {
                if (routeKey != null) lastVisualLockedRouteKey = routeKey
                return
            }

            if (!canSpeakNow) {
                if (routeKey != null) lastVisualLockedRouteKey = routeKey
                return
            }

            when {
                prevGeo != GeoState.IN_FENCE &&
                    newOut.geoState == GeoState.IN_FENCE &&
                    !_indoorVisualTestMode.value -> {
                    AppLogManager.i("AppContainer", "激活切换: GPS_FENCE -> ${newOut.routeId}")
                    if (cfg.gpsFenceActivationVoiceEnabled) {
                        lastActivationVoiceAtMs = nowMs
                        noticeToSpeak = "GPS_FENCE" to "已进入视觉导航区域，开始识别"
                    }
                }
                prevGeo != GeoState.GARAGE_INHERITED &&
                    newOut.geoState == GeoState.GARAGE_INHERITED -> {
                    AppLogManager.i("AppContainer", "激活切换: GARAGE_INHERIT -> ${newOut.routeId}")
                    if (cfg.garageInheritActivationVoiceEnabled) {
                        lastActivationVoiceAtMs = nowMs
                        noticeToSpeak = "GARAGE_INHERIT" to "已进入地库，切换视觉续接"
                    }
                }
                prevGeo != GeoState.INDOOR_BEACON_FENCE &&
                    newOut.geoState == GeoState.INDOOR_BEACON_FENCE -> {
                    AppLogManager.i("AppContainer", "激活切换: INDOOR_BEACON -> ${newOut.routeId}")
                    if (cfg.indoorBeaconActivationVoiceEnabled) {
                        lastActivationVoiceAtMs = nowMs
                        noticeToSpeak = "INDOOR_BEACON" to "已通过室内信标激活视觉导航"
                    }
                }
                routeKey != null && routeKey != lastVisualLockedRouteKey -> {
                    lastVisualLockedRouteKey = routeKey
                    AppLogManager.i("AppContainer", "视觉锁定场景: ${newOut.routeId} (${newOut.approach})")
                    if (cfg.visualActivationVoiceEnabled) {
                        lastActivationVoiceAtMs = nowMs
                        noticeToSpeak = "VISUAL_LOCK" to "已视觉锁定场景，${newOut.approach}"
                    }
                }
            }
        }
        noticeToSpeak?.let { (cat, msg) -> dispatcher.speakActivationNotice(cat, msg) }
    }

    fun selectVideoForAnnotation(uri: Uri) {
        _selectedVideoUri.value = uri
    }

    fun addCandidateLabel(
        sessionId: String,
        routeId: String,
        approach: String,
        videoSeconds: Double?,
        directionZh: String,
        landmarkNote: String
    ) {
        val cmd = CommandType.fromLabelZh(directionZh)
        val entry = LabelEntry(
            sessionId = sessionId,
            routeId = routeId,
            scenario = "road_recording",
            lens = _selectedLens.value.wireName,
            approach = approach.ifBlank { "未知来向" },
            videoSeconds = videoSeconds,
            replayStep = null,
            direction = directionZh,
            command = cmd.wireName,
            leadTimeMs = 2500,
            landmarkNote = landmarkNote,
            state = "candidate"
        )
        _candidateLabels.value = _candidateLabels.value + entry
    }

    fun clearCandidateLabels() {
        _candidateLabels.value = emptyList()
    }

    fun removeCandidateLabelAt(index: Int) {
        val current = _candidateLabels.value
        if (index in current.indices) {
            _candidateLabels.value = current.toMutableList().apply { removeAt(index) }
        }
    }

    fun importCandidateLabelsFromJson(jsonText: String): Result<Int> = runCatching {
        val imported = LabelEntry.parseFromJsonString(jsonText)
        require(imported.isNotEmpty()) { "导入文件中没有可用的标注记录" }
        _candidateLabels.value = _candidateLabels.value + imported
        AppLogManager.i("AppContainer", "成功导入 JSON 标注 ${imported.size} 条")
        imported.size
    }.onFailure { err ->
        AppLogManager.e("AppContainer", "导入 JSON 标注失败", err)
    }

    fun exportCandidateLabels(targetSessionDirPath: String?): File? {
        val list = _candidateLabels.value
        if (list.isEmpty()) return null
        val file = if (!targetSessionDirPath.isNullOrBlank()) {
            recorder.saveCandidateLabels(File(targetSessionDirPath), list)
        } else {
            recorder.saveStandaloneLabels(list)
        }
        refreshSessions()
        return file
    }

    fun runSelfCheck() {
        _selfCheckResults.value = VisionStateMachine.runAcceptanceSelfCheck()
    }

    fun routes(): List<RouteDefinition> = stateMachine.getRoutes()

    fun release() {
        locationTracker.stop()
        indoorBeaconScanner.stop()
        dispatcher.release()
        onnxModelManager.release()
    }
}
