package com.tsl.fsd.visionlab.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.tsl.fsd.visionlab.engine.OnnxModelKind
import com.tsl.fsd.visionlab.engine.VisionBackendMode
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.core.content.ContextCompat
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.logging.AppLogManager
import com.tsl.fsd.visionlab.model.BeaconType
import com.tsl.fsd.visionlab.model.CommandType
import com.tsl.fsd.visionlab.model.GeoState
import com.tsl.fsd.visionlab.recorder.BeaconGroup
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.AccentGreenBg
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.CardElevated
import com.tsl.fsd.visionlab.ui.theme.DangerRed
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.WarnAmber
import com.tsl.fsd.visionlab.ui.theme.WarnAmberBg
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GatewayScreen(container: AppContainer) {
    val context = LocalContext.current
    val cfg by container.gatewayConfig.collectAsState()
    val logs by container.dispatchLogs.collectAsState()
    val esp32Hex by container.lastEsp32Hex.collectAsState()
    val wsState by container.wsState.collectAsState()
    val lens by container.selectedLens.collectAsState()
    val selfCheckResults by container.selfCheckResults.collectAsState()
    val beaconGroups by container.beaconGroups.collectAsState()
    val indoorScan by container.indoorScanSnapshot.collectAsState()
    val onnxStatuses by container.onnxModelStatuses.collectAsState()

    var pendingImportModelKind by remember { mutableStateOf<OnnxModelKind?>(null) }
    val onnxPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        val kind = pendingImportModelKind
        pendingImportModelKind = null
        if (uri != null && kind != null) {
            container.importOnnxModel(kind, uri) { res ->
                res.onSuccess { st ->
                    Toast.makeText(context, "已加载 ${kind.displayName}: ${st.provider}", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, "模型导入失败: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    var expandActivationDetails by remember { mutableStateOf(false) }
    var expandExternalDetails by remember { mutableStateOf(false) }
    var expandAdvancedDlModels by remember { mutableStateOf(false) }
    var showLogDialog by remember { mutableStateOf(false) }
    val crashCount = remember(showLogDialog) { AppLogManager.crashLogCount() }

    // 信标搜索与分组状态
    var newGroupName by remember { mutableStateOf("") }
    var beaconFilter by remember { mutableStateOf("") }
    var activeGroupId by remember(beaconGroups) {
        mutableStateOf(beaconGroups.firstOrNull()?.groupId ?: "")
    }
    if (beaconGroups.isNotEmpty() && beaconGroups.none { it.groupId == activeGroupId }) {
        activeGroupId = beaconGroups.first().groupId
    }
    val activeGroup = beaconGroups.firstOrNull { it.groupId == activeGroupId }
    var renameTargetGroup by remember { mutableStateOf<BeaconGroup?>(null) }
    var deleteTargetGroup by remember { mutableStateOf<BeaconGroup?>(null) }

    val sensorPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        container.startAllSensors()
        Toast.makeText(context, "已刷新定位与信标扫描", Toast.LENGTH_SHORT).show()
    }

    val allActivationEnabled = cfg.gpsFenceActivationVoiceEnabled &&
        cfg.garageInheritActivationVoiceEnabled &&
        cfg.visualActivationVoiceEnabled &&
        cfg.indoorBeaconActivationVoiceEnabled

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 5.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("设置", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 29.sp)

        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("提醒与外部互通", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("转向语音播报 (TTS)", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("播报左转 / 右转 / 直行指令", color = TextSecondary, fontSize = 11.sp)
                    }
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
                        Text("激活语音提醒（4 类场景总开关）", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text("进入围栏、地库、信标、视觉锁定时提醒", color = TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = allActivationEnabled,
                        onCheckedChange = { on ->
                            container.dispatcher.updateConfig {
                                it.copy(
                                    gpsFenceActivationVoiceEnabled = on,
                                    garageInheritActivationVoiceEnabled = on,
                                    visualActivationVoiceEnabled = on,
                                    indoorBeaconActivationVoiceEnabled = on
                                )
                            }
                        }
                    )
                }

                Text(
                    text = if (expandActivationDetails) "▾ 收起激活语音明细" else "▸ 分别设置 4 项激活语音与试听",
                    color = AccentCyan,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable { expandActivationDetails = !expandActivationDetails }
                )

                if (expandActivationDetails) {
                    ActivationToggleRow(
                        title = "GPS 电子围栏激活",
                        checked = cfg.gpsFenceActivationVoiceEnabled,
                        onPreview = { container.dispatcher.speakActivationNotice("TEST", "已进入视觉导航区域，开始识别") }
                    ) { on ->
                        container.dispatcher.updateConfig { it.copy(gpsFenceActivationVoiceEnabled = on) }
                    }
                    ActivationToggleRow(
                        title = "地库无信号视觉续接",
                        checked = cfg.garageInheritActivationVoiceEnabled,
                        onPreview = { container.dispatcher.speakActivationNotice("TEST", "已进入地库，切换视觉续接") }
                    ) { on ->
                        container.dispatcher.updateConfig { it.copy(garageInheritActivationVoiceEnabled = on) }
                    }
                    ActivationToggleRow(
                        title = "室内 Wi-Fi/BLE 信标激活",
                        checked = cfg.indoorBeaconActivationVoiceEnabled,
                        onPreview = { container.dispatcher.speakActivationNotice("TEST", "已通过室内信标激活视觉导航") }
                    ) { on ->
                        container.dispatcher.updateConfig { it.copy(indoorBeaconActivationVoiceEnabled = on) }
                    }
                    ActivationToggleRow(
                        title = "纯视觉场景锁定",
                        checked = cfg.visualActivationVoiceEnabled,
                        onPreview = { container.dispatcher.speakActivationNotice("TEST", "已视觉锁定场景，南向北") }
                    ) { on ->
                        container.dispatcher.updateConfig { it.copy(visualActivationVoiceEnabled = on) }
                    }
                }

                // 外部指令互通（默认折叠）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("外部指令互通（ESP32 / Webhook / WS）", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Text(
                            text = when {
                                !cfg.externalDispatchEnabled -> "已关闭（仅本地语音）"
                                cfg.dryRun -> "模拟模式 (Dry-Run)"
                                else -> "实发模式 · 向车辆外部接口发送指令"
                            },
                            color = if (!cfg.externalDispatchEnabled) TextSecondary else if (cfg.dryRun) WarnAmber else AccentCyan,
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = cfg.externalDispatchEnabled,
                        onCheckedChange = { container.dispatcher.updateConfig { c -> c.copy(externalDispatchEnabled = it) } }
                    )
                }

                Text(
                    text = if (expandExternalDetails) "▾ 收起网络参数与 ESP32 帧" else "▸ 展开网络地址 / Dry-Run / 13B 报文测试",
                    color = AccentCyan,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable { expandExternalDetails = !expandExternalDetails }
                )

                if (expandExternalDetails) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("模拟模式 Dry-Run（勾选仅日志不上车）", color = TextPrimary, fontSize = 12.sp)
                        Switch(
                            checked = cfg.dryRun,
                            onCheckedChange = { container.dispatcher.updateConfig { c -> c.copy(dryRun = it) } }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("HTTP Webhook", color = TextPrimary, fontSize = 12.sp)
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
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            onClick = { container.dispatcher.connectWebSocket() }
                        ) {
                            Text("连接 WS", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            onClick = { container.dispatcher.disconnectWebSocket() }
                        ) {
                            Text("断开", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                        Button(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            onClick = {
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
                            }
                        ) {
                            Text("测试外发 L", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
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

        // 2. 信标搜索与分组管理
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("信标分组", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text("先建信标分组并搜索加入周边 Wi-Fi/BLE，再到「场景」中关联", color = TextSecondary, fontSize = 11.sp)
                    }
                    OutlinedButton(
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        onClick = {
                            val hasLoc = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            val hasBle = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                            if (hasLoc && hasBle) {
                                container.startAllSensors()
                                Toast.makeText(context, "已触发信标扫描刷新", Toast.LENGTH_SHORT).show()
                            } else {
                                val perms = mutableListOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    perms += Manifest.permission.BLUETOOTH_SCAN
                                    perms += Manifest.permission.BLUETOOTH_CONNECT
                                }
                                sensorPermLauncher.launch(perms.toTypedArray())
                            }
                        }
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("搜索信标", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }

                // 新建分组
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newGroupName,
                        onValueChange = { newGroupName = it },
                        label = { Text("新建信标分组名（如：公司B2）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = newGroupName.trim().isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .height(50.dp),
                        onClick = {
                            val created = container.createBeaconGroup(newGroupName.trim())
                            activeGroupId = created.groupId
                            newGroupName = ""
                            Toast.makeText(context, "已新建分组「${created.name}」", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("新建", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }

                // 已有分组选择
                if (beaconGroups.isNotEmpty()) {
                    Text("选择目标分组（共 ${beaconGroups.size} 个）：", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        beaconGroups.forEach { grp ->
                            FilterChip(
                                selected = grp.groupId == activeGroupId,
                                onClick = { activeGroupId = grp.groupId },
                                label = { Text("${grp.name} (${grp.totalCount})", fontSize = 12.sp) }
                            )
                        }
                    }
                } else {
                    Text("暂无信标分组，请先输入名称创建一个分组。", color = WarnAmber, fontSize = 11.sp)
                }

                // 当前选中分组详情与成员管理
                if (activeGroup != null) {
                    Surface(
                        color = CardElevated,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, BorderLine),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "当前分组：${activeGroup.name} (Wi-Fi ${activeGroup.wifiBssids.size} / BLE ${activeGroup.bleAddresses.size})",
                                    color = AccentCyan,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { renameTargetGroup = activeGroup }) {
                                    Icon(Icons.Default.Edit, contentDescription = "重命名", tint = AccentCyan)
                                }
                                IconButton(onClick = { deleteTargetGroup = activeGroup }) {
                                    Icon(Icons.Default.Delete, contentDescription = "删除分组", tint = DangerRed)
                                }
                            }
                            if (activeGroup.totalCount == 0) {
                                Text("该分组暂无信标成员，请从下方扫描结果点「加入」。", color = TextSecondary, fontSize = 11.sp)
                            } else {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    activeGroup.wifiBssids.forEach { mac ->
                                        Surface(
                                            color = CardDark,
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, BorderLine),
                                            modifier = Modifier.clickable {
                                                container.removeBeaconFromGroup(activeGroup.groupId, mac, isWifi = true)
                                            }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text("Wi-Fi $mac", color = TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                                Icon(Icons.Default.Close, contentDescription = "移除", tint = DangerRed)
                                            }
                                        }
                                    }
                                    activeGroup.bleAddresses.forEach { mac ->
                                        Surface(
                                            color = CardDark,
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, BorderLine),
                                            modifier = Modifier.clickable {
                                                container.removeBeaconFromGroup(activeGroup.groupId, mac, isWifi = false)
                                            }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text("BLE $mac", color = TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                                Icon(Icons.Default.Close, contentDescription = "移除", tint = DangerRed)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 周边扫描到的信标列表
                val scannedAll = remember(indoorScan, beaconFilter) {
                    val kw = beaconFilter.trim()
                    (indoorScan.wifiList + indoorScan.bleList)
                        .filter { sig ->
                            kw.isEmpty() ||
                                sig.name.contains(kw, ignoreCase = true) ||
                                sig.id.contains(kw, ignoreCase = true)
                        }
                        .sortedByDescending { it.rssiDbm }
                }
                OutlinedTextField(
                    value = beaconFilter,
                    onValueChange = { beaconFilter = it },
                    label = { Text("过滤信标名称或 MAC（如：B2 / C0:3B）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "周边扫描结果：Wi-Fi ${indoorScan.wifiList.size} · BLE ${indoorScan.bleList.size} (${indoorScan.status})",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                    if (activeGroup != null && scannedAll.isNotEmpty()) {
                        OutlinedButton(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            onClick = {
                                val top3 = scannedAll.take(3)
                                val wifiSet = top3.filter { it.type == BeaconType.WIFI }.map { it.id }.toSet()
                                val bleSet = top3.filter { it.type == BeaconType.BLE }.map { it.id }.toSet()
                                container.addBeaconsToGroup(activeGroup.groupId, wifiSet, bleSet)
                                Toast.makeText(context, "已将前 ${top3.size} 个强信号加入「${activeGroup.name}」", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("一键将前 3 个强信号加入「${activeGroup.name}」", fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }

                if (scannedAll.isEmpty()) {
                    Text("暂未扫到匹配的 Wi-Fi 或 BLE 信号，请点击右上角「搜索信标」或清空过滤词。", color = TextSecondary, fontSize = 11.sp)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        scannedAll.take(20).forEach { sig ->
                            val cleanId = sig.id.trim().uppercase()
                            val alreadyIn = activeGroup != null && (
                                (sig.type == BeaconType.WIFI && cleanId in activeGroup.wifiBssids) ||
                                    (sig.type == BeaconType.BLE && cleanId in activeGroup.bleAddresses)
                                )
                            Surface(
                                color = CardElevated,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, BorderLine),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "[${sig.type.name}] ${sig.name} (${sig.rssiDbm} dBm)",
                                            color = TextPrimary,
                                            fontSize = 12.sp
                                        )
                                        Text(
                                            text = cleanId,
                                            color = TextSecondary,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                    if (activeGroup != null) {
                                        OutlinedButton(
                                            enabled = !alreadyIn,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            onClick = {
                                                if (sig.type == BeaconType.WIFI) {
                                                    container.addBeaconsToGroup(activeGroup.groupId, setOf(cleanId), emptySet())
                                                } else {
                                                    container.addBeaconsToGroup(activeGroup.groupId, emptySet(), setOf(cleanId))
                                                }
                                            }
                                        ) {
                                            Text(
                                                text = if (alreadyIn) "已在组内" else "+ 加入",
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }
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
                Text("自检与日志", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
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

        // 4. M5 暗光深度学习引擎 (ONNX Runtime + NNAPI)
        Card(
            colors = CardDefaults.cardColors(containerColor = CardDark),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("视觉引擎", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(
                    text = "针对地下暗光、雨夜、强逆光自动启用 Gamma+CLAHE 增强与 XFeat/VPR 深度模型融合。",
                    color = TextSecondary,
                    fontSize = 11.sp
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VisionBackendMode.entries.forEach { mode ->
                        FilterChip(
                            selected = cfg.visionBackendMode == mode,
                            onClick = { container.setVisionBackendMode(mode) },
                            label = { Text(mode.labelZh, fontSize = 12.sp, maxLines = 1, softWrap = false) }
                        )
                    }
                }
                Text(cfg.visionBackendMode.descZh, color = AccentCyan, fontSize = 11.sp)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("自适应暗光增强 (Gamma + CLAHE)", color = TextPrimary, fontSize = 13.sp)
                        Text("低照度自动降噪提亮，提升角点与特征召回", color = TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = cfg.adaptiveLowLightEnabled,
                        onCheckedChange = { container.setAdaptiveLowLightEnabled(it) }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("NNAPI 端侧硬件加速", color = TextPrimary, fontSize = 13.sp)
                        Text("优先走 NPU/DSP，不兼容算子自动安全回退 CPU", color = TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = cfg.nnapiEnabled,
                        onCheckedChange = { container.setNnapiEnabled(it) }
                    )
                }

                val xfeatReady = onnxStatuses[OnnxModelKind.XFEAT_LOCAL]?.loaded == true
                val vprReady = onnxStatuses[OnnxModelKind.VPR_GLOBAL]?.loaded == true
                val yoloReady = onnxStatuses[OnnxModelKind.YOLO_LANDMARK]?.loaded == true
                val tt100kReady = onnxStatuses[OnnxModelKind.YOLO_TT100K]?.loaded == true
                Text(
                    text = "内置模型：XFeat ${if (xfeatReady) "✓" else "✗"} · VPR ${if (vprReady) "✓" else "✗"} · COCO ${if (yoloReady) "✓" else "✗"} · TT100K ${if (tt100kReady) "✓" else "✗"}",
                    color = if (xfeatReady && vprReady) AccentCyan else TextSecondary,
                    fontSize = 12.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("YOLO COCO 地标辅助检测（默认开启）", color = TextPrimary, fontSize = 13.sp)
                        Text("行车 HUD 实时显示 COCO 目标反馈（不主导转向决策）", color = TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = cfg.yoloAssistEnabled,
                        onCheckedChange = { container.setYoloAssistEnabled(it) }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("YOLO TT100K 中国交通标志（按需开启）", color = TextPrimary, fontSize = 13.sp)
                        Text("检测左/右转弯牌、限速、禁止标志等 42 类国标路牌", color = TextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                        checked = cfg.yoloTt100kEnabled,
                        onCheckedChange = { container.setYoloTt100kEnabled(it) }
                    )
                }

                Text(
                    text = if (expandAdvancedDlModels) "▾ 收起高级模型替换" else "▸ 高级模型扩展（导入自定义 / TT100K .onnx，可选）",
                    color = AccentCyan,
                    fontSize = 12.sp,
                    modifier = Modifier.clickable { expandAdvancedDlModels = !expandAdvancedDlModels }
                )

                if (expandAdvancedDlModels) {

                    OnnxModelKind.entries.forEach { kind ->
                        val status = onnxStatuses[kind]
                        val loaded = status?.loaded == true
                        val isCustom = container.onnxModelManager.hasCustomModel(kind)
                        Surface(
                            color = CardElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, BorderLine),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(kind.displayName, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(
                                        text = if (loaded) "已就绪" else "未加载",
                                        color = if (loaded) AccentCyan else TextSecondary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(
                                    text = "${status?.sourceLabel ?: "未知"} · ${status?.provider ?: "-"} · ${status?.inputShape ?: "-"}",
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                                if (!status?.error.isNullOrBlank()) {
                                    Text("错误: ${status?.error}", color = WarnAmber, fontSize = 11.sp)
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    OutlinedButton(
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        onClick = {
                                            pendingImportModelKind = kind
                                            onnxPickerLauncher.launch(arrayOf("*/*"))
                                        }
                                    ) {
                                        Text("导入 .onnx", fontSize = 11.sp, maxLines = 1, softWrap = false)
                                    }
                                    if (isCustom) {
                                        TextButton(
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                            onClick = {
                                                container.removeCustomOnnxModel(kind)
                                                Toast.makeText(context, "已恢复 ${kind.defaultFileName} 默认配置", Toast.LENGTH_SHORT).show()
                                            }
                                        ) {
                                            Text("恢复内置", fontSize = 11.sp, color = WarnAmber, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renameTargetGroup?.let { target ->
        var editedName by remember(target.groupId) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTargetGroup = null },
            title = { Text("重命名信标分组") },
            text = {
                OutlinedTextField(
                    value = editedName,
                    onValueChange = { editedName = it },
                    label = { Text("分组名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(enabled = editedName.trim().isNotEmpty(), onClick = {
                    container.renameBeaconGroup(target.groupId, editedName.trim())
                    renameTargetGroup = null
                }) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTargetGroup = null }) {
                    Text("取消")
                }
            }
        )
    }

    deleteTargetGroup?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTargetGroup = null },
            title = { Text("删除信标分组「${target.name}」？") },
            text = { Text("删除后将同步解除各场景对该分组的引用。") },
            confirmButton = {
                TextButton(onClick = {
                    container.deleteBeaconGroup(target.groupId)
                    deleteTargetGroup = null
                }) {
                    Text("确认删除", color = DangerRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTargetGroup = null }) {
                    Text("取消")
                }
            }
        )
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
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
        OutlinedButton(
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            onClick = onPreview
        ) {
            Text("试听", fontSize = 11.sp, maxLines = 1, softWrap = false)
        }
        Switch(checked = checked, onCheckedChange = onToggle)
    }
}
