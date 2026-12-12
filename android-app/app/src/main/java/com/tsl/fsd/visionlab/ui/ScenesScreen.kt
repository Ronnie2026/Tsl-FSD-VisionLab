package com.tsl.fsd.visionlab.ui

import android.widget.Toast
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import com.tsl.fsd.visionlab.engine.VisionBackendMode
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsl.fsd.visionlab.AppContainer
import com.tsl.fsd.visionlab.engine.VisionStateMachine
import com.tsl.fsd.visionlab.recorder.OrbRoutePack
import com.tsl.fsd.visionlab.recorder.SceneRecord
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.DangerRed
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.WarnAmber

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScenesScreen(
    container: AppContainer,
    onRecord: (SceneRecord, OrbRoutePack?) -> Unit,
    onEdit: (OrbRoutePack) -> Unit,
    onOpenLibrary: () -> Unit
) {
    val context = LocalContext.current
    val scenes by container.scenes.collectAsState()
    val datasets by container.orbRoutePacks.collectAsState()
    val gps by container.gpsSnapshot.collectAsState()

    var showCreateDialog by remember { mutableStateOf(false) }
    var deleteConfirmScene by remember { mutableStateOf<SceneRecord?>(null) }
    var datasetPickerScene by remember { mutableStateOf<SceneRecord?>(null) }
    var expandedSceneId by remember { mutableStateOf<String?>(null) }

    androidx.compose.runtime.DisposableEffect(expandedSceneId) {
        if (expandedSceneId != null) container.locationTracker.start()
        onDispose { container.locationTracker.stop() }
    }
    val datasetsById = remember(datasets) { datasets.associateBy { it.packId } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 5.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 顶部栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("路线", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 29.sp)
            }
            TextButton(onClick = onOpenLibrary) { Text("路线样本库", maxLines = 1) }
            Button(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                onClick = { showCreateDialog = true }
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("新建场景", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }

        if (scenes.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                border = BorderStroke(1.dp, BorderLine),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "暂无场景，请点击右上角「新建场景」创建常用路口或地库场景。",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        scenes.forEach { scene ->
            val boundDatasets = scene.datasetIds.mapNotNull { datasetsById[it] }
            val routes = boundDatasets.groupBy { it.routeGroupId }

            Card(
                colors = CardDefaults.cardColors(containerColor = CardDark),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // 场景头部：名称 + 启用开关 + 删除
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(scene.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(
                                text = when {
                                    boundDatasets.isEmpty() -> "还没有路线"
                                    !scene.enabled -> "${routes.size} 条路线 · ${boundDatasets.size} 个样本 · 识别已暂停"
                                    boundDatasets.none { it.enabled && it.keyframes.isNotEmpty() } ->
                                        "${boundDatasets.size} 个样本 · 无启用样本"
                                    else -> "${routes.size} 条路线 · ${boundDatasets.size} 个样本 · 已加入场景识别"
                                },
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = scene.enabled,
                            onCheckedChange = { container.toggleSceneEnabled(scene.sceneId, it) }
                        )
                    }

                    routes.values.forEach { views ->
                        val route = views.first()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(route.routeName, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                            Text("${views.size} 个视角", color = TextSecondary, fontSize = 12.sp)
                            TextButton(onClick = { onRecord(scene, route) }) { Text("补录视角") }
                        }
                        views.forEach { sample ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).clickable { onEdit(sample) }) {
                                    Text(sample.displayName, maxLines = 1)
                                    Text("${sample.approach} · ${sample.lens.wireName} · " +
                                        if (sample.enabled) "已启用" else "待验证", color = TextSecondary, fontSize = 12.sp)
                                }
                                TextButton(onClick = { onEdit(sample) }) { Text("标注") }
                                Switch(checked = sample.enabled, onCheckedChange = {
                                    container.toggleOrbPackEnabled(sample.packId, it)
                                })
                            }
                        }
                    }

                    val expanded = expandedSceneId == scene.sceneId
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(onClick = { onRecord(scene, null) }, modifier = Modifier.weight(1f)) {
                            Text("录制新路线")
                        }
                        TextButton(onClick = { expandedSceneId = if (expanded) null else scene.sceneId }) {
                            Text(if (expanded) "收起设置" else "场景设置")
                        }
                    }

                    if (expanded) {
                        Text("识别策略", fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (listOf<VisionBackendMode?>(null) + VisionBackendMode.entries).forEach { mode ->
                                FilterChip(selected = scene.policy == mode,
                                    onClick = { container.setScenePolicy(scene.sceneId, mode) },
                                    label = { Text(mode?.labelZh ?: "跟随设置") })
                            }
                        }
                        // GPS 电子围栏状态行
                        val geoFence = scene.geoFence
                        val gpsDistanceText = if (geoFence != null && gps.isFresh()) {
                            val d = VisionStateMachine.haversineDistanceMeters(
                                gps.lat, gps.lon, geoFence.centerLat, geoFence.centerLon
                            )
                            " · 距当前 %.0fm".format(d)
                        } else {
                            ""
                        }
                        HorizontalDivider(color = BorderLine)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.LocationOn, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(16.dp))
                                Text(
                                    text = if (geoFence != null) {
                                        "定位围栏 · 半径 ${geoFence.radiusMeters.toInt()} 米$gpsDistanceText"
                                    } else {
                                        "未设置定位围栏"
                                    },
                                    color = TextSecondary,
                                    fontSize = 11.sp,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    onClick = {
                                        if (container.updateSceneGeoFenceToCurrentGps(scene.sceneId)) {
                                            Toast.makeText(context, "已绑定当前 GPS 为「${scene.name}」围栏中心", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "当前无有效新鲜 GPS 信号，请在室外定位后重试", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                ) {
                                    Text("设为当前位置", fontSize = 11.sp, maxLines = 1, softWrap = false)
                                }
                                if (geoFence != null) {
                                    TextButton(
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        onClick = { container.clearSceneGeoFence(scene.sceneId) }
                                    ) {
                                        Text("清除围栏", fontSize = 11.sp, color = DangerRed, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }

                        // 关联数据集
                        HorizontalDivider(color = BorderLine)
                        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.VideoLibrary, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(16.dp))
                                    Text("路线样本", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                                }
                                OutlinedButton(
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    onClick = { datasetPickerScene = scene }
                                ) {
                                    Text(
                                        text = if (boundDatasets.isEmpty()) "+ 加入" else "管理(${boundDatasets.size})",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            if (boundDatasets.isEmpty()) {
                                Text("录制并保存路线后会自动加入", color = WarnAmber, fontSize = 11.sp)
                            } else {
                                boundDatasets.forEach { ds ->
                                    Surface(
                                        color = CardDark,
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, BorderLine),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(ds.displayName, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                                Text(
                                                    text = "${ds.approach} · ${ds.lighting} · ${ds.keyframes.size}关键帧 · ${ds.triggerSummary()}",
                                                    color = TextSecondary,
                                                    fontSize = 10.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        TextButton(onClick = { deleteConfirmScene = scene }) {
                            Text("删除场景", color = DangerRed)
                        }
                    }

                }
            }
        }
    }

    if (showCreateDialog) {
        CreateSceneDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name ->
                container.createScene(name)
                showCreateDialog = false
            }
        )
    }

    deleteConfirmScene?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmScene = null },
            title = { Text("删除场景「${target.name}」？") },
            text = { Text("删除场景会取消与路线的关联。原有录像及样本仍可从「路线样本库」打开。") },
            confirmButton = {
                TextButton(onClick = {
                    container.deleteScene(target.sceneId)
                    deleteConfirmScene = null
                }) {
                    Text("确认删除", color = DangerRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmScene = null }) {
                    Text("取消")
                }
            }
        )
    }

    datasetPickerScene?.let { targetScene ->
        SceneDatasetPickerDialog(
            scene = targetScene,
            allDatasets = datasets,
            onDismiss = { datasetPickerScene = null },
            onConfirm = { selectedIds ->
                container.updateSceneDatasets(targetScene.sceneId, selectedIds)
                datasetPickerScene = null
            }
        )
    }
}

@Composable
private fun CreateSceneDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建场景", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("输入常用地点或路段名称：", color = TextSecondary, fontSize = 12.sp)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("场景名称（如：公司B2东入口）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(enabled = name.trim().isNotEmpty(), onClick = { onCreate(name.trim()) }) {
                Text("创建")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun SceneDatasetPickerDialog(
    scene: SceneRecord,
    allDatasets: List<OrbRoutePack>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    var selectedIds by remember(scene.sceneId) { mutableStateOf(scene.datasetIds.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("加入路线样本 · ${scene.name}", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
        text = {
            if (allDatasets.isEmpty()) {
                Text(
                    "暂无已保存的路线样本。请先在场景里录制并标注一条路线。",
                    color = WarnAmber,
                    fontSize = 12.sp
                )
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    allDatasets.forEach { ds ->
                        val checked = ds.packId in selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedIds = if (checked) selectedIds - ds.packId else selectedIds + ds.packId
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selectedIds = if (it) selectedIds + ds.packId else selectedIds - ds.packId
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(ds.displayName, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    "${ds.approach} · ${ds.lighting} · ${ds.keyframes.size}关键帧 · ${ds.triggerSummary()}",
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selectedIds.toList()) }) {
                Text("保存关联")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
