package com.tsl.fsd.visionlab.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary
import com.tsl.fsd.visionlab.ui.theme.glassSurface

data class HelpSection(
    val title: String,
    val bullets: List<String>
)

object HelpGuideContent {
    const val GUIDE_VERSION = "v0.9 · 四模块极简版"

    val sections: List<HelpSection> = listOf(
        HelpSection(
            title = "设置",
            bullets = listOf(
                "在「信标分组」中新建分组，再点「搜索信标」加入附近的 Wi-Fi 或蓝牙信标。",
                "在「提醒与外部互通」设置语音和连接。在「自检与日志」查看或导出日志。"
            )
        ),
        HelpSection(
            title = "数据集",
            bullets = listOf(
                "在「数据集」页点击「新建数据集」，填写名称、来向与光线后，可现场「录制视频」或「选已有视频」。",
                "拖动视频时间滑块查看画面帧，标记左转 / 右转 / 直行时间点后保存提取 ORB 特征；也支持对已有数据集随时编辑或删除。"
            )
        ),
        HelpSection(
            title = "场景",
            bullets = listOf(
                "在「场景」页罗列已有场景或「新建场景」。",
                "在「信标分组」关联已有分组，在「关联数据集」加入对应来向和光线的数据集。"
            )
        ),
        HelpSection(
            title = "路线检测",
            bullets = listOf(
                "App 启动默认停留在「检测」页并自动开启实时视频识别，匹配命中已启用的场景后立即语音播报并按开关决定是否外发指令。",
                "室内桌面调试可用「纯视觉」。在「诊断与仿真」查看识别、亮度和传感器信息。"
            )
        ),
        HelpSection(
            title = "视觉引擎",
            bullets = listOf(
                "在「设置 → 视觉引擎」查看当前识别模式与暗光增强设置。",
                "旧数据集可在「数据集」页点击「补提 M5 深度特征」一键升级；如需扩展自定义 .onnx 或 YOLO 检测，可展开「高级模型扩展」进行配置。"
            )
        )
    )
}

@Composable
fun HelpDialog(onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 540.dp)
                .fillMaxWidth()
                .padding(16.dp)
                .glassSurface(radius = 28.dp, elevation = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("使用指南", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 23.sp)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = TextPrimary)
                    }
                }

                HelpGuideContent.sections.forEach { sec ->
                    HorizontalDivider(color = BorderLine)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(sec.title, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        sec.bullets.forEach { line ->
                            Text(line, color = TextSecondary, fontSize = 13.sp, lineHeight = 19.sp)
                        }
                    }
                }

                Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("知道了")
                }
            }
        }
    }
}
