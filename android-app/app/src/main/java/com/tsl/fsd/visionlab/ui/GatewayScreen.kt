package com.tsl.fsd.visionlab.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoState
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.AccentGreenBg
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("系统设置 · 语音提醒与外部接口网关", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)

        // 场景激活语音提醒设置
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("场景激活语音提醒设置", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("进入对应工况首次激活识别时播报一次提示（防重复防抖 6s）。", color = TextSecondary, fontSize = 11.sp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("GPS 电子围栏激活语音提醒", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("地面进入自定义 GPS 围栏时播报「已进入视觉导航区域」", color = TextSecondary, fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = {
                        container.dispatcher.speakActivationNotice("PREVIEW_GPS", "已进入视觉导航区域，开始识别")
                    }) {
                        Text("试听", fontSize = 11.sp)
                    }
                    Spacer(Modifier.padding(2.dp))
                    Switch(
                        checked = cfg.gpsFenceActivationVoiceEnabled,
                        onCheckedChange = { checked ->
                            container.dispatcher.updateConfig { it.copy(gpsFenceActivationVoiceEnabled = checked) }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("地库失锁继承激活语音提醒", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("进库 GPS 丢失切入视觉续接时播报「已进入地库，切换视觉续接」", color = TextSecondary, fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = {
                        container.dispatcher.speakActivationNotice("PREVIEW_GARAGE", "已进入地库，切换视觉续接")
                    }) {
                        Text("试听", fontSize = 11.sp)
                    }
                    Spacer(Modifier.padding(2.dp))
                    Switch(
                        checked = cfg.garageInheritActivationVoiceEnabled,
                        onCheckedChange = { checked ->
                            container.dispatcher.updateConfig { it.copy(garageInheritActivationVoiceEnabled = checked) }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("纯视觉 / 视觉锁定语音提醒", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("开启室内纯视觉模式或视觉首次锁定场景来向时语音提醒", color = TextSecondary, fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = {
                        container.dispatcher.speakActivationNotice("PREVIEW_VISUAL", "已开启纯视觉场景识别")
                    }) {
                        Text("试听", fontSize = 11.sp)
                    }
                    Spacer(Modifier.padding(2.dp))
                    Switch(
                        checked = cfg.visualActivationVoiceEnabled,
                        onCheckedChange = { checked ->
                            container.dispatcher.updateConfig { it.copy(visualActivationVoiceEnabled = checked) }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("室内 Wi-Fi / 蓝牙围栏激活语音提醒", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("无 GPS 时命中场景信标库加权阈值时播报提示", color = TextSecondary, fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = {
                        container.dispatcher.speakActivationNotice("PREVIEW_BEACON", "已通过室内信标激活视觉导航")
                    }) {
                        Text("试听", fontSize = 11.sp)
                    }
                    Spacer(Modifier.padding(2.dp))
                    Switch(
                        checked = cfg.indoorBeaconActivationVoiceEnabled,
                        onCheckedChange = { checked ->
                            container.dispatcher.updateConfig { it.copy(indoorBeaconActivationVoiceEnabled = checked) }
                        }
                    )
                }
            }
        }

        // 阶段总开关：默认处于「语音验证阶段」，验证 OK 后再开启「指令互通外部下发」
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (cfg.externalDispatchEnabled) AccentGreenBg else WarnAmberBg
            ),
            border = BorderStroke(1.dp, if (cfg.externalDispatchEnabled) AccentCyan else WarnAmber),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (cfg.externalDispatchEnabled) "阶段二：指令互通已开启" else "阶段一：语音验证中（外部外发已阻断）",
                            color = if (cfg.externalDispatchEnabled) AccentCyan else WarnAmber,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = if (cfg.externalDispatchEnabled) {
                                "已放行 HTTP Webhook / WebSocket / BLE-ESP32 外部通信模块下发。"
                            } else {
                                "仅做本地中文语音播报 + ESP32 帧编码预览；验证 L/R/S/C/N 播报准确后再开启外部互通。"
                            },
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = cfg.externalDispatchEnabled,
                        onCheckedChange = { enabled ->
                            container.dispatcher.updateConfig { it.copy(externalDispatchEnabled = enabled) }
                        }
                    )
                }

                Text("语音验证快捷测试（点击播报 L / R / S / C / N）：", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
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
            }
        }

        // Dry-Run 安全开关
        Card(
            colors = CardDefaults.cardColors(containerColor = if (cfg.dryRun) WarnAmberBg else CardDark),
            border = BorderStroke(1.dp, if (cfg.dryRun) WarnAmber else BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Dry-Run 安全模拟模式", color = WarnAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        text = "开启时 JSON 中 dry_run=true 且 ESP32 帧 FLAGS.bit0=1，下游桥接板严禁向 CAN 总线发包。",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = cfg.dryRun,
                    onCheckedChange = { checked ->
                        container.dispatcher.updateConfig { it.copy(dryRun = checked) }
                    }
                )
            }
        }

        // TTS & HTTP Webhook 配置
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("本地中文语音 TTS 播报", color = TextPrimary, fontSize = 13.sp)
                    Switch(
                        checked = cfg.ttsEnabled,
                        onCheckedChange = { checked ->
                            container.dispatcher.updateConfig { it.copy(ttsEnabled = checked) }
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("HTTP Webhook POST (JSON)", color = TextPrimary, fontSize = 13.sp)
                    Switch(
                        checked = cfg.webhookEnabled,
                        onCheckedChange = { checked ->
                            container.dispatcher.updateConfig { it.copy(webhookEnabled = checked) }
                        }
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
                    Text("WebSocket 长连接 ($wsState)", color = TextPrimary, fontSize = 13.sp)
                    Switch(
                        checked = cfg.webSocketEnabled,
                        onCheckedChange = { checked ->
                            container.dispatcher.updateConfig { it.copy(webSocketEnabled = checked) }
                        }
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
                    Button(onClick = { container.dispatcher.connectWebSocket() }) {
                        Text("连接 WS")
                    }
                    OutlinedButton(onClick = { container.dispatcher.disconnectWebSocket() }) {
                        Text("断开")
                    }
                }
            }
        }

        // ESP32 13 字节二进制帧预览
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("ESP32-CAN 13 字节二进制帧预览 (AA 55 ... CRC16)", color = AccentCyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(esp32Hex, color = TextPrimary, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                Text("一键测试外部接口发送（按当前 Dry-Run 标志）：", color = TextSecondary, fontSize = 11.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        CommandType.LEFT_TURN to "左转",
                        CommandType.RIGHT_TURN to "右转",
                        CommandType.STRAIGHT to "直行",
                        CommandType.CANCEL to "取消"
                    ).forEach { (cmd, title) ->
                        Button(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                container.dispatcher.dispatch(
                                    command = cmd,
                                    routeId = "gateway_manual_test",
                                    routeVersion = "v1.0-verified",
                                    approach = "manual_test",
                                    lens = lens,
                                    confidence = 0.96,
                                    matchedFrames = 5,
                                    leadTimeMs = 2500,
                                    geoState = GeoState.IN_FENCE,
                                    landmarkId = "manual_btn",
                                    latencyMs = 10.0
                                )
                            }
                        ) {
                            Text(title, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // 最近发送审计日志
        Text("最近指令输出审计日志", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        if (logs.isEmpty()) {
            Text("暂无发送记录，可点击上方测试按钮或运行仿真。", color = TextSecondary, fontSize = 12.sp)
        } else {
            logs.take(12).forEach { log ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderLine),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "#${log.seq} · [${log.channel}] ${log.command.wireName} · ${log.status}",
                                color = AccentCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(log.detail, color = TextSecondary, fontSize = 11.sp)
                        }
                        Spacer(Modifier.padding(4.dp))
                        Text(
                            text = if (log.dryRun) "DRY" else "LIVE",
                            color = if (log.dryRun) WarnAmber else AccentCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
