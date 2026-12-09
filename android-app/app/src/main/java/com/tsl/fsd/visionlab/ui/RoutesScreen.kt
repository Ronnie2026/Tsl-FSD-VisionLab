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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.model.IndoorBeaconFence
import com.tsl.fsd.visionlab.sensor.IndoorScanSnapshot
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.BgDark
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.CardElevated
import com.tsl.fsd.visionlab.ui.theme.DangerRed
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.WarnAmber

@Composable
fun RoutesScreen(container: AppContainer) {
    val routes = container.routes()
    val orbPacks by container.orbRoutePacks.collectAsState()
    val indoorScan by container.indoorScanSnapshot.collectAsState()
    val results by container.selfCheckResults.collectAsState()
    val selectedRouteId by container.selectedRouteId.collectAsState()

    var editingSceneId by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("本机场景多来向 ORB 路线库", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text("同一场景关联一份「场景信标库（Wi-Fi/BLE）」，旗下所有来向包共享该室内电子围栏并自动并行识别。", color = TextSecondary, fontSize = 12.sp)

        if (orbPacks.isEmpty()) {
            Text("暂未发布 ORB 路线包：请在「行车」录制后到「标注」页选定来向并点击「提取 ORB 关键帧并发布」。", color = TextSecondary, fontSize = 12.sp)
        } else {
            val grouped = orbPacks.groupBy { it.routeId }
            grouped.forEach { (sceneId, packsInScene) ->
                val sceneFence = packsInScene.firstOrNull { !it.indoorFence.isEmpty() }?.indoorFence ?: IndoorBeaconFence()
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
                            Column {
                                Text("场景：$sceneId", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(
                                    text = "场景信标库：Wi-Fi ${sceneFence.wifiBssids.size} · 蓝牙 ${sceneFence.bleAddresses.size}",
                                    color = if (sceneFence.isEmpty()) TextSecondary else AccentCyan,
                                    fontSize = 11.sp
                                )
                            }
                            OutlinedButton(onClick = {
                                container.indoorBeaconScanner.start()
                                container.indoorBeaconScanner.refreshNow()
                                editingSceneId = sceneId
                            }) {
                                Text("管理场景信标库", fontSize = 11.sp)
                            }
                        }

                        packsInScene.forEach { pack ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = CardElevated),
                                border = BorderStroke(1.dp, if (pack.enabled) AccentCyan.copy(alpha = 0.45f) else BorderLine),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("来向：${pack.approach} · ${pack.lighting} · ${pack.lens.wireName}", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                            Text("指令：${pack.triggerSummary()} · 关键帧 ${pack.keyframes.size} · ORB ${pack.totalKeypoints()}", color = TextSecondary, fontSize = 11.sp)
                                        }
                                        Switch(
                                            checked = pack.enabled,
                                            onCheckedChange = { checked ->
                                                container.toggleOrbPackEnabled(pack.packId, checked)
                                            }
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { container.deleteOrbPack(pack.packId) }) {
                                            Text("删除该来向", color = DangerRed, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Text("内置示例路线与安全规则验收（TC-01 ~ TC-06）", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 15.sp)

        routes.forEach { r ->
            val isCurrent = selectedRouteId == r.routeId
            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.dp, if (isCurrent) AccentCyan else BorderLine),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(r.displayName, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(r.routeVersion, color = AccentCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "ID: ${r.routeId} · 来向: ${r.approach} · 已验镜头: ${r.verifiedLenses.joinToString { it.wireName }}",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    Text(
                        text = "围栏: (${r.fence.centerLat}, ${r.fence.centerLon}) R=${r.fence.radiusMeters.toInt()}m · 进库失锁继承: ${if (r.allowGarageInherit) "允许" else "关闭"}",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { container.setSelectedRoute(r.routeId) }) {
                            Text(if (isCurrent) "当前录制目标" else "设为录制目标", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        Button(
            onClick = { container.runSelfCheck() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("一键运行 TC-01 ~ TC-06 核心状态机自检")
        }

        if (results.isNotEmpty()) {
            val passCount = results.count { it.passed }
            Text(
                text = "自检结果：$passCount / ${results.size} 通过",
                color = if (passCount == results.size) AccentCyan else WarnAmber,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
            results.forEach { res ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, if (res.passed) BorderLine else DangerRed),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("${res.caseId} · ${res.title}", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text(
                                text = if (res.passed) "PASS" else "FAIL",
                                color = if (res.passed) AccentCyan else DangerRed,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                        Text(res.detail, color = TextSecondary, fontSize = 11.sp)
                    }
                }
            }
        }
    }

    editingSceneId?.let { sceneId ->
        val packsInScene = orbPacks.filter { it.routeId == sceneId }
        val existingFence = packsInScene.firstOrNull { !it.indoorFence.isEmpty() }?.indoorFence ?: IndoorBeaconFence()
        SceneBeaconPickerDialog(
            sceneId = sceneId,
            initialFence = existingFence,
            scanSnapshot = indoorScan,
            onRefresh = { container.indoorBeaconScanner.refreshNow() },
            onSave = { newFence ->
                container.updateSceneIndoorFence(sceneId, newFence)
                editingSceneId = null
            },
            onDismiss = { editingSceneId = null }
        )
    }
}

@Composable
private fun SceneBeaconPickerDialog(
    sceneId: String,
    initialFence: IndoorBeaconFence,
    scanSnapshot: IndoorScanSnapshot,
    onRefresh: () -> Unit,
    onSave: (IndoorBeaconFence) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedWifis by remember(sceneId) { mutableStateOf(initialFence.wifiBssids) }
    var selectedBles by remember(sceneId) { mutableStateOf(initialFence.bleAddresses) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = BgDark,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("管理场景信标库：$sceneId", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    text = "权重规则：BLE 强信号(>= -82dBm)计 1.0 分；Wi-Fi 贴脸(>= -68dBm)计 1.0 分、普通强信号计 0.6 分、弱信号计 0.35 分。总分 >= 1.0 激活，防单弱信号穿墙误触。",
                    color = WarnAmber,
                    fontSize = 11.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onRefresh) {
                        Text("刷新扫描 (${scanSnapshot.status})", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = {
                        selectedWifis = emptySet()
                        selectedBles = emptySet()
                    }) {
                        Text("清空绑定", fontSize = 12.sp)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("蓝牙信标 BLE（${scanSnapshot.bleList.size}）", color = AccentCyan, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    val bleDisplay = (scanSnapshot.bleList.map { it.id to "${it.name} (${it.rssiDbm} dBm)" } +
                        selectedBles.filter { id -> scanSnapshot.bleList.none { it.id == id } }.map { it to "已绑定离线信标" })
                    if (bleDisplay.isEmpty()) {
                        Text("未扫到 BLE 广播，请确认已授蓝牙权限并开启蓝牙。", color = TextSecondary, fontSize = 11.sp)
                    } else {
                        bleDisplay.forEach { (mac, desc) ->
                            val checked = mac in selectedBles
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { c ->
                                        selectedBles = if (c) selectedBles + mac else selectedBles - mac
                                    }
                                )
                                Column {
                                    Text(desc, color = TextPrimary, fontSize = 12.sp)
                                    Text(mac, color = TextSecondary, fontSize = 10.sp)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.padding(4.dp))
                    Text("Wi-Fi 热点 BSSID（${scanSnapshot.wifiList.size}）", color = AccentCyan, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    val wifiDisplay = (scanSnapshot.wifiList.map { it.id to "${it.name} (${it.rssiDbm} dBm)" } +
                        selectedWifis.filter { id -> scanSnapshot.wifiList.none { it.id == id } }.map { it to "已绑定离线 AP" })
                    if (wifiDisplay.isEmpty()) {
                        Text("未扫到 Wi-Fi 列表，请确认已开启 Wi-Fi 与定位权限。", color = TextSecondary, fontSize = 11.sp)
                    } else {
                        wifiDisplay.forEach { (bssid, desc) ->
                            val checked = bssid in selectedWifis
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { c ->
                                        selectedWifis = if (c) selectedWifis + bssid else selectedWifis - bssid
                                    }
                                )
                                Column {
                                    Text(desc, color = TextPrimary, fontSize = 12.sp)
                                    Text(bssid, color = TextSecondary, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(modifier = Modifier.weight(1f), onClick = onDismiss) {
                        Text("取消")
                    }
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onSave(IndoorBeaconFence(wifiBssids = selectedWifis, bleAddresses = selectedBles))
                        }
                    ) {
                        Text("保存 (${selectedWifis.size} Wi-Fi · ${selectedBles.size} BLE)")
                    }
                }
            }
        }
    }
}
