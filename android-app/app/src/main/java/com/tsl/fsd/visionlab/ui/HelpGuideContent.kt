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
    const val GUIDE_VERSION = "v0.8 · 极简场景版"

    val sections: List<HelpSection> = listOf(
        HelpSection(
            title = "第 1 步 · 建场景（在「场景」页）",
            bullets = listOf(
                "选一个默认场景（如「小区东门」「公司地库」），或点「+ 新建场景」创建你常走的路口。",
                "同一场景可以加入多条来向（南向北/北向南/进地库）与不同光线（白天/夜间），互不覆盖。"
            )
        ),
        HelpSection(
            title = "第 2 步 · 往场景里加数据",
            bullets = listOf(
                "加信标：点「加入信标」勾选周边 Wi-Fi 或蓝牙信标。地面靠 GPS 围栏激活，地库无 GPS 靠信标激活，陌生地库绝不误报。",
                "加标注：在「行车」页录完视频后，点「+ 视频打标加入」或「+ 扫码/文件导入」把多方向转向点提取 ORB 加入本场景。"
            )
        ),
        HelpSection(
            title = "第 3 步 · 行车与外部互通",
            bullets = listOf(
                "在「行车」页固定好手机即可自动识别并语音播报；室内桌面测试可展开底部「调试与仿真」打开纯视觉模式。",
                "确认语音准确后，在「设置」页打开「外部互通」即可把 L/R/S 指令发给车机或 ESP32（默认开启 Dry-Run 安全保护）。"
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
                    Text("3 步极简上手指南", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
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
