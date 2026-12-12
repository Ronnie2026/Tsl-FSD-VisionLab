package com.tsl.fsd.visionlab.recorder

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.LensType
import com.tsl.fsd.visionlab.camera.CameraCalibration
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Background collection and storage for a single recording. Camera callbacks own the timeline. */
internal class DatasetCapture(
    context: Context,
    private val videoFile: File,
    val requestedNs: Long,
    private val audioMode: String,
    private val wifiEnabled: Boolean,
    private val bleEnabled: Boolean,
    private val gpsEnabled: Boolean = true,
    private val calibration: CameraCalibration
) {
    val timeline = CaptureTimeline(requestedNs)
    private val directory = checkNotNull(videoFile.parentFile)
    private val writerThread = HandlerThread("DatasetCapture").apply { start() }
    private val worker = Handler(writerThread.looper)
    private var writer: BufferedWriter? = null
    private var failed = false
    private val counts = mutableMapOf<String, Int>()
    private val sensors = CaptureSensors(context, worker, requestedNs, wifiEnabled, bleEnabled, gpsEnabled, ::append)

    @Volatile
    private var endNs = Long.MAX_VALUE
    private var closing = false

    init {
        worker.post {
            runCatching {
                writer = File(directory, TELEMETRY).bufferedWriter()
                sensors.start()
            }.onFailure { fail(it) }
        }
    }

    fun recordStart(callbackNs: Long) {
        timeline.recordStart(callbackNs)
        worker.post {
            append("video_anchor", callbackNs, JSONObject().put("event", "start"))
        }
    }

    fun recordProgress(callbackNs: Long, durationNs: Long) {
        if (callbackNs > endNs || durationNs <= 0) return
        timeline.recordProgress(callbackNs, durationNs)
        worker.post {
            append("video_anchor", callbackNs, JSONObject().put("event", "status")
                .put("recorded_duration_ns", durationNs))
        }
    }

    fun stopSampling(nowNs: Long = SystemClock.elapsedRealtimeNanos()) {
        if (endNs != Long.MAX_VALUE) return
        endNs = nowNs
        worker.post { sensors.stop() }
    }

    fun finish(durationNs: Long, onReady: (Boolean) -> Unit) {
        if (closing) return
        closing = true
        stopSampling()
        val manifest = buildManifest(timeline, requestedNs, endNs, durationNs, audioMode, wifiEnabled, bleEnabled, gpsEnabled)
            .put("capture_lens", calibration.lens.wireName)
            .put(CameraCalibration.KEY, calibration.toJson())
        worker.post {
            runCatching {
                closeWriter()
                check(!failed)
                check(videoFile.isFile && videoFile.length() > 0L)
                manifest.put("record_counts", JSONObject().apply {
                    counts.forEach { (kind, count) -> put(kind, count) }
                })
                val pendingManifest = File(directory, "$MANIFEST.tmp")
                pendingManifest.writeText(manifest.toString(2))
                check(pendingManifest.renameTo(File(directory, MANIFEST)))
            }.onFailure { fail(it) }
            writerThread.quitSafely()
            Handler(Looper.getMainLooper()).post { onReady(!failed) }
        }
    }

    fun abort() {
        if (closing) return
        closing = true
        stopSampling()
        worker.post {
            runCatching { closeWriter() }.onFailure { fail(it) }
            File(directory, TELEMETRY).delete()
            writerThread.quitSafely()
        }
    }

    private fun append(kind: String, timestampNs: Long, data: JSONObject) {
        if (failed || timestampNs < requestedNs || timestampNs > endNs) return
        val output = writer ?: return
        runCatching {
            output.write(data.put("kind", kind).put("elapsed_ns", timestampNs).toString())
            output.newLine()
            counts[kind] = (counts[kind] ?: 0) + 1
        }.onFailure { fail(it) }
    }

    private fun closeWriter() {
        val output = writer
        writer = null
        output?.close()
    }

    private fun fail(error: Throwable) {
        if (!failed) AppLogManager.e("DatasetCapture", "无法保存采集记录", error)
        failed = true
    }

    companion object {
        const val VIDEO = "video.mp4"
        private const val MANIFEST = "manifest.json"
        private const val TELEMETRY = "telemetry.jsonl"

        internal fun buildManifest(
            timeline: CaptureTimeline,
            requestedNs: Long,
            endNs: Long,
            durationNs: Long,
            audioMode: String,
            wifiEnabled: Boolean,
            bleEnabled: Boolean,
            gpsEnabled: Boolean = true
        ): JSONObject = JSONObject()
            .put("schema_version", 1)
            .put("video_file", VIDEO)
            .put("telemetry_file", TELEMETRY)
            .put("clock", "elapsed_realtime_ns")
            .put("capture_requested_ns", requestedNs)
            .put("capture_end_ns", endNs)
            .put("video_zero_elapsed_ns", timeline.videoZeroNs)
            .put("video_duration_ns", durationNs)
            .put("alignment_method", timeline.method)
            .put("alignment_approximate", true)
            .put("anchor_count", timeline.anchorCount)
            .put("anchor_spread_ns", timeline.anchorSpreadNs ?: JSONObject.NULL)
            .put("audio_mode", audioMode)
            .put("wifi_enabled", wifiEnabled)
            .put("ble_enabled", bleEnabled)
            .put("gps_enabled", gpsEnabled)
            .put("signal_id_scheme", "install_hmac_sha256_v1")

        internal fun writeBundle(directory: File, output: OutputStream) {
            ZipOutputStream(output.buffered()).use { zip ->
                zip.setLevel(Deflater.NO_COMPRESSION)
                for (name in listOf(MANIFEST, TELEMETRY, VIDEO)) {
                    zip.putNextEntry(ZipEntry(name))
                    File(directory, name).inputStream().buffered().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }

        fun recordedCamera(context: Context, video: File, legacyMainOnly: Boolean): Pair<LensType, CameraCalibration?>? {
            val dir = bundleDirectory(context, video) ?: return null
            val manifest = JSONObject(File(dir, MANIFEST).readText())
            val calibration = CameraCalibration.read(manifest)
            val lens = captureLensFromManifest(manifest, legacyMainOnly)
            require(calibration == null || calibration.lens == lens)
            require(!manifest.has("capture_lens") || lens != null)
            return lens?.let { it to calibration }
        }

        internal fun captureLensFromManifest(manifest: JSONObject, legacyMainOnly: Boolean): LensType? {
            if (manifest.has("capture_lens")) {
                return LensType.values().firstOrNull { it.wireName == manifest.optString("capture_lens") }
            }
            // Only local pre-fix bundles on a confirmed main-only device qualify.
            return LensType.LENS_1X.takeIf {
                legacyMainOnly && manifest.optInt("schema_version") == 1 && manifest.optString("video_file") == VIDEO
            }
        }

        fun bundleDirectory(context: Context, video: File): File? {
            val parent = video.parentFile ?: return null
            val root = File(context.noBackupFilesDir, "dataset_captures")
            return parent.takeIf {
                it.parentFile == root && video.name == VIDEO && video.isFile &&
                    File(it, MANIFEST).isFile && File(it, TELEMETRY).isFile
            }
        }

        fun listBundles(context: Context): List<File> =
            File(context.noBackupFilesDir, "dataset_captures").listFiles()
                .orEmpty()
                .mapNotNull { bundleDirectory(context, File(it, VIDEO)) }
                .sortedByDescending { it.name }

        fun export(context: Context, directory: File, destination: Uri) {
            try {
                val resolver = context.contentResolver
                val target = resolver.openOutputStream(destination) ?: throw IOException("无法写入导出文件")
                target.use { writeBundle(directory, it) }
            } catch (error: Exception) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, destination) }
                throw error
            }
        }
    }
}
