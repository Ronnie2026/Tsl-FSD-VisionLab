package com.tsl.fsd.visionlab.logging

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** One FIFO for writes, review and export. Camera frames never wait for disk or a slow export. */
internal class MatchJournal(
    private val dir: File, private val version: String, enabled: Boolean,
    private val segmentBytes: Long = 2L * 1024 * 1024, private val keep: Int = 12
) {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "match-journal").apply { isDaemon = true } }
        .asCoroutineDispatcher()
    private val pending = AtomicInteger()
    private val dropped = AtomicInteger()
    private val _problem = MutableStateFlow<String?>(null)
    val problem = _problem.asStateFlow()
    private val _enabled = MutableStateFlow(enabled)
    val enabledState = _enabled.asStateFlow()
    private var current: File? = null
    private var catalog: MatchCatalog? = null
    private var start = 0L
    private var run = ""
    private var part = 0
    private var ordinal = 0
    private var lastMs = 0L
    private var bytes = 0L
    private fun files() = dir.listFiles { f -> f.isFile && f.name.startsWith("trace-") && f.extension == "jsonl" }
        .orEmpty().sortedByDescending { it.name }

    private fun offer(frame: Boolean = false, task: () -> Unit) {
        if (frame && pending.get() >= 32) {
            dropped.incrementAndGet()
            return
        }
        pending.incrementAndGet()
        runCatching {
            worker.executor.execute {
                try {
                    task()
                } catch (_: Exception) {
                    current = null
                    _problem.value = "诊断日志写入失败，请检查可用空间"
                } finally { pending.decrementAndGet() }
            }
        }.onFailure { pending.decrementAndGet() }
    }

    private fun write(row: JSONObject) {
        val file = current ?: return
        val data = (row.toString() + "\n").toByteArray()
        file.appendBytes(data)
        bytes += data.size
    }

    private fun open(type: String, data: MatchCatalog) {
        dir.mkdirs()
        val stamp = System.currentTimeMillis()
        val name = "trace-$stamp-$run-${part.toString().padStart(5, '0')}.jsonl"
        current = File(dir, name)
        bytes = 0
        write(data.baseline().put("version",version).put("run",run).put("part",part)
            .put("kind",type).put("created_ms",stamp))
        files().filterNot { it == current }.drop(keep - 1).forEach { it.delete() }
    }

    fun log(data: MatchCatalog, frame: MatchFrame) {
        if (!_enabled.value) return
        offer(frame = true) {
            if (catalog !== data) {
                finish()
                catalog = data
                run = UUID.randomUUID().toString()
                start = frame.time
                lastMs = start
                ordinal = 0
                part = 0
            }
            if (current == null || bytes >= segmentBytes) {
                part++
                open("recognition", data)
            }
            write(frame.encode(data,start).put("n",++ordinal).put("gap_ms",frame.time - lastMs)
                .put("dropped",dropped.getAndSet(0)))
            lastMs = frame.time
        }
    }

    fun calibration(data: MatchCatalog, success: Boolean) {
        if (!_enabled.value) return
        offer {
            finish()
            run = UUID.randomUUID().toString()
            part = 1
            open(if (success) "calibration" else "build_failed", data)
            current = null
        }
    }

    private fun finish() {
        if (current != null) write(JSONObject().put("type","end").put("frames",ordinal)
            .put("dropped",dropped.getAndSet(0)))
        current = null
        catalog = null
    }
    fun endRun() = offer { finish() }
    fun enable(on: Boolean) {
        _enabled.value = on
        if (!on) endRun()
    }
    suspend fun history(): List<File> = withContext(worker) { files() }
    suspend fun summary(file: File) = withContext(worker) { MatchReport.read(file) }
    suspend fun clear() = withContext(worker) {
        finish()
        files().forEach { check(it.delete()) }
        _problem.value = null
    }

    suspend fun export(out: OutputStream, data: MatchCatalog) = withContext(worker) {
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("current.json"))
            zip.write(data.baseline().put("version",version).toString().toByteArray())
            zip.closeEntry()
            files().forEach { file ->
                zip.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun close() {
        endRun()
        worker.close()
    }
}
