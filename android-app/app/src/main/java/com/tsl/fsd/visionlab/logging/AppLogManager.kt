package com.tsl.fsd.visionlab.logging

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * 全局运行日志与未捕获异常崩溃记录管理器。
 *
 * - 运行日志写入 `filesDir/logs/app_runtime.log`（超过 2MB 自动轮转为 `app_runtime.log.1`）。
 * - 崩溃日志写入 `filesDir/logs/crash_yyyyMMdd_HHmmss.log`，附带设备信息、完整堆栈与最近 60 行运行日志。
 */
object AppLogManager {
    private const val TAG = "AppLogManager"
    private const val RUNTIME_LOG_NAME = "app_runtime.log"
    private const val RUNTIME_BACKUP_NAME = "app_runtime.log.1"
    private const val MAX_RUNTIME_BYTES = 2L * 1024L * 1024L
    private const val MAX_RECENT_LINES = 60

    private val lock = Any()
    private val recentLines = ArrayDeque<String>(MAX_RECENT_LINES)

    private val _recentLineFlow = MutableStateFlow<List<String>>(emptyList())
    val recentLineFlow: StateFlow<List<String>> = _recentLineFlow.asStateFlow()

    @Volatile
    private var logDir: File? = null

    @Volatile
    private var crashHandlerInstalled = false

    @Volatile
    private var appVersionLabel: String = "unknown"

