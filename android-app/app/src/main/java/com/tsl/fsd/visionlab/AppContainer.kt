package com.tsl.fsd.visionlab

import android.content.Context
import android.net.Uri
import com.tsl.fsd.visionlab.engine.DecisionOutput
import com.tsl.fsd.visionlab.engine.FrameInput
import com.tsl.fsd.visionlab.engine.FrameSignatureAnalyzer
import com.tsl.fsd.visionlab.engine.MultiPackMatchInput
import com.tsl.fsd.visionlab.engine.OrbFeatureEngine
import com.tsl.fsd.visionlab.engine.SelfCheckResult
import com.tsl.fsd.visionlab.engine.VisionStateMachine
import com.tsl.fsd.visionlab.engine.VisualMatchInput
import com.tsl.fsd.visionlab.gateway.CommandDispatcher
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GatewayConfig
import com.tsl.fsd.visionlab.model.GeoFence
import com.tsl.fsd.visionlab.model.GeoState
import com.tsl.fsd.visionlab.model.IndoorBeaconFence
import com.tsl.fsd.visionlab.model.LabelEntry
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.model.RouteDefinition
import com.tsl.fsd.visionlab.model.SessionInfo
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

enum class SimScenario(val id: String, val label: String) {
    HOME("home", "小区东门 · 允许左转"),
    GARAGE("garage", "公司地库 · 入库 GPS 失锁"),
    REVERSE("reverse", "反方向经过同一入口"),
    STRANGER("stranger", "陌生地库 · 相似柱号"),
    UNKNOWN("unknown", "地库未知点冷启动")
}

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val stateMachine = VisionStateMachine()
    val orbEngine = OrbFeatureEngine()
    val dispatcher = CommandDispatcher(appContext)
    val recorder = SessionRecorder(appContext)
    val routePackStore = RoutePackStore(appContext)
    val locationTracker = LocationTracker(appContext)
    val indoorBeaconScanner = IndoorBeaconScanner(appContext)

    private val _orbReady = MutableStateFlow(orbEngine.init())
    val orbReady: StateFlow<Boolean> = _orbReady.asStateFlow()

    private val _orbRoutePacks = MutableStateFlow<List<OrbRoutePack>>(routePackStore.loadAllPacks())
    val orbRoutePacks: StateFlow<List<OrbRoutePack>> = _orbRoutePacks.asStateFlow()

    private val _scenes = MutableStateFlow<List<SceneRecord>>(routePackStore.loadAllScenes())
    val scenes: StateFlow<List<SceneRecord>> = _scenes.asStateFlow()

    private val _selectedRouteId = MutableStateFlow(_scenes.value.firstOrNull()?.sceneId ?: "home_east")
    val selectedRouteId: StateFlow<String> = _selectedRouteId.asStateFlow()

    private val _lastMatchedPackLabel = MutableStateFlow<String?>("自动多来向匹配中")
    val lastMatchedPackLabel: StateFlow<String?> = _lastMatchedPackLabel.asStateFlow()

    private val _lastOrbStats = MutableStateFlow("OpenCV ORB 就绪，等待发布本机多来向路线包")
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

    private val _simScenario = MutableStateFlow(SimScenario.HOME)
    val simScenario: StateFlow<SimScenario> = _simScenario.asStateFlow()

    private val _simStepIndex = MutableStateFlow(0)
    val simStepIndex: StateFlow<Int> = _simStepIndex.asStateFlow()

    val gpsSnapshot: StateFlow<GpsSnapshot> = locationTracker.snapshot
    val indoorScanSnapshot: StateFlow<IndoorScanSnapshot> = indoorBeaconScanner.snapshot
    private val _matchedIndoorBeaconText = MutableStateFlow<String?>(null)
    val matchedIndoorBeaconText: StateFlow<String?> = _matchedIndoorBeaconText.asStateFlow()
    val gatewayConfig: StateFlow<GatewayConfig> = dispatcher.config
    val dispatchLogs = dispatcher.logs
    val lastEsp32Hex = dispatcher.lastEsp32Hex
    val wsState = dispatcher.wsState

    private var lastGeoStateForVoice: GeoState = GeoState.OUT_OF_FENCE
    private var lastVisualLockedRouteKey: String? = null
    private var lastActivationVoiceAtMs: Long = 0L

    fun setLens(lens: LensType) {
        _selectedLens.value = lens
        stateMachine.resetSession()
        _decision.value = DecisionOutput(
            geoState = _decision.value.geoState,
            suppressReason = if (lens == LensType.LENS_0_5X) "lens_unverified" else "已切换至 1x 已验镜头"
        )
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
        return created
    }

    fun deleteScene(sceneId: String) {
        routePackStore.deleteScene(sceneId)
        val loaded = routePackStore.loadAllScenes()
        _scenes.value = loaded
        _orbRoutePacks.value = routePackStore.loadAllPacks()
        if (_selectedRouteId.value == sceneId) {
            _selectedRouteId.value = loaded.firstOrNull()?.sceneId ?: "home_east"
        }
        stateMachine.resetSession()
    }

    fun toggleOrbPackEnabled(packId: String, enabled: Boolean) {
        routePackStore.togglePackEnabled(packId, enabled)
        _orbRoutePacks.value = routePackStore.loadAllPacks()
        stateMachine.resetSession()
    }

    fun deleteOrbPack(packId: String) {
        routePackStore.deletePack(packId)
        _orbRoutePacks.value = routePackStore.loadAllPacks()
        stateMachine.resetSession()
    }

    fun startAllSensors() {
        locationTracker.start()
        indoorBeaconScanner.start()
    }

    fun updatePackIndoorFence(packId: String, fence: IndoorBeaconFence) {
        routePackStore.updateIndoorFence(packId, fence)
        _orbRoutePacks.value = routePackStore.loadAllPacks()
        _scenes.value = routePackStore.loadAllScenes()
        stateMachine.resetSession()
    }

    fun updateSceneIndoorFence(routeId: String, fence: IndoorBeaconFence) {
        routePackStore.updateSceneIndoorFence(routeId, fence)
        _orbRoutePacks.value = routePackStore.loadAllPacks()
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
                _orbRoutePacks.value = routePackStore.loadAllPacks()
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

    fun onCameraYPlaneFrame(yPlane: ByteBuffer, width: Int, height: Int, rowStride: Int) {
        val gps = gpsSnapshot.value
        val lens = _selectedLens.value
        val now = System.currentTimeMillis()
        if (_isRecording.value) {
            recorder.appendTelemetry(now, lens, gps.valid, gps.lat, gps.lon, gps.accuracyM)
        }

        val enabledPacks = _orbRoutePacks.value.filter { it.enabled && it.lens == lens }
        if (enabledPacks.isNotEmpty() && orbEngine.init()) {
            _orbReady.value = true
            val scanSnap = indoorScanSnapshot.value
            val beaconScores = enabledPacks.associate { pack ->
                pack.packId to IndoorBeaconMatcher.evaluateFence(pack.indoorFence, scanSnap)
            }
            val bestScoreHit = beaconScores.values.filter { it.matched }.maxByOrNull { it.totalScore }
            _matchedIndoorBeaconText.value = bestScoreHit?.summary

            // 按地面 GPS 围栏 OR 室内 Wi-Fi/BLE 信标加权围栏初筛候选来向包（室内纯视觉调试模式除外）
            val candidatePacks = when {
                _indoorVisualTestMode.value -> enabledPacks
                else -> enabledPacks.filter { pack ->
                    val inGps = gps.valid && VisionStateMachine.haversineDistanceMeters(
                        gps.lat,
                        gps.lon,
                        pack.fence.centerLat,
                        pack.fence.centerLon
                    ) <= pack.fence.radiusMeters
                    val inBeacon = beaconScores[pack.packId]?.matched == true
                    inGps || inBeacon || (!gps.valid && pack.allowGarageInherit)
                }
            }

            if (candidatePacks.isEmpty()) {
                val out = DecisionOutput(
                    command = CommandType.NONE,
                    geoState = if (gps.valid) GeoState.OUT_OF_FENCE else GeoState.GPS_LOST_UNVERIFIED,
                    suppressReason = if (gps.valid) "out_of_fence" else "gps_lost_unverified"
                )
                updateDecisionAndNotifyActivation(out, now)
                _lastOrbStats.value = "OpenCV ORB | 围栏与室内信标均未命中，已跳过比对"
                return
            }

            val multi = orbEngine.matchAcrossPacks(
                yPlane = yPlane,
                width = width,
                height = height,
                rowStride = rowStride,
                packs = candidatePacks.map { MultiPackMatchInput(it.packId, it.keyframes, it.logicalRouteKey) }
            )

            if (multi.ambiguousConflict) {
                val bestInliers = multi.bestMatch?.inliers ?: 0
                _lastOrbStats.value =
                    "OpenCV ORB | KP:${multi.keypointCount} | 多来向冲突静默 ($bestInliers vs ${multi.secondBestInliers}) | ${"%.1f".format(multi.latencyMs)}ms"
                _decision.value = DecisionOutput(
                    command = CommandType.NONE,
                    geoState = if (gps.valid) GeoState.IN_FENCE else if (bestScoreHit != null) GeoState.INDOOR_BEACON_FENCE else GeoState.GPS_LOST_UNVERIFIED,
                    suppressReason = "ambiguous_conflict",
                    latencyMs = multi.latencyMs
                )
                return
            }

            val matchedPack = candidatePacks.firstOrNull { it.packId == multi.bestPackId } ?: candidatePacks.first()
            val match = multi.bestMatch
            _lastMatchedPackLabel.value = if (match?.bestLandmarkId != null) matchedPack.displayName else "自动检索 ${candidatePacks.size} 个来向中"

            val hitText = if (match?.bestLandmarkId != null) {
                "命中 ${matchedPack.approach}[${matchedPack.lighting}]/${match.bestLandmarkId} (内点 ${match.inliers}, 匹配 ${match.goodMatches})"
            } else {
                "未命中 (${candidatePacks.size}个候选, 最佳内点 ${match?.inliers ?: 0})"
            }
            _lastOrbStats.value = "OpenCV ORB | KP:${multi.keypointCount} | $hitText | ${"%.1f".format(multi.latencyMs)}ms"

            val out = stateMachine.processVisualMatch(
                VisualMatchInput(
                    timestampMs = now,
                    lens = lens,
                    lensVerified = true,
                    gpsValid = gps.valid,
                    lat = gps.lat,
                    lon = gps.lon,
                    bypassGeoFenceForIndoorTest = _indoorVisualTestMode.value,
                    indoorBeaconMatched = beaconScores[matchedPack.packId]?.matched == true,
                    routeId = matchedPack.logicalRouteKey,
                    routeVersion = matchedPack.routeVersion,
                    approach = matchedPack.approach,
                    allowGarageInherit = matchedPack.allowGarageInherit,
                    fence = matchedPack.fence,
                    matchedLandmarkId = match?.bestLandmarkId,
                    matchedSequenceIndex = match?.bestSequenceIndex ?: -1,
                    confidence = match?.confidence ?: 0.0,
                    isTriggerPoint = match?.isTriggerPoint ?: false,
                    triggerCommand = match?.triggerCommand ?: CommandType.NONE,
                    leadTimeMs = match?.leadTimeMs ?: 0,
                    latencyMs = multi.latencyMs
                )
            )
            updateDecisionAndNotifyActivation(out, now)
            if (out.command != CommandType.NONE) {
                dispatcher.dispatch(
                    command = out.command,
                    routeId = matchedPack.routeId,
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

        // 未启用本机 ORB 路线包时回退至轻量帧签名占位分析器
        val t0 = System.nanoTime()
        val sig = FrameSignatureAnalyzer.computeSignature8x8(yPlane, width, height, rowStride)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000.0
        val out = stateMachine.processFrame(
            FrameInput(
                timestampMs = now,
                signature = sig,
                lens = lens,
                lensVerified = lens == LensType.LENS_1X,
                gpsValid = gps.valid,
                lat = gps.lat,
                lon = gps.lon,
                gpsAccuracyM = gps.accuracyM,
                latencyMs = elapsedMs
            )
        )
        updateDecisionAndNotifyActivation(out, now)
    }

    private fun updateDecisionAndNotifyActivation(newOut: DecisionOutput, nowMs: Long) {
        val prevGeo = lastGeoStateForVoice
        lastGeoStateForVoice = newOut.geoState
        _decision.value = newOut

        val cfg = gatewayConfig.value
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
                    dispatcher.speakActivationNotice("GPS_FENCE", "已进入视觉导航区域，开始识别")
                }
            }
            prevGeo != GeoState.GARAGE_INHERITED &&
                newOut.geoState == GeoState.GARAGE_INHERITED -> {
                AppLogManager.i("AppContainer", "激活切换: GARAGE_INHERIT -> ${newOut.routeId}")
                if (cfg.garageInheritActivationVoiceEnabled) {
                    lastActivationVoiceAtMs = nowMs
                    dispatcher.speakActivationNotice("GARAGE_INHERIT", "已进入地库，切换视觉续接")
                }
            }
            prevGeo != GeoState.INDOOR_BEACON_FENCE &&
                newOut.geoState == GeoState.INDOOR_BEACON_FENCE -> {
                AppLogManager.i("AppContainer", "激活切换: INDOOR_BEACON -> ${newOut.routeId}")
                if (cfg.indoorBeaconActivationVoiceEnabled) {
                    lastActivationVoiceAtMs = nowMs
                    dispatcher.speakActivationNotice("INDOOR_BEACON", "已通过室内信标激活视觉导航")
                }
            }
            routeKey != null && routeKey != lastVisualLockedRouteKey -> {
                lastVisualLockedRouteKey = routeKey
                AppLogManager.i("AppContainer", "视觉锁定场景: ${newOut.routeId} (${newOut.approach})")
                if (cfg.visualActivationVoiceEnabled) {
                    lastActivationVoiceAtMs = nowMs
                    dispatcher.speakActivationNotice("VISUAL_LOCK", "已视觉锁定场景，${newOut.approach}")
                }
            }
        }
    }

    fun selectSimScenario(scenario: SimScenario) {
        _simScenario.value = scenario
        resetSimulation()
    }

    fun resetSimulation() {
        _simStepIndex.value = 0
        stateMachine.resetSession()
        lastGeoStateForVoice = GeoState.OUT_OF_FENCE
        lastVisualLockedRouteKey = null
        _decision.value = DecisionOutput(suppressReason = "仿真已重置，请点击前进一步")
    }

    fun stepSimulation() {
        val scenario = _simScenario.value
        val step = _simStepIndex.value
        val lens = _selectedLens.value
        val lensVerified = lens == LensType.LENS_1X
        val now = System.currentTimeMillis() + step * 1000L

        val frame: FrameInput = when (scenario) {
            SimScenario.HOME -> when (step) {
                0 -> FrameInput(now, ByteArray(64), lens, lensVerified, true, 31.2000, 121.4000, latencyMs = 12.4)
                1 -> FrameInput(now, FrameSignatureAnalyzer.makeSyntheticSignature(20, 2), lens, lensVerified, true, 31.2304, 121.4737, latencyMs = 15.1)
                else -> FrameInput(now, FrameSignatureAnalyzer.makeSyntheticSignature(100, 1), lens, lensVerified, true, 31.2304, 121.4737, latencyMs = 18.2)
            }
            SimScenario.GARAGE -> when (step) {
                0 -> FrameInput(now, FrameSignatureAnalyzer.makeSyntheticSignature(10, 3), lens, lensVerified, true, 31.2400, 121.4800, latencyMs = 14.0)
                1 -> FrameInput(now, FrameSignatureAnalyzer.makeSyntheticSignature(70, 2), lens, lensVerified, true, 31.2400, 121.4800, latencyMs = 16.3)
                else -> FrameInput(now, FrameSignatureAnalyzer.makeSyntheticSignature(150, 1), lens, lensVerified, false, 0.0, 0.0, latencyMs = 19.5)
            }
            SimScenario.REVERSE -> when (step) {
                0 -> FrameInput(now, FrameSignatureAnalyzer.makeSyntheticSignature(100, 1), lens, lensVerified, true, 31.2304, 121.4737, latencyMs = 14.8)
                else -> FrameInput(now, FrameSignatureAnalyzer.makeSyntheticSignature(20, 2), lens, lensVerified, true, 31.2304, 121.4737, latencyMs = 16.0)
            }
            SimScenario.STRANGER ->
                FrameInput(now, FrameSignatureAnalyzer.makeSyntheticSignature(150, 1), lens, lensVerified, true, 31.5000, 121.9000, latencyMs = 13.7)
            SimScenario.UNKNOWN ->
                FrameInput(now, FrameSignatureAnalyzer.makeSyntheticSignature(150, 1), lens, lensVerified, false, 0.0, 0.0, latencyMs = 13.2)
        }

        val out = stateMachine.processFrame(frame)
        updateDecisionAndNotifyActivation(out, now)
        _simStepIndex.value = (step + 1).coerceAtMost(3)

        if (out.command != CommandType.NONE) {
            dispatcher.dispatch(
                command = out.command,
                routeId = out.routeId,
                routeVersion = out.routeVersion,
                approach = out.approach,
                lens = lens,
                confidence = out.confidence,
                matchedFrames = out.matchedFrames,
                leadTimeMs = out.leadTimeMs,
                geoState = out.geoState,
                landmarkId = out.landmarkId,
                latencyMs = out.latencyMs
            )
        }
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
    }
}
