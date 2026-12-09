package com.tsl.fsd.visionlab.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tsl.fsd.visionlab.ui.theme.AccentCyan
import com.tsl.fsd.visionlab.ui.theme.BgDark
import com.tsl.fsd.visionlab.ui.theme.BorderLine
import com.tsl.fsd.visionlab.ui.theme.CardDark
import com.tsl.fsd.visionlab.ui.theme.TextPrimary
import com.tsl.fsd.visionlab.ui.theme.TextSecondary

data class HelpSection(
    val title: String,
    val bullets: List<String>
)

object HelpGuideContent {
    const val GUIDE_VERSION = "v0.9 · 四模块极简版"

    val sections: List<HelpSection> = listOf(
        HelpSection(
            title = "1. 设置 · 提醒与信标分组",
            bullets = listOf(
                "在「设置」第 2 栏点击「新建」创建信标分组（如公司 B2 通道），点击「搜索信标」扫描周围 Wi-Fi/BLE 并加入分组。",
                "在第 1 栏可设置转向语音、激活语音提醒以及 ESP32/WebSocket 外部互通开关；第 3 栏可查看并导出运行与崩溃日志。"
            )
        ),
        HelpSection(
            title = "2. 数据集 · 新建 / 录视频 / 标定 / 保存",
            bullets = listOf(
                "在「数据集」页点击「新建数据集」，填写名称、来向与光线后，可现场「录制视频」或「选已有视频」。",
                "拖动视频时间滑块查看画面帧，标记左转 / 右转 / 直行时间点后保存提取 ORB 特征；也支持对已有数据集随时编辑或删除。"
            )
        ),
        HelpSection(
            title = "3. 场景 · 关联信标分组与数据集",
            bullets = listOf(
                "在「场景」页罗列已有场景或「新建场景」。",
                "点击「2.1 关联辅助定位信标」勾选设置里建好的信标分组，点击「2.2 加入标定数据集」加入对应来向/光线的数据集。"
            )
        ),
        HelpSection(
            title = "4. 检测 · 启动即识别",
            bullets = listOf(
                "App 启动默认停留在「检测」页并自动开启实时视频识别，匹配命中已启用的场景后立即语音播报并按开关决定是否外发指令。",
                "室内桌面调试时可点击「纯视觉」跳过地理与信标围栏限制直接测试 ORB/深度学习画面匹配。"
            )
        ),
        HelpSection(
            title = "5. M5 暗光深度学习引擎（ONNX Runtime）",
            bullets = listOf(
                "在「设置 -> 4. M5 暗光深度学习引擎」可切换「仅 ORB / ORB+暗光 DL 融合 / 深度模型主引擎」，默认开启自适应 Gamma+CLAHE 暗光增强与 NNAPI 加速。",
                "支持热导入自定义微调的 vpr_mobilenetv3_gem.onnx、xfeat_m5.onnx 与 yolo11n_landmarks.onnx；旧数据集可在「数据集」页点击「补提 M5 深度特征」一键升级。"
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
        Surface(
            color = BgDark,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, BorderLine),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(14.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("4 模块极简上手指南", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = TextPrimary)
                    }
                }

                HelpGuideContent.sections.forEach { sec ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = CardDark),
                        border = BorderStroke(1.dp, BorderLine),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(sec.title, color = AccentCyan, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            sec.bullets.forEach { line ->
                                Text("• $line", color = TextSecondary, fontSize = 12.sp, lineHeight = 18.sp)
                            }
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
