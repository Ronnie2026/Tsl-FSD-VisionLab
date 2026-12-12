package com.tsl.fsd.visionlab.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.logging.MatchReport
import com.tsl.fsd.visionlab.logging.traceId
import com.tsl.fsd.visionlab.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@Composable
internal fun DiagnosticSettings(container: AppContainer) {
    val cfg by container.gatewayConfig.collectAsState()
    val journal = container.journal
    val enabled by journal.enabledState.collectAsState()
    val problem by journal.problem.collectAsState()
    var show by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            exporting = true
            val ok = runCatching {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).use {
                        journal.export(it, container.currentCatalog())
                    }
                }
            }.isSuccess
            exporting = false
            Toast.makeText(context, if (ok) "已导出诊断包" else "导出失败，请检查保存位置", Toast.LENGTH_LONG).show()
        }
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.any { granted -> !granted }) {
            Toast.makeText(context, "未获得全部权限，请检查定位和附近设备权限", Toast.LENGTH_LONG).show()
        }
    }
    fun askPermissions(ble: Boolean) {
        val required = mutableListOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        if (ble && Build.VERSION.SDK_INT >= 31) {
            required += Manifest.permission.BLUETOOTH_SCAN
            required += Manifest.permission.BLUETOOTH_CONNECT
        }
        if (required.any { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED })
            permissions.launch(required.toTypedArray())
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardDark),
        border = BorderStroke(1.dp, BorderLine)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("识别诊断日志", Modifier.weight(1f), color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Switch(enabled, container::enableTracing)
            }
            Text("自动对照标定与实测。默认保存在本机，滚动保留最近 12 段，不含原始画面、坐标和信标地址。",
                color = TextSecondary, fontSize = 12.sp)
            problem?.let { Text(it, color = DangerRed) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { show = true }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("查看对比") }
                OutlinedButton(enabled = !exporting, onClick = {
                    export.launch("VisionLab-${System.currentTimeMillis()}.zip")
                }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Text(if (exporting) "导出中…" else "导出诊断包")
                }
            }
            LanSyncPanel(container)
            HorizontalDivider(color = BorderLine)
            Text("识别信号 · GPS 优先", color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("仅在无有效 GPS 或未设围栏时使用辅助信标。以下开关不影响录制采集。", color = TextSecondary, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Wi-Fi 辅助", Modifier.weight(1f), color = TextPrimary, fontSize = 13.sp)
                Switch(cfg.assistWifi, { on ->
                    container.dispatcher.updateConfig { it.copy(assistWifi = on) }
                    if (on) askPermissions(false)
                })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("蓝牙辅助", Modifier.weight(1f), color = TextPrimary, fontSize = 13.sp)
                Switch(cfg.assistBle, { on ->
                    container.dispatcher.updateConfig { it.copy(assistBle = on) }
                    if (on) askPermissions(true)
                })
            }
        }
    }
    if (show) MatchHistory(container) { show = false }
}

@Composable
private fun MatchHistory(container: AppContainer, close: () -> Unit) {
    val journal = container.journal
    val scope = rememberCoroutineScope()
    val packs by container.orbRoutePacks.collectAsState()
    val names = remember(packs) { packs.associate { traceId(it.packId) to it.displayName } }
    var files by remember { mutableStateOf<List<File>>(emptyList()) }
    var selected by remember { mutableStateOf<File?>(null) }
    var report by remember { mutableStateOf<MatchReport?>(null) }
    var loading by remember { mutableStateOf(true) }
    var clearing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        files = journal.history()
        selected = files.firstOrNull()
        loading = false
    }
    LaunchedEffect(selected) {
        report = null
        error = null
        selected?.let { file ->
            runCatching { journal.summary(file) }.onSuccess { report = it }
                .onFailure { error = "记录读取失败，请重新打开" }
        }
    }
    Dialog(onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = BgDark) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("标定与识别对比", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                TextButton(enabled = files.isNotEmpty(), onClick = { clearing = true }) { Text("清空", color = DangerRed) }
                TextButton(onClick = close) { Text("关闭") }
            }
            if (!loading && files.isEmpty()) Text("还没有记录。打开日志开关，进入识别页完成一次测试后再查看。")
            if (files.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    files.forEach { file ->
                        val date = SimpleDateFormat("MM/dd HH:mm:ss", Locale.ROOT)
                            .format(Date(file.name.split("-")[1].toLongOrNull() ?: file.lastModified()))
                        FilterChip(selected == file, onClick = { selected = file }, label = { Text(date, fontSize = 12.sp) })
                    }
                }
            }
            error?.let { Text(it, color = DangerRed) }
            report?.let { result ->
                key(selected) {
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(result.overview(), color = TextPrimary, fontSize = 13.sp)
                        HorizontalDivider(color = BorderLine)
                        Text("命中按每个视角的候选帧统计，含被拦截的匹配。未经过人工核对，不能作为准确率。", color = TextSecondary, fontSize = 11.sp)
                        val rows = remember(result, names) { result.rows(names) }
                        rows.forEach { (heading, values) ->
                            Text(heading, fontSize = 14.sp, color = AccentCyan, fontWeight = FontWeight.Medium)
                            if (values.isNotEmpty()) {
                                val scroll = rememberScrollState()
                                Column(Modifier.horizontalScroll(scroll)) {
                                    values.forEachIndexed { index, cells ->
                                        Row(Modifier.padding(vertical = 3.dp)) {
                                            cells.forEachIndexed { col, text ->
                                                Text(text, Modifier.width(if (col == 0) 74.dp else 60.dp),
                                                    fontSize = 12.sp, color = if (index == 0) TextSecondary else TextPrimary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        result.timeline()?.let { Text(it, fontSize = 12.sp, color = TextPrimary) }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
        }
    }
    if (clearing) AlertDialog(onDismissRequest = { clearing = false }, title = { Text("清空诊断日志？") },
        text = { Text("仅清除本机比对记录，录像、标注和已导出的文件均保留。") },
        confirmButton = { TextButton(onClick = {
            scope.launch {
                clearing = false
                runCatching { journal.clear() }.onSuccess { close() }.onFailure { error = "清除失败" }
            }
        }) { Text("确认清空", color = DangerRed) } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("取消") } })
}
