package com.tsl.fsd.visionlab.engine

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.net.Uri
import com.tsl.fsd.visionlab.logging.AppLogManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.EnumMap

/**
 * M5 ONNX 模型管理器：
 * - 优先加载用户导入的微调模型 (filesDir/models/<name>.onnx)
 * - 其次加载随 APK 打包的预置模型 (assets/models/<name>.onnx)
 * - 支持 NNAPI 硬件加速与安全 CPU 回退
 */
class OnnxModelManager(context: Context) {
    private val appContext = context.applicationContext
    private val modelsDir = File(appContext.filesDir, "models").apply { mkdirs() }
    private val lock = Any()

    private var env: OrtEnvironment? = null
    private val sessions = EnumMap<OnnxModelKind, OrtSession>(OnnxModelKind::class.java)
    private var nnapiEnabled: Boolean = true

    private val _statuses = MutableStateFlow<Map<OnnxModelKind, OnnxModelStatus>>(emptyMap())
    val statuses: StateFlow<Map<OnnxModelKind, OnnxModelStatus>> = _statuses.asStateFlow()

    fun init(useNnapi: Boolean = true) {
        synchronized(lock) {
            nnapiEnabled = useNnapi
            if (env == null) {
                env = runCatching { OrtEnvironment.getEnvironment() }.onFailure {
                    AppLogManager.e(TAG, "OrtEnvironment init failed", it)
                }.getOrNull()
            }
            // Sessions are created lazily on the first request for each model.
        }
    }

    fun setNnapiEnabled(enabled: Boolean) {
        synchronized(lock) {
            if (nnapiEnabled == enabled && sessions.isNotEmpty()) return
            nnapiEnabled = enabled
            reloadAllLocked()
        }
    }

    fun getSession(kind: OnnxModelKind): OrtSession? = synchronized(lock) {
        if (kind !in sessions && kind !in _statuses.value && env != null) loadSingleLocked(kind)
        sessions[kind]
    }

    fun getEnvironment(): OrtEnvironment? = synchronized(lock) {
        env
    }

    fun importCustomModel(kind: OnnxModelKind, uri: Uri): Result<OnnxModelStatus> = runCatching {
        val dst = File(modelsDir, kind.defaultFileName)
        val tmp = File(modelsDir, "${kind.defaultFileName}.tmp")
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            tmp.outputStream().use { out -> input.copyTo(out) }
        } ?: error("无法读取所选 ONNX 文件")
        require(tmp.length() > 1024) { "ONNX 模型文件过小，请检查文件是否完整" }
        if (dst.exists()) dst.delete()
        check(tmp.renameTo(dst)) { "保存模型文件失败" }

        synchronized(lock) {
            if (env == null) env = OrtEnvironment.getEnvironment()
            loadSingleLocked(kind)
            _statuses.value[kind] ?: OnnxModelStatus(kind, false, "未知", "-", "-")
        }
    }.onFailure { err ->
        AppLogManager.e(TAG, "导入自定义 ONNX 模型失败: ${kind.defaultFileName}", err)
    }

    fun removeCustomModel(kind: OnnxModelKind) {
        synchronized(lock) {
            val customFile = File(modelsDir, kind.defaultFileName)
            if (customFile.exists()) customFile.delete()
            loadSingleLocked(kind)
        }
    }

    fun hasCustomModel(kind: OnnxModelKind): Boolean = File(modelsDir, kind.defaultFileName).exists()

    private fun reloadAllLocked() {
        sessions.keys.toList().forEach { loadSingleLocked(it) }
    }

    private fun loadSingleLocked(kind: OnnxModelKind) {
        sessions.remove(kind)?.let { runCatching { it.close() } }
        val ortEnv = env
        if (ortEnv == null) {
            updateStatusLocked(
                OnnxModelStatus(kind, false, "ORT 未就绪", "CPU", error = "OrtEnvironment unavailable")
            )
            return
        }

        val customFile = File(modelsDir, kind.defaultFileName)
        val assetPath = "models/${kind.defaultFileName}"
        val hasAsset = runCatching {
            appContext.assets.open(assetPath).use { true }
        }.getOrDefault(false)

        if (!customFile.exists() && !hasAsset) {
            updateStatusLocked(
                OnnxModelStatus(
                    kind = kind,
                    loaded = false,
                    sourceLabel = "未配置（可导入 .onnx）",
                    provider = "-",
                    inputShape = "-"
                )
            )
            return
        }

        val sourceLabel = if (customFile.exists()) "用户微调导入" else "内置预置模型"
        val modelBytesResult = runCatching {
            if (customFile.exists()) {
                customFile.readBytes()
            } else {
                appContext.assets.open(assetPath).use { it.readBytes() }
            }
        }
        val modelBytes = modelBytesResult.getOrElse { err ->
            updateStatusLocked(
                OnnxModelStatus(kind, false, sourceLabel, "-", error = err.message)
            )
            return
        }

        var provider = "CPU (4T)"
        val session = if (nnapiEnabled) {
            runCatching {
                createSession(ortEnv, modelBytes, kind, useNnapi = true).also { provider = "NNAPI + CPU" }
            }.getOrElse { nnapiErr ->
                AppLogManager.w(TAG, "${kind.defaultFileName} NNAPI 不可用，回退 CPU: ${nnapiErr.message}")
                runCatching {
                    createSession(ortEnv, modelBytes, kind, useNnapi = false).also { provider = "CPU (回退)" }
                }.getOrNull()
            }
        } else {
            runCatching { createSession(ortEnv, modelBytes, kind, useNnapi = false) }.getOrNull()
        }

        if (session == null) {
            updateStatusLocked(
                OnnxModelStatus(kind, false, sourceLabel, provider, error = "ORT 会话创建失败")
            )
            return
        }

        sessions[kind] = session
        val shapeSummary = runCatching {
            session.inputInfo.entries.joinToString(", ") { (name, info) ->
                val tensorInfo = info.info as? ai.onnxruntime.TensorInfo
                val dims = tensorInfo?.shape?.joinToString("x") ?: "?"
                "$name[$dims]"
            }
        }.getOrDefault("?")

        updateStatusLocked(
            OnnxModelStatus(
                kind = kind,
                loaded = true,
                sourceLabel = sourceLabel,
                provider = provider,
                inputShape = shapeSummary
            )
        )
        AppLogManager.i(TAG, "加载 ONNX 成功: ${kind.defaultFileName} ($sourceLabel, $provider, $shapeSummary)")
    }

    private fun createSession(
        env: OrtEnvironment,
        bytes: ByteArray,
        kind: OnnxModelKind,
        useNnapi: Boolean
    ): OrtSession {
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            if (kind == OnnxModelKind.YOLO_LANDMARK || kind == OnnxModelKind.YOLO_TT100K) {
                // Keep detector working memory from being retained between analyses of paused frames.
                setCPUArenaAllocator(false)
                setMemoryPatternOptimization(false)
            }
            if (useNnapi) {
                addNnapi()
            }
        }
        return env.createSession(bytes, opts)
    }

    private fun updateStatusLocked(status: OnnxModelStatus) {
        val next = _statuses.value.toMutableMap()
        next[status.kind] = status
        _statuses.value = next
    }

    fun release() {
        synchronized(lock) {
            sessions.values.forEach { runCatching { it.close() } }
            sessions.clear()
            runCatching { env?.close() }
            env = null
        }
    }

    companion object {
        private const val TAG = "OnnxModelManager"
    }
}
