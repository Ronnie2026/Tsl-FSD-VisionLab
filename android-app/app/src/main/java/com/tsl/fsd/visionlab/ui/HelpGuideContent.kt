package com.tsl.fsd.visionlab.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import com.tsl.fsd.visionlab.ui.theme.WarnAmber

data class HelpSection(
    val title: String,
    val bullets: List<String>
)

/**
 * 集中维护 App 内置帮助说明（每次版本新增功能如 BLE/XFeat/ESP32-P4 时同步更新此处）。
 */
object HelpGuideContent {
    const val GUIDE_VERSION = "v0.7 · CLAHE 昼夜增强 & 时序遮挡容错"

    val sections: List<HelpSection> = listOf(
        HelpSection(
            title = "1. 场景识别是如何激活的？（P0~P4 优先级）",
            bullets = listOf(
                "P0 · 手动纯视觉模式：在「行车」页打开「室内纯视觉调试模式（跳过 GPS 围栏）」立即激活（适合室内测试或无信标地库车位出库）。",
                "P1 · 地面 GPS 电子围栏：录制路线时记下当时坐标（默认 150m 围栏）。开车进入围栏即自动激活，语音播报「已进入视觉导航区域，开始识别」。",
                "P2 · 室内 Wi-Fi / 蓝牙信标围栏（加权评分）：无 GPS 时扫到该场景信标库中的 Wi-Fi BSSID / BLE MAC 且总分 >= 1.0 即激活（INDOOR_BEACON_FENCE），语音播报「已通过室内信标激活视觉导航」。",
                "P3 · 地库入口失锁继承：地面进入入口并确认后，下坡失去 GPS 自动切入「地库失锁继承中」（90s 有效），语音播报「已进入地库，切换视觉续接」。",
                "P4 · 全部不满足则静默：陌生地库、围栏外或未验证镜头一律静默，绝不误报。"
            )
        ),
        HelpSection(
            title = "2. 快速上手 5 步操作流程",
            bullets = listOf(
                "① 固定机位录制：在「行车」页锁定 1x 倍率，点「录制路线」拍下目标路口或地库过程后停止。",
                "② 回放标注 / 双通道导入：在「标注」页支持「文件导入」（手机本地 JSON）与「扫码导入 (PC)」。用电脑运行 tools/pc_studio/server.py 大屏标注发布后，手机扫码自动检测同局域网并下载导入，省去在手机小屏手打。",
                "③ 提取 ORB 发布：点击「提取 ORB 关键帧并发布为本机路线」，等待特征点提取完成。",
                "④ 语音验证阶段：保持「接口」页默认阶段一，试听 L/R/S/C/N 语音并实车复走确认零误报。",
                "⑤ 开启指令互通：确认语音播报准确后，再在「接口」页打开「指令互通」下发给 HTTP / WebSocket / ESP32。"
            )
        ),
        HelpSection(
            title = "3. 同一场景如何录制多个来向？",
            bullets = listOf(
                "同一个场景（例如路线 ID 都填 home_east）可以分别录制南向北、北向南、东向西、进地库、出地库等多趟视频。",
                "在「标注」页切换不同「来向」发布时，系统按「路线 ID + 来向 + 镜头」独立存包，绝对不会互相覆盖。",
                "行车时无需手动切来向，OpenCV ORB 会自动在当前启用的所有来向包中并行匹配；若两个来向内点数过于接近发生冲突，系统会自动静默防误报。",
                "可在「路线」页按场景查看所有来向，支持单独启用/停用或删除某个来向。"
            )
        ),
        HelpSection(
            title = "4. 关键开关与指标解读",
            bullets = listOf(
                "OpenCV CLAHE + ORB 内点数：建库与实时识别均先做 CLAHE(2.5) 局部对比度均衡，压制夜间车灯过曝并拉起地库暗部纹理；经 RANSAC 校验内点数 >= 10 才算有效命中。",
                "时序遮挡容错窗口：通过有序地标序列（0 -> 1 -> 2）消除车速影响；5 秒窗口内允许中途短暂被前车遮挡最多 4 帧不断链，反方向逆序立即拦截。",
                "白天 / 夜间多光线无冲突接力：同一场景同一来向可分别按「白天」「夜间」「地库暗光」「雨夜」建包，系统自动取最高内点并共享同一时序进度，绝不自相冲突。",
                "1x / 0.5x 双镜头隔离：两种倍率各自建库独立验证，切换未验证倍率时一律静默。",
                "两阶段总开关（阶段一/二）：在「设置」页默认处于阶段一（仅语音验证，阻断外部下发）；验证通过后再手动开阶段二。",
                "场景级信标库权重规则：在「路线」页按场景点「管理场景信标库」绑定 Wi-Fi/BLE。BLE >= -82dBm 计 1.0 分；Wi-Fi >= -68dBm 计 1.0 分，-82~-69 计 0.6 分，-88~-83 计 0.35 分，总分 >= 1.0 才激活，防止单弱信号穿墙误触。",
                "场景激活语音提醒设置：在「设置」页可分别开关 GPS 围栏、地库续接、室内 Wi-Fi/蓝牙围栏与纯视觉锁定 4 项激活语音提醒，并支持试听。",
                "Dry-Run 安全位：默认开启（true），下游 ESP32 收到后严禁向车辆 CAN 总线发包。"
            )
        ),
        HelpSection(
            title = "5. L / R / S / C / N 外部指令契约",
            bullets = listOf(
                "标准 JSON 同时包含 command 与单字符 command_code：L（LEFT_TURN 左转）、R（RIGHT_TURN 右转）、S（STRAIGHT 直行）、C（CANCEL 取消）、N（NONE 静默）。",
                "ESP32-CAN 桥接采用 13 字节紧凑帧（0xAA 0x55 帧头 + 小端序号/提前量 + FLAGS.bit0=DRY_RUN + CRC16-CCITT 校验）。"
            )
        ),
        HelpSection(
            title = "6. 车载安全红线",
            bullets = listOf(
                "宁可漏报，绝不误报：未知入口、反方向经过、围栏外相似柱号、地库未知冷启动与多路冲突一律静默。",
                "Phase 1 仅作手机语音/HUD 提示与接口联调；未来实车 CAN 拨杆联调必须在封闭场地由驾驶员全程接管，且以物理急停与人工拨杆接管为最高优先级。"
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
                .fillMaxSize()
                .padding(12.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("使用帮助与操作说明", color = AccentCyan, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("文档版本：${HelpGuideContent.GUIDE_VERSION}", color = WarnAmber, fontSize = 11.sp)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "关闭帮助", tint = TextPrimary)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HelpGuideContent.sections.forEach { sec ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = CardDark),
                            border = BorderStroke(1.dp, BorderLine),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(sec.title, color = AccentCyan, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                sec.bullets.forEach { line ->
                                    Text("• $line", color = TextSecondary, fontSize = 12.sp, lineHeight = 18.sp)
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                ) {
                    Text("我已了解，返回操作")
                }
            }
        }
    }
}