    fun init(context: Context) {
        val appContext = context.applicationContext ?: context
        val dir = File(appContext.filesDir, "logs")
        val versionInfo = runCatching {
            val pm = appContext.packageManager
            val pkgInfo = pm.getPackageInfo(appContext.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
            "${pkgInfo.versionName ?: "0"} ($code)"
        }.getOrDefault("unknown")
        synchronized(lock) {
            appVersionLabel = versionInfo
        }
        initForDir(dir)
    }

    /**
     * 供单元测试或离线初始化使用的目录绑定入口。
     */
    fun initForDir(dir: File) {
        synchronized(lock) {
            if (!dir.exists()) {
                dir.mkdirs()
            }
            logDir = dir
            recentLines.clear()
            _recentLineFlow.value = emptyList()
        }
    }

    fun installCrashHandler(context: Context) {
        init(context)
        synchronized(lock) {
            if (crashHandlerInstalled) return
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    recordUncaughtException(thread, throwable)
                }
                if (previousHandler != null) {
                    previousHandler.uncaughtException(thread, throwable)
                } else {
                    android.os.Process.killProcess(android.os.Process.myPid())
                    kotlin.system.exitProcess(10)
                }
            }
            crashHandlerInstalled = true
        }
        i(TAG, "全局未捕获异常处理器已启用 (version=$appVersionLabel)")
    }

    fun i(tag: String, message: String) {
        runCatching { Log.i(tag, message) }
        appendEntry("I", tag, message, null)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        runCatching {
            if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message)
        }
        appendEntry("W", tag, message, throwable)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        runCatching {
            if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
        }
        appendEntry("E", tag, message, throwable)
    }

    fun recordUncaughtException(thread: Thread, throwable: Throwable): File? {
        val dir = synchronized(lock) { logDir } ?: return null
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val now = Date()
        val fileStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(now)
        val logStamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(now)
        val deviceModel = runCatching { "${Build.MANUFACTURER} ${Build.MODEL}" }.getOrDefault("unknown")
        val sdkInt = runCatching { Build.VERSION.SDK_INT }.getOrDefault(-1)
        val abi = runCatching { Build.SUPPORTED_ABIS?.joinToString(",") ?: "unknown" }.getOrDefault("unknown")

        val stackTrace = StringWriter().also { sw ->
            PrintWriter(sw).use { pw -> throwable.printStackTrace(pw) }
        }.toString()

        val tailSnapshot: List<String>
        val versionSnapshot: String
        synchronized(lock) {
            tailSnapshot = recentLines.toList()
            versionSnapshot = appVersionLabel
        }

        val crashContent = buildString {
            appendLine("=== TSL FSD VisionLab Crash Report ===")
            appendLine("Time: $logStamp")
            appendLine("AppVersion: $versionSnapshot")
            appendLine("Device: $deviceModel (API $sdkInt, ABI=$abi)")
            appendLine("Thread: ${thread.name} (id=${thread.id})")
            appendLine("Exception: ${throwable::class.java.name}: ${throwable.message ?: ""}")
            appendLine()
            appendLine("--- StackTrace ---")
            append(stackTrace)
            if (!stackTrace.endsWith("\n")) appendLine()
            appendLine()
            appendLine("--- Recent Runtime Log (last ${tailSnapshot.size} lines) ---")
            if (tailSnapshot.isEmpty()) {
                appendLine("(empty)")
            } else {
                tailSnapshot.forEach { appendLine(it) }
            }
        }

        return synchronized(lock) {
            var crashFile = File(dir, "crash_$fileStamp.log")
            if (crashFile.exists()) {
                crashFile = File(dir, "crash_${fileStamp}_${System.currentTimeMillis() % 1000}.log")
            }
            runCatching {
                crashFile.writeText(crashContent, Charsets.UTF_8)
                appendEntryLocked("E", TAG, "捕获未处理异常，已写入崩溃日志 ${crashFile.name}: ${throwable.message}", null)
                crashFile
            }.getOrNull()
        }
    }

    fun listLogFiles(): List<File> {
        val dir = synchronized(lock) { logDir } ?: return emptyList()
        if (!dir.exists()) return emptyList()
        val files = dir.listFiles { file ->
            file.isFile && (file.name.endsWith(".log") || file.name == RUNTIME_BACKUP_NAME)
        } ?: return emptyList()
        return files.sortedWith(
            compareByDescending<File> { it.name.startsWith("crash_") }
                .thenByDescending { it.lastModified() }
                .thenBy { it.name }
        )
    }

    fun hasCrashLogs(): Boolean = listLogFiles().any { it.name.startsWith("crash_") }

    fun crashLogCount(): Int = listLogFiles().count { it.name.startsWith("crash_") }

    fun readTail(file: File, maxLines: Int = 300): String {
        if (!file.exists() || !file.isFile) return "(日志文件不存在)"
        return runCatching {
            val lines = file.readLines(Charsets.UTF_8)
            if (lines.isEmpty()) {
                "(暂无日志内容)"
            } else if (lines.size <= maxLines) {
                lines.joinToString("\n")
            } else {
                val omitted = lines.size - maxLines
                "... (已省略较早的 $omitted 行) ...\n" + lines.takeLast(maxLines).joinToString("\n")
            }
        }.getOrElse { err ->
            "(读取日志失败: ${err.message})"
        }
    }

    fun clearAllLogs() {
        synchronized(lock) {
            val dir = logDir ?: return
            dir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    runCatching { file.delete() }
                }
            }
            recentLines.clear()
            _recentLineFlow.value = emptyList()
        }
        i(TAG, "已清空历史运行与崩溃日志")
    }

    fun exportToDownloads(context: Context, file: File): Result<String> {
        if (!file.exists() || !file.isFile) {
            return Result.failure(IllegalArgumentException("源文件不存在: ${file.name}"))
        }
        val exportName = "tsl_fsd_${file.name}"
        return runCatching {
            val bytes = file.readBytes()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, exportName)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/TslFsdVisionLab")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("无法创建下载目录文件")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: error("无法打开输出流")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (err: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw err
                }
                "Download/TslFsdVisionLab/$exportName"
            } else {
                @Suppress("DEPRECATION")
                val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val targetDir = File(publicDownloads, "TslFsdVisionLab")
                val writableDir = if ((targetDir.exists() || targetDir.mkdirs()) && targetDir.canWrite()) {
                    targetDir
                } else {
                    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                        ?: File(context.filesDir, "exports").apply { mkdirs() }
                }
                val target = File(writableDir, exportName)
                target.writeBytes(bytes)
                target.absolutePath
            }
        }
    }

    private fun appendEntry(level: String, tag: String, message: String, throwable: Throwable?) {
        synchronized(lock) {
            appendEntryLocked(level, tag, message, throwable)
        }
    }

    private fun appendEntryLocked(level: String, tag: String, message: String, throwable: Throwable?) {
        val dir = logDir ?: return
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        val threadName = Thread.currentThread().name
        val baseLine = "$ts $level/$tag [$threadName]: $message"
        val fullEntry = if (throwable != null) {
            val sw = StringWriter()
            PrintWriter(sw).use { pw -> throwable.printStackTrace(pw) }
            "$baseLine\n${sw.toString().trimEnd()}"
        } else {
            baseLine
        }

        fullEntry.lineSequence().forEach { line ->
            if (recentLines.size >= MAX_RECENT_LINES) {
                recentLines.removeFirst()
            }
            recentLines.addLast(line)
        }
        _recentLineFlow.value = recentLines.toList()

        val runtimeFile = File(dir, RUNTIME_LOG_NAME)
        runCatching {
            if (runtimeFile.exists() && runtimeFile.length() >= MAX_RUNTIME_BYTES) {
                val backupFile = File(dir, RUNTIME_BACKUP_NAME)
                if (backupFile.exists()) {
                    backupFile.delete()
                }
                runtimeFile.renameTo(backupFile)
            }
            runtimeFile.appendText("$fullEntry\n", Charsets.UTF_8)
        }
    }
}
