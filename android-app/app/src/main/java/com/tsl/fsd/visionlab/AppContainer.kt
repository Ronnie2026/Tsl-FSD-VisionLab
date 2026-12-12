package com.tsl.fsd.visionlab

import android.content.Context
import android.net.Uri
import com.tsl.fsd.visionlab.engine.DecisionOutput
import com.tsl.fsd.visionlab.camera.CameraCalibration
import com.tsl.fsd.visionlab.engine.HybridVisualEngine
import com.tsl.fsd.visionlab.engine.IlluminationMetrics
import com.tsl.fsd.visionlab.engine.MultiPackMatchInput
import com.tsl.fsd.visionlab.engine.RecognitionSession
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
import com.tsl.fsd.visionlab.logging.MatchCatalog
import com.tsl.fsd.visionlab.logging.MatchJournal
import com.tsl.fsd.visionlab.logging.MatchFrame
import com.tsl.fsd.visionlab.logging.GateTrace
import com.tsl.fsd.visionlab.sensor.IndoorFenceMatchScore
import com.tsl.fsd.visionlab.engine.HybridEngineResult
import com.tsl.fsd.visionlab.engine.SequenceProgress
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
import com.tsl.fsd.visionlab.recorder.BeaconGroup
import com.tsl.fsd.visionlab.recorder.CaptureSignalIds
import com.tsl.fsd.visionlab.recorder.OrbRoutePack
import com.tsl.fsd.visionlab.recorder.RoutePackStore
import com.tsl.fsd.visionlab.recorder.SceneRecord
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
    val routePackStore = RoutePackStore(appContext)
    private val calibrationBuilder = com.tsl.fsd.visionlab.recorder.CalibrationBuilder(routePackStore)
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
    private val _observationEnabled = MutableStateFlow(false)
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

    private val tracePrefs = appContext.getSharedPreferences("diagnostics", Context.MODE_PRIVATE)
    internal val journal = MatchJournal(File(appContext.noBackupFilesDir, "match_journal"),
        BuildConfig.VERSION_NAME, tracePrefs.getBoolean("enabled", true))
    private var traceCatalog: MatchCatalog? = null
    internal fun currentCatalog() = MatchCatalog(_scenes.value, _orbRoutePacks.value,
        activeCamera ?: lastBoundCamera, gatewayConfig.value.visionBackendMode)

    internal fun enableTracing(enabled: Boolean) {
        tracePrefs.edit().putBoolean("enabled", enabled).apply()
        journal.enable(enabled)
    }

    private val sceneAlerts = com.tsl.fsd.visionlab.engine.SceneAlerts()
    internal val chimes = com.tsl.fsd.visionlab.gateway.SceneChimePlayer()

    @Volatile private var activeCamera: CameraCalibration? = null
    var lastBoundCamera: CameraCalibration? = null
        private set

    @Synchronized
    fun bindRecognitionCamera(camera: CameraCalibration?) {
        generation.incrementAndGet()
        traceCatalog = null
        journal.endRun()
        recognition.reset()
        sceneAlerts.reset()
        hybridEngine.clearObservations()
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

    private val generation = java.util.concurrent.atomic.AtomicLong()
    private val recognition = RecognitionSession()

    @Synchronized
    fun setDetectionEnabled(enabled: Boolean) {
        generation.incrementAndGet()
        traceCatalog = null
        journal.endRun()
        stateMachine.resetSession()
        hybridEngine.clearObservations()
        recognition.reset()
        sceneAlerts.reset()
        _decision.value = DecisionOutput(suppressReason = if (enabled) "正在确认路线" else "已暂停")
        _detectionEnabled.value = enabled
        AppLogManager.i("AppContainer", if (enabled) "开启实时视频检测" else "暂停实时视频检测")
        if (!enabled) {
            _lastOrbStats.value = "视频检测已手动暂停"
            _visualHit.value = null
            _yoloDetections.value = emptyList()
        }
    }

    @Synchronized
    fun setIndoorVisualTestMode(enabled: Boolean) {
        generation.incrementAndGet()
        traceCatalog = null
        journal.endRun()
        recognition.reset()
        sceneAlerts.reset()
        _indoorVisualTestMode.value = enabled
        stateMachine.resetSession()
    }

    fun createScene(name: String): SceneRecord {
        val cleanName = name.trim().ifBlank { "新场景" }
        val sceneId = "scene_${java.util.UUID.randomUUID()}"
        val created = routePackStore.createOrUpdateScene(sceneId, cleanName)
        _scenes.value = routePackStore.loadAllScenes()
        AppLogManager.i("AppContainer", "新建场景: ${created.name} (${created.sceneId})")
        return created
    }

    fun toggleSceneEnabled(sceneId: String, enabled: Boolean) {
        routePackStore.toggleSceneEnabled(sceneId, enabled)
        _scenes.value = routePackStore.loadAllScenes()
        stateMachine.resetSession()
        AppLogManager.i("AppContainer", "场景状态切换: $sceneId -> enabled=$enabled")
    }

    fun setScenePolicy(sceneId: String, policy: VisionBackendMode?) {
        routePackStore.setScenePolicy(sceneId, policy)
        _scenes.value = routePackStore.loadAllScenes()
    }

    fun updateSceneDatasets(sceneId: String, datasetIds: List<String>) {
        routePackStore.setSceneDatasets(sceneId, datasetIds)
        _scenes.value = routePackStore.loadAllScenes()
        stateMachine.resetSession()
        AppLogManager.i("AppContainer", "场景 $sceneId 关联数据集: ${datasetIds.size} 个")
    }

    fun saveSceneFence(sceneId: String, radius: Int, useCurrent: Boolean): Boolean {
        if (radius !in 50..1000) return false
        val center = if (useCurrent) {
            val gps = gpsSnapshot.value
            if (!gps.isFresh()) return false
            GeoFence(gps.lat, gps.lon, radius.toDouble())
        } else {
            _scenes.value.firstOrNull { it.sceneId == sceneId }?.geoFence
                ?.copy(radiusMeters = radius.toDouble()) ?: return false
        }
        routePackStore.updateSceneGeoFence(sceneId, center)
        _scenes.value = routePackStore.loadAllScenes()
        stateMachine.resetSession()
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
        groupId: String?,
        groupName: String?,
        activate: Boolean,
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
            val result = calibrationBuilder.saveDatasetFromVideo(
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
                groupId = groupId,
                groupName = groupName,
                activate = activate,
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
            journal.calibration(currentCatalog(), result.isSuccess)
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

    fun stopSensors() {
        indoorBeaconScanner.stop()
        locationTracker.stop()
    }

    fun startRecognitionSensors() {
        locationTracker.start()
        val cfg = gatewayConfig.value
        if (cfg.assistWifi || cfg.assistBle) indoorBeaconScanner.start(cfg.assistWifi, cfg.assistBle)
    }

    fun recordedCamera(uri: Uri) = if (uri.scheme == "file") {
        uri.path?.let { DatasetCapture.recordedCamera(appContext, File(it), legacyMainOnly) }
    } else null

    private val powerManager = appContext.getSystemService(android.os.PowerManager::class.java)
    @Volatile var frameIntervalMs = 300L
        private set

    fun onCameraYPlaneFrame(yPlane: ByteBuffer, width: Int, height: Int, rowStride: Int, camera: CameraCalibration) {
        if (activeCamera !== camera) return
        val token = generation.get()
        val lens = camera.lens
        val gps = gpsSnapshot.value
        val now = System.currentTimeMillis()
        if (!_detectionEnabled.value) {
            return
        }

        val sampledAt = android.os.SystemClock.elapsedRealtime()
        val allPacksById = _orbRoutePacks.value.associateBy { it.packId }
        val groups = _beaconGroups.value
        val activeScenes = _scenes.value.filter { it.enabled }
        val gpsEffectiveValid = gps.isFresh(now)

        val sceneBoundCandidates = recognition.candidates(activeScenes, allPacksById, groups, camera)

        fun inGps(item: RecognitionSession.ActiveCandidate) =
            gpsEffectiveValid && item.effectiveGeoFence.radiusMeters > 0.0 &&
                VisionStateMachine.haversineDistanceMeters(gps.lat, gps.lon,
                    item.effectiveGeoFence.centerLat, item.effectiveGeoFence.centerLon
                ) <= item.effectiveGeoFence.radiusMeters

        fun trace(
            decision: DecisionOutput, scores: Map<String, IndoorFenceMatchScore> = emptyMap(),
            eligible: List<RecognitionSession.ActiveCandidate> = emptyList(),
            result: HybridEngineResult? = null, used: String? = null,
            previous: String? = null, before: SequenceProgress? = null,
            chime: String? = null, speech: String? = null, heat: Int? = null
        ) {
            if (!journal.enabledState.value || token != generation.get()) return
            val mode = gatewayConfig.value.visionBackendMode
            val data = traceCatalog?.takeIf { it.packs === _orbRoutePacks.value &&
                it.scenes === _scenes.value && it.defaultMode == mode && it.camera == camera }
                ?: MatchCatalog(_scenes.value, _orbRoutePacks.value, camera, mode).also { traceCatalog = it }
            val gates = sceneBoundCandidates.map { item ->
                val score = scores[item.sampleKey]
                GateTrace(item.sampleKey, inGps(item), score?.matched == true, score?.totalScore ?: 0.0,
                    eligible.any { it === item }, (item.scene.policy ?: mode).wireName)
            }
            journal.log(data, MatchFrame(sampledAt, width, height, frameIntervalMs, gpsEffectiveValid,
                _indoorVisualTestMode.value, gates, decision, result, used, previous, before,
                stateMachine.traceProgress(), chime, speech, heat,
                wifi = gatewayConfig.value.assistWifi && !_indoorVisualTestMode.value,
                ble = gatewayConfig.value.assistBle && !_indoorVisualTestMode.value,
                accuracy = gps.accuracyM.takeIf { gpsEffectiveValid },
                satellite = (gps.provider == "gps").takeIf { gpsEffectiveValid }))
        }

        val priorKey = stateMachine.currentActiveRouteId()
        val prior = if (journal.enabledState.value) stateMachine.traceProgress() else null
        if (sceneBoundCandidates.isNotEmpty() && orbEngine.init()) {
            _orbReady.value = true
            val cfg = gatewayConfig.value
            val useBeacons = !_indoorVisualTestMode.value && (cfg.assistWifi || cfg.assistBle)
            val scanSnap = if (!useBeacons) IndoorScanSnapshot() else indoorScanSnapshot.value.let {
                it.copy(wifiList = if (cfg.assistWifi) it.wifiList else emptyList(),
                    bleList = if (cfg.assistBle) it.bleList else emptyList())
            }
            val referenceScan = if (useBeacons && sceneBoundCandidates.any { !it.pack.routeReferenceSignals.isNullOrEmpty() }) {
                referenceScan(scanSnap)
            } else IndoorScanSnapshot()
            val beaconScores = if (!useBeacons) emptyMap() else sceneBoundCandidates.associate { item ->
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

            val candidateList = sceneBoundCandidates.filter { item ->
                RecognitionSession.eligible(_indoorVisualTestMode.value, gpsEffectiveValid,
                    item.effectiveGeoFence.radiusMeters > 0, inGps(item),
                    beaconScores[item.sampleKey]?.matched == true, item.pack.allowGarageInherit)
            }

            if (token != generation.get()) return
            recognition.updatePresence(android.os.SystemClock.elapsedRealtime(), candidateList.isNotEmpty())
            if (candidateList.isEmpty()) {
                frameIntervalMs = 800L
                stateMachine.resetSession()
                _yoloDetections.value = emptyList()
                _lastMatchedPackLabel.value = "已关联 ${sceneBoundCandidates.size} 个同镜头视角"
                val out = DecisionOutput(
                    command = CommandType.NONE,
                    geoState = if (gpsEffectiveValid) GeoState.OUT_OF_FENCE else GeoState.GPS_LOST_UNVERIFIED,
                    suppressReason = if (gpsEffectiveValid) "out_of_fence" else "gps_lost_unverified"
                )
                _decision.value = out
                trace(out, beaconScores, previous = priorKey, before = prior)
                _visualHit.value = null
                _lastOrbStats.value = "OpenCV ORB | 等待接近已录制场景"
                return
            }

            val heat = if (android.os.Build.VERSION.SDK_INT >= 29) powerManager.currentThermalStatus else null
            val budget = com.tsl.fsd.visionlab.engine.InferenceBudget.fromHeat(heat)
            val mode = budget.mode(candidateList.maxOf { it.scene.policy ?: cfg.visionBackendMode })
            frameIntervalMs = budget.interval(mode)
            val hybrid = hybridEngine.matchAcrossPacks(
                yPlane = yPlane,
                width = width,
                height = height,
                rowStride = rowStride,
                packs = candidateList.map {
                    MultiPackMatchInput(
                        packId = "${it.scene.sceneId}::${it.pack.packId}",
                        templates = it.pack.keyframes,
                        logicalRouteKey = it.logicalKey,
                        sceneKey = it.scene.sceneId,
                        mode = budget.mode(it.scene.policy ?: cfg.visionBackendMode)
                    )
                },
                mode = mode,
                adaptiveLowLight = cfg.adaptiveLowLightEnabled,
                yoloAssistEnabled = cfg.yoloAssistEnabled && budget.allowDetection,
                yoloTt100kEnabled = cfg.yoloTt100kEnabled && budget.allowDetection,
                activeSample = stateMachine.currentActiveRouteId()
            )
            if (token != generation.get() || activeCamera !== camera) return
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
                trace(_decision.value, beaconScores, candidateList, hybrid, previous = priorKey,
                    before = prior, heat = heat)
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
                candidateList.firstOrNull { it.sampleKey == activeKey }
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
            _lastOrbStats.value = budget.status + "${hybrid.backendUsed.labelZh} | ${hybrid.illumination.level.labelZh}(L=${"%.0f".format(hybrid.illumination.meanLuma)}) | KP:${hybrid.orbKeypoints} | $hitText | ${"%.1f".format(hybrid.latencyMs)}ms"

            val matchedKey = "${matchedItem.scene.sceneId}::${matchedPack.packId}"
            synchronized(this) {
            if (token != generation.get() || activeCamera !== camera || !_detectionEnabled.value) return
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
                    routeId = matchedItem.sampleKey,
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
            val accepted = out.command == CommandType.NONE || recognition.consume(matchedItem, detail?.bestSequenceIndex ?: -1)
            val effective = if (accepted) out else out.copy(command = CommandType.NONE, suppressReason = "already_announced")
            _decision.value = effective.copy(sceneId = matchedItem.scene.sceneId)
            var chime: String? = null
            var speech: String? = null
            if (gatewayConfig.value.sceneChimeEnabled) {
                sceneAlerts.onMatch(
                    matchedItem.scene.sceneId, effective,
                    pureVisual = _indoorVisualTestMode.value,
                    nowMs = android.os.SystemClock.elapsedRealtime()
                )?.let { chime = it.name; chimes.play(it) }
            }
            _visualHit.value = VisualHit(
                region = detail?.hitRegion,
                landmarkId = detail?.bestLandmarkId,
                matchedBy = detail?.matchedBy ?: "NONE",
                confidence = detail?.fusedConfidence ?: 0.0,
                command = effective.command
            )
            if (effective.command != CommandType.NONE) {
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
                    latencyMs = out.latencyMs,
                    onSpeechRequest = { speech = it }
                )
            }
            trace(effective, beaconScores, candidateList, hybrid, matchedKey, priorKey,
                prior, chime, speech, heat)
            }
            return
        }

        if (activeCamera !== camera || token != generation.get()) return
        frameIntervalMs = 800L
        val enabledPacks = activeScenes.flatMap { it.datasetIds }.mapNotNull(allPacksById::get).filter { it.enabled }
        _lastMatchedPackLabel.value = when {
            _orbRoutePacks.value.isEmpty() -> "尚未建立数据集"
            sceneBoundCandidates.isNotEmpty() -> "ORB 未就绪"
            enabledPacks.any { it.lens == lens } -> "倍率相同，摄像头配置不同"
            enabledPacks.isNotEmpty() -> "当前 ${lens.wireName} 与样本镜头 ${enabledPacks.map { it.lens.wireName }.distinct().joinToString()} 不符"
            else -> "场景内暂无已启用线路"
        }
        _lastOrbStats.value = if (_orbRoutePacks.value.isEmpty()) {
            "打开「场景」，选择地点并录制新线路"
        } else {
            "已有 ${_orbRoutePacks.value.size} 个路线视角，请检查场景关联、启用状态和镜头"
        }
        _decision.value = DecisionOutput(suppressReason = _lastMatchedPackLabel.value.orEmpty())
        val blocked = when {
            allPacksById.isEmpty() -> "empty_library"
            sceneBoundCandidates.isNotEmpty() -> "orb_unavailable"
            enabledPacks.isEmpty() -> "no_enabled_view"
            enabledPacks.any { it.lens == lens } -> "camera_mismatch"
            else -> "lens_mismatch"
        }
        trace(DecisionOutput(suppressReason = blocked), previous = priorKey, before = prior)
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

    fun runSelfCheck() {
        _selfCheckResults.value = VisionStateMachine.runAcceptanceSelfCheck()
    }

    fun routes(): List<RouteDefinition> = stateMachine.getRoutes()

    fun release() {
        ioScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        locationTracker.stop()
        indoorBeaconScanner.stop()
        journal.close()
        chimes.release()
        dispatcher.release()
        onnxModelManager.release()
    }
}
