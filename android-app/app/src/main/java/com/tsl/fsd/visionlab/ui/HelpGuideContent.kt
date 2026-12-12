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
    const val GUIDE_VERSION = "识别 · 路线 · 设置"

    val sections: List<HelpSection> = listOf(
        HelpSection(
            title = "设置",
            bullets = listOf(
                "识别默认使用 GPS，Wi-Fi 和蓝牙辅助分别开启。录制的采集选项独立。测试后在「识别诊断日志」查看关键帧比对和未触发原因，可导出诊断包。",
                "可切换暗夜精灵和皎白月光。场景提醒与转向语音可单独开关。纯视觉命中响一声，定位或信标辅助命中响两声。在「模型管理与诊断」中可以查看或导出日志。"
            )
        ),
        HelpSection(
            title = "场景",
            bullets = listOf(
                "在场景下点「录制新线路」添加路线方案。任一已启用线路都能识别该场景。展开方案可标注、补录视角或移除。新录制的视角默认待验证。回看时点播放旁的倍速，选择 0.25×、0.5×、0.8× 或 1×。播放中可连续点方向或地标，按原视频时间打标。需要精调时点暂停，逐帧定位后再标记。",
                "场景设置中选择节能、均衡或增强。定位围栏可保留原中心或使用当前位置，拖动半径预览后保存。",
                "先在识别页选择镜头，录制页会显示采集倍率。复跑时使用同一摄像头和倍率，镜头不匹配的路线不会参与识别。",
                "回看时点「导入标注 JSON」，选择 PC 为同一录像导出的标注。点时间定位，点方向修改或删除。口令默认「不提示」，请逐条核对后保存。",
                "录制时可在右上角「高级」选择采集 GPS、Wi-Fi 和蓝牙。回看画面会显示该时刻的采集参考，点「信标捕获」可移除不需要的无线信号。"
            )
        ),
        HelpSection(
            title = "识别",
            bullets = listOf(
                "App 默认打开「识别」页。匹配到启用场景里的路线提示点后，按当前设置提示方向。",
                "点甲虫图标查看实时日志、切换检测框和纯视觉测试。测试时跳过围栏，结束后请关闭。暂停识别会释放摄像头和停止扫描。"
            )
        ),
        HelpSection(
            title = "视觉引擎",
            bullets = listOf(
                "在「设置 → 模型管理与诊断」查看当前识别模式与暗光增强设置。",
                "旧录像可在「素材库」点击「补充暗光特征」。自定义模型位于「高级模型扩展」。"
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
