package com.tsl.fsd.visionlab.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoState
import java.io.File
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.AccentGreenBg
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.DangerRed
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.WarnAmber
import com.tsl.fsd.visionlab.ui.theme.WarnAmberBg

@Composable
fun GatewayScreen(container: AppContainer) {
    val cfg by container.gatewayConfig.collectAsState()
    val logs by container.dispatchLogs.collectAsState()
    val esp32Hex by container.lastEsp32Hex.collectAsState()
    val wsState by container.wsState.collectAsState()
    val lens by container.selectedLens.collectAsState()
    val selfCheckResults by container.selfCheckResults.collectAsState()

    var expandActivationDetails by remember { mutableStateOf(false) }
    var expandExternalDetails by remember { mutableStateOf(false) }
    var showLogDialog by remember { mutableStateOf(false) }
    val crashCount = remember(showLogDialog) { AppLogManager.crashLogCount() }

    val allActivationEnabled = cfg.gpsFenceActivationVoiceEnabled &&
        cfg.garageInheritActivationVoiceEnabled &&
        cfg.visualActivationVoiceEnabled &&
        cfg.indoorBeaconActivationVoiceEnabled

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 语音与提醒设置
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("1. 语音提醒设置", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("本地中文语音播报 (TTS)", color = TextPrimary, fontSize = 13.sp)
                    Switch(
                        checked = cfg.ttsEnabled,
                        onCheckedChange = { container.dispatcher.updateConfig { c -> c.copy(ttsEnabled = it) } }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("场景激活时语音提醒", color = TextPrimary, fontSize = 13.sp)
                        Text("进入 GPS 围栏、地库或室内信标时播报一次", color = TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = allActivationEnabled,
                        onCheckedChange = { enabled ->
                            container.dispatcher.updateConfig {
                                it.copy(
                                    gpsFenceActivationVoiceEnabled = enabled,
                                    garageInheritActivationVoiceEnabled = enabled,
                                    visualActivationVoiceEnabled = enabled,
                                    indoorBeaconActivationVoiceEnabled = enabled
                                )
                            }
                        }
                    )
                }

                Text("试听转向指令语音（L / R / S / C / N）：", color = TextSecondary, fontSize = 11.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CommandType.values().forEach { cmd ->
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = { container.dispatcher.verifyVoiceCommand(cmd) }
                        ) {
                            Text(cmd.shortCode, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Text(
                    text = if (expandActivationDetails) "▾ 收起细分激活开关" else "▸ 细分开关（GPS / 地库 / 室内信标 / 纯视觉）",
                    color = AccentCyan,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable { expandActivationDetails = !expandActivationDetails }
                )

                if (expandActivationDetails) {
                    ActivationToggleRow(
                        title = "GPS 围栏激活提醒",
                        checked = cfg.gpsFenceActivationVoiceEnabled,
                        onPreview = { container.dispatcher.speakActivationNotice("PREVIEW_GPS", "已进入视觉导航区域，开始识别") },
                        onToggle = { v -> container.dispatcher.updateConfig { it.copy(gpsFenceActivationVoiceEnabled = v) } }
                    )
                    ActivationToggleRow(
                        title = "地库续接激活提醒",
                        checked = cfg.garageInheritActivationVoiceEnabled,
                        onPreview = { container.dispatcher.speakActivationNotice("PREVIEW_GARAGE", "已进入地库，切换视觉续接") },
                        onToggle = { v -> container.dispatcher.updateConfig { it.copy(garageInheritActivationVoiceEnabled = v) } }
                    )
                    ActivationToggleRow(
                        title = "室内 Wi-Fi / 蓝牙信标提醒",
                        checked = cfg.indoorBeaconActivationVoiceEnabled,
                        onPreview = { container.dispatcher.speakActivationNotice("PREVIEW_BEACON", "已通过室内信标激活视觉导航") },
                        onToggle = { v -> container.dispatcher.updateConfig { it.copy(indoorBeaconActivationVoiceEnabled = v) } }
                    )
                    ActivationToggleRow(
                        title = "纯视觉 / 视觉锁定提醒",
                        checked = cfg.visualActivationVoiceEnabled,
                        onPreview = { container.dispatcher.speakActivationNotice("PREVIEW_VISUAL", "已开启纯视觉场景识别") },
                        onToggle = { v -> container.dispatcher.updateConfig { it.copy(visualActivationVoiceEnabled = v) } }
                    )
                }
            }
        }

        // 2. 外部指令互通与安全开关
        Card(
            colors = CardDefaults.cardColors(containerColor = if (cfg.externalDispatchEnabled) AccentGreenBg else WarnAmberBg),
            border = BorderStroke(1.dp, if (cfg.externalDispatchEnabled) AccentCyan else WarnAmber),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("2. 外部指令互通（HTTP / WS / ESP32）", color = if (cfg.externalDispatchEnabled) AccentCyan else WarnAmber, fontWeight = FontWeight.Bold, fontSize = 15.sp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (cfg.externalDispatchEnabled) "已开启外部互通下发" else "当前仅语音验证（外发已阻断）",
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        Text("确认语音播报准确后，再打开此开关调用外部接口", color = TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = cfg.externalDispatchEnabled,
                        onCheckedChange = { container.dispatcher.updateConfig { c -> c.copy(externalDispatchEnabled = it) } }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Dry-Run 安全模拟（禁止 ESP32 发 CAN）", color = TextPrimary, fontSize = 12.sp)
                    Switch(
                        checked = cfg.dryRun,
                        onCheckedChange = { container.dispatcher.updateConfig { c -> c.copy(dryRun = it) } }
                    )
                }

                Text(
                    text = if (expandExternalDetails) "▾ 收起接口地址与审计日志" else "▸ 接口地址配置、ESP32 帧预览与日志 (${logs.size})",
                    color = AccentCyan,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable { expandExternalDetails = !expandExternalDetails }
                )

                if (expandExternalDetails) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("HTTP Webhook POST", color = TextPrimary, fontSize = 12.sp)
                        Switch(
                            checked = cfg.webhookEnabled,
                            onCheckedChange = { container.dispatcher.updateConfig { c -> c.copy(webhookEnabled = it) } }
                        )
                    }
                    OutlinedTextField(
                        value = cfg.webhookUrl,
                        onValueChange = { url -> container.dispatcher.updateConfig { it.copy(webhookUrl = url) } },
                        label = { Text("Webhook URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("WebSocket ($wsState)", color = TextPrimary, fontSize = 12.sp)
                        Switch(
                            checked = cfg.webSocketEnabled,
                            onCheckedChange = { container.dispatcher.updateConfig { c -> c.copy(webSocketEnabled = it) } }
                        )
                    }
                    OutlinedTextField(
                        value = cfg.webSocketUrl,
                        onValueChange = { url -> container.dispatcher.updateConfig { it.copy(webSocketUrl = url) } },
                        label = { Text("WebSocket URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { container.dispatcher.connectWebSocket() }) { Text("连接 WS", fontSize = 12.sp) }
                        OutlinedButton(onClick = { container.dispatcher.disconnectWebSocket() }) { Text("断开", fontSize = 12.sp) }
                        Button(onClick = {
                            container.dispatcher.dispatch(
                                command = CommandType.LEFT_TURN,
                                routeId = "manual_test",
                                routeVersion = "v1.0",
                                approach = "manual",
                                lens = lens,
                                confidence = 0.95,
                                matchedFrames = 4,
                                leadTimeMs = 2500,
                                geoState = GeoState.IN_FENCE
                            )
                        }) { Text("测试外发 L", fontSize = 12.sp) }
                    }

                    Text("ESP32 13B 帧：$esp32Hex", color = TextSecondary, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                    logs.take(5).forEach { log ->
                        Text(
                            text = "#${log.seq} [${log.channel}] ${log.command.shortCode} ${log.status} · ${log.detail}",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // 3. 安全规则自检与运行日志
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("3. 核心状态机自检与运行日志", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Button(onClick = { container.runSelfCheck() }, modifier = Modifier.fillMaxWidth()) {
                    Text("运行 TC-01 ~ TC-06 安全规则自检")
                }
                if (selfCheckResults.isNotEmpty()) {
                    val passCount = selfCheckResults.count { it.passed }
                    Text("结果：$passCount / ${selfCheckResults.size} 通过", color = if (passCount == selfCheckResults.size) AccentCyan else WarnAmber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    selfCheckResults.forEach { res ->
                        Text(
                            text = "${if (res.passed) "✓" else "✗"} ${res.caseId} ${res.title} · ${res.detail}",
                            color = if (res.passed) TextSecondary else DangerRed,
                            fontSize = 11.sp
                        )
                    }
                }
                OutlinedButton(
                    onClick = { showLogDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = if (crashCount > 0) {
                        ButtonDefaults.outlinedButtonColors(contentColor = WarnAmber)
                    } else {
                        ButtonDefaults.outlinedButtonColors()
                    }
                ) {
                    Text(
                        if (crashCount > 0) {
                            "查看 / 导出运行与崩溃日志（发现 $crashCount 条崩溃）"
                        } else {
                            "查看 / 导出运行与崩溃日志"
                        }
                    )
                }
            }
        }
    }

    if (showLogDialog) {
        LogViewerDialog(onDismiss = { showLogDialog = false })
    }
}

@Composable
private fun LogViewerDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var refreshTick by remember { mutableIntStateOf(0) }
    val logFiles = remember(refreshTick) { AppLogManager.listLogFiles() }
    var selectedFileName by remember(logFiles) {
        mutableStateOf(logFiles.firstOrNull()?.name ?: "")
    }
    val selectedFile: File? = remember(logFiles, selectedFileName) {
        logFiles.firstOrNull { it.name == selectedFileName } ?: logFiles.firstOrNull()
    }
    val logContent = remember(selectedFile, refreshTick) {
        selectedFile?.let { AppLogManager.readTail(it, maxLines = 300) } ?: "暂无运行或崩溃日志文件"
    }
    var exportStatus by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("运行与崩溃日志", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (logFiles.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        logFiles.forEach { file ->
                            val isCrash = file.name.startsWith("crash_")
                            val selected = selectedFile?.name == file.name
                            val label = if (isCrash) {
                                "崩溃 ${file.name.removePrefix("crash_").removeSuffix(".log")}"
                            } else {
                                file.name
                            }
                            if (selected) {
                                Button(onClick = { selectedFileName = file.name }) {
                                    Text(label, fontSize = 11.sp)
                                }
                            } else {
                                OutlinedButton(onClick = { selectedFileName = file.name }) {
                                    Text(
                                        text = label,
                                        fontSize = 11.sp,
                                        color = if (isCrash) DangerRed else TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
                if (exportStatus.isNotEmpty()) {
                    Text(exportStatus, color = AccentCyan, fontSize = 11.sp)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 340.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                ) {
                    Text(
                        text = logContent,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        color = TextSecondary
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    enabled = selectedFile != null,
                    onClick = {
                        val target = selectedFile ?: return@TextButton
                        AppLogManager.exportToDownloads(context, target).onSuccess { path ->
                            exportStatus = "已导出：$path"
                            Toast.makeText(context, "已导出至 $path", Toast.LENGTH_LONG).show()
                        }.onFailure { err ->
                            exportStatus = "导出失败：${err.message}"
                            Toast.makeText(context, "导出失败：${err.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("导出到「下载」")
                }
                TextButton(onClick = onDismiss) {
                    Text("关闭")
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { refreshTick++ }) {
                    Text("刷新")
                }
                TextButton(onClick = {
                    AppLogManager.clearAllLogs()
                    exportStatus = "历史日志已清空"
                    refreshTick++
                }) {
                    Text("清空", color = DangerRed)
                }
            }
        }
    )
}

@Composable
private fun ActivationToggleRow(
    title: String,
    checked: Boolean,
    onPreview: () -> Unit,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, color = TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onPreview) { Text("试听", fontSize = 11.sp) }
        Switch(checked = checked, onCheckedChange = onToggle)
    }
}
