package com.tsl.fsd.visionlab.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import com.tsl.fsd.visionlab.recorder.ScenePlan
import com.tsl.fsd.visionlab.recorder.plans
import com.tsl.fsd.visionlab.recorder.planNumber
import com.tsl.fsd.visionlab.recorder.withoutPlan
import com.tsl.fsd.visionlab.ui.theme.CardElevated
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tsl.fsd.visionlab.AppContainer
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
    val scenes by container.scenes.collectAsState()
    val datasets by container.orbRoutePacks.collectAsState()
    val defaults by container.gatewayConfig.collectAsState()
    var removing by remember { mutableStateOf<Pair<SceneRecord, ScenePlan>?>(null) }

    var showCreateDialog by remember { mutableStateOf(false) }
    var deleteConfirmScene by remember { mutableStateOf<SceneRecord?>(null) }
    var datasetPickerScene by remember { mutableStateOf<SceneRecord?>(null) }
    var expandedSceneId by remember { mutableStateOf<String?>(null) }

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
                Text("场景", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 29.sp)
            }
            TextButton(onClick = onOpenLibrary) { Text("素材库", maxLines = 1) }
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
            val plans = scene.plans(datasetsById)
            val active = plans.count { it.active }
            val expanded = expandedSceneId == scene.sceneId
            val effective = scene.policy ?: defaults.visionBackendMode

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
                                    plans.isEmpty() -> "还没有线路"
                                    !scene.enabled -> "${plans.size} 条线路 · 场景已暂停"
                                    else -> "${plans.size} 条线路 · $active 条启用 · ${effective.labelZh}"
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

                    HorizontalDivider(color = BorderLine)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("路线方案", Modifier.weight(1f), color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = { expandedSceneId = if (expanded) null else scene.sceneId }) {
                            Text(if (expanded) "收起设置" else "场景设置")
                        }
                    }
                    Column {
                        plans.forEachIndexed { index, plan ->
                            androidx.compose.runtime.key(scene.sceneId, plan.id) {
                                PlanBlock(
                                    number = index + 1, scene = scene, plan = plan,
                                    onEdit = onEdit,
                                    onRecord = { onRecord(scene, plan.views.first()) },
                                    onRemove = { removing = scene to plan },
                                    onToggle = container::toggleOrbPackEnabled
                                )
                            }
                        }
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(onClick = { onRecord(scene, null) },
                                contentPadding = PaddingValues(horizontal = 12.dp)) {
                                Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                                Text("录制新线路", fontSize = 13.sp)
                            }
                            if (datasets.any { it.packId !in scene.datasetIds }) {
                                TextButton(onClick = { datasetPickerScene = scene }) { Text("从素材库加入", fontSize = 12.sp) }
                            }
                        }
                    }

                    if (expanded) {
                        HorizontalDivider(color = BorderLine)
                        Text("识别策略", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VisionBackendMode.entries.forEach { mode ->
                                FilterChip(selected = effective == mode,
                                    onClick = { container.setScenePolicy(scene.sceneId, mode) },
                                    label = { Text(mode.labelZh) })
                            }
                        }
                        Text(if (scene.policy == null) "当前使用全局默认策略" else effective.descZh,
                            color = TextSecondary, fontSize = 12.sp)
                        HorizontalDivider(color = BorderLine)
                        androidx.compose.runtime.key(scene.sceneId) {
                            FenceEditor(scene, container)
                        }
                        TextButton(onClick = { deleteConfirmScene = scene }) {
                            Text("删除场景", color = DangerRed)
                        }
                    }

                }
            }
        }
    }

    removing?.let { (scene, plan) ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("移除这条线路？") },
            text = { Text("从「${scene.name}」移除「${plan.name}」和它的 ${plan.views.size} 个视角。录像及标注保留在素材库，其他场景不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    scenes.firstOrNull { it.sceneId == scene.sceneId }?.let { current ->
                        container.updateSceneDatasets(current.sceneId, current.withoutPlan(plan))
                    }
                    removing = null
                }) { Text("移除线路", color = DangerRed) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } }
        )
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
            text = { Text("删除场景会取消与路线的关联。录像和标注仍保留在素材库。") },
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
            allDatasets = datasets.filter { it.packId !in targetScene.datasetIds },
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
        title = { Text("从素材库加入 · ${scene.name}", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
        text = {
            if (allDatasets.isEmpty()) {
                Text(
                    "暂无可加入的线路。请先在场景里录制并标注一条路线。",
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
                Text("加入场景")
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
private fun PlanBlock(
    number: Int, scene: SceneRecord, plan: ScenePlan,
    onEdit: (OrbRoutePack) -> Unit, onRecord: () -> Unit, onRemove: () -> Unit,
    onToggle: (String, Boolean) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val line = BorderLine
    val dot = if (scene.enabled && plan.active) AccentCyan else TextSecondary
    val first = plan.views.first()
    val label = planNumber(number)
    val name = plan.name.removePrefix(scene.name + " · ")
    val title = if (name.matches(Regex("(方案[一二三四五六七八九十0-9]+|路线 *[0-9]+)"))) label else "$label · $name"
    val detail = if (plan.views.size == 1)
        listOf(first.approach, first.lens.wireName.replace('x','×'), if (first.enabled) "已启用" else "待验证")
            .filter { it.isNotBlank() }.joinToString(" · ")
    else "${plan.views.size} 个视角 · ${plan.views.count { it.enabled }} 个启用"
    Box(Modifier.fillMaxWidth().drawBehind {
        val x = 7.dp.toPx()
        val y = 27.dp.toPx()
        drawLine(line, Offset(x, if (number == 1) y else 0f), Offset(x, size.height), 1.5.dp.toPx())
        drawCircle(dot, 4.dp.toPx(), Offset(x, y))
    }.padding(start = 20.dp, bottom = 8.dp)) {
        Column(Modifier.fillMaxWidth().background(CardElevated, RoundedCornerShape(14.dp)).padding(horizontal = 10.dp)) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        maxLines = if (open) 3 else 1, overflow = TextOverflow.Ellipsis)
                    Text(detail, color = TextSecondary, fontSize = 11.sp)
                }
                Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    if (open) "收起$label" else "展开$label", Modifier.size(24.dp), tint = TextSecondary)
            }
            if (open) {
                HorizontalDivider(color = BorderLine)
                plan.views.forEach { view ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { onEdit(view) }) {
                            Text(view.displayName, color = TextPrimary, fontSize = 12.sp)
                            Text(listOf(view.approach, view.lens.wireName.replace('x', '×'), "${view.keyframes.size} 帧").filter { it.isNotBlank() }.joinToString(" · "), color = TextSecondary, fontSize = 11.sp)
                        }
                        TextButton(onClick = { onEdit(view) }) { Text("标注", fontSize = 12.sp) }
                        Switch(view.enabled, { onToggle(view.packId, it) })
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onRecord) { Text("补录视角", fontSize = 12.sp) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onRemove) {
                        Icon(Icons.Default.RemoveCircleOutline, null, Modifier.size(16.dp), tint = DangerRed)
                        Text("移除线路", color = DangerRed, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
