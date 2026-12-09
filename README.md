# Tsl-FSD-VisionLab

> **单摄像头 · 固定路线记忆 · 视觉地点识别 · 标准化转向指令输出**  
> 面向车载日常高频场景（小区入口、公司地库、熟悉复杂岔口）的视觉导航实验平台：先在 **Android 手机** 跑通「录制 → 标注 → 视觉匹配 → 提示与外部指令输出」完整闭环，再按验收门槛平滑演进至 **ESP32-CAN 转向拨杆桥接**、**ESP32-P4** 及 **开源行车记录仪 / 边缘 NPU 硬件**。

---

## ⚠️ 安全边界与免责声明

1. **第一阶段严禁直接控车**：本项目 Phase 1 仅做 **视觉识别、语音/HUD 提示与外部指令协议输出（默认 Dry-Run 模拟模式）**。
2. **错误输出比漏报更严重**：遵循「认不准就不播、不发指令」原则（Precision 优先于 Recall）。未知入口、反方向经过、镜头未验、多路冲突或视觉失锁时一律静默。
3. **车端 CAN 桥接安全隔离**：未来对接 ESP32 转 CAN 模拟转向拨杆时，手机端仅输出高层语义指令（如 `LEFT_TURN` / `RIGHT_TURN`），底层 CAN 报文封装、物理急停开关、人工接管优先、冷却防抖与硬件看门狗均由独立 MCU 侧强约束执行；任何实车联调须在封闭安全场地完成，并由驾驶员全程接管车辆。

---

## 1. 项目背景与核心定位

在小区大门、地下车库坡道、无 GPS 或 GPS 漂移严重的室内停车场等固定路线中，传统地图导航往往提前失效或无法区分相似岔口。本项目借鉴 **Visual Teach & Repeat（视觉教-复走）** 与 **Visual Place Recognition（视觉地点识别）** 思想，不做通用陌生环境全图 SLAM，而是聚焦：

- **固定机位、固定常走路线**：录一遍 → 停车标注提醒点 → 下次经过自动识别入口与来向。
- **地理先筛 + 视觉再确认**：地面进入自定义 GPS 围栏才激活对应候选路线；视觉确认入口与连续地标顺序后允许触发；进入地库 GPS 失锁后，继承已验证路线并靠连续地标续接。
- **跨平台核心解耦**：将图像预处理、特征匹配、序列一致性状态机下沉到独立 C++ 模块（`vision-core`），Android 端通过 JNI 调用，确保未来向 **ESP32-P4 / RV1106 / RK3568** 迁移时，**路线数据、盲测数据集与核心判定规则 100% 复用**。

> 参考原型文档已归档至 [`docs/research/tesla-fsd-vision-navigate.html`](docs/research/tesla-fsd-vision-navigate.html)（可直接在浏览器离线打开体验状态机与标注原型）。

---

## 2. 系统总体架构

```mermaid
flowchart LR
    subgraph Android["Phase 1: Android 客户端 (Kotlin + CameraX + JNI)"]
        CAM["CameraX 固定机位取帧\n(1x / 0.5x 独立样本)"]
        SENSOR["GPS 围栏 + IMU 传感器"]
        REC["录制与停车回放标注\n(本地视频 + JSON 标签)"]
        CORE["vision-core (C++ / JNI)\nORB匹配 -> 序列确认 -> 状态机"]
        UI["语音 TTS + HUD 箭头\n(只读/辅助提示)"]
        GW["外部指令输出网关\nCommandDispatcher"]
    end

    subgraph Ext["外部接口与执行端 (Phase 2+)"]
        API["HTTP Webhook / WebSocket / MQTT\n(外部系统 / 车机 / 调试台)"]
        ESP["ESP32 CAN 桥接板\n(BLE / USB-CDC / Wi-Fi)"]
        CAN["车辆 CAN 总线\n(模拟转向拨杆报文 + 硬件急停)"]
    end

    subgraph PC["PC 离线工具链 (数据闭环)"]
        LABEL["CVAT / Label Studio\n深度帧标注"]
        TRAIN["OpenVPRLab / YOLO / XFeat\n轻量模型训练与导出"]
        EVAL["离线回放盲测评测\n(误报/漏报/提前量/延迟)"]
    end

    CAM --> CORE
    SENSOR --> CORE
    CAM --> REC
    REC -->|"导出样本/标注"| PC
    TRAIN -->|"ONNX / TFLite / RKNN"| CORE
    CORE --> UI
    CORE --> GW
    GW --> API
    GW -->|"标准化转向指令"| ESP
    ESP -->|"安全校验 + 看门狗"| CAN
```

---

## 3. 核心业务规则与状态机

继承自研究原型的核心判定约束，所有端侧实现必须严格遵守：

| 场景 | 地理状态 | 视觉证据 | 来向校验 | 系统判定 | 输出指令 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 正常进入熟悉入口 | 进入自定义 GPS 围栏 | 入口 → 连续多帧确认地标 | 匹配（如南向北） | 允许触发 | `LEFT_TURN` / `RIGHT_TURN` / `STRAIGHT` |
| 进入地库后 GPS 失锁 | 继承已确认的入库路线 | 闸机/坡道 → 连续地标续接 | 进库方向一致 | 允许触发 | 按标注输出 |
| 反方向经过同一入口 | 进入围栏 | 地标序列反序（东门 → 入口） | **来向不匹配** | 拦截 | `NONE`（静默） |
| 陌生地库相似柱号 | **在授权围栏外** | 视觉相似 | 未知 | 地理不匹配 | `NONE`（静默） |
| 地库未知点冷启动 | GPS 不可用，入口未确认 | 视觉相似 | 未知 | 未建立有效路线 | `NONE`（静默） |
| 未验证镜头（如切到 0.5×） | 任意 | 任意 | 任意 | **镜头样本未验证** | `NONE`（静默） |

### 关键工程约束
1. **双镜头样本隔离**：`1x` 与 `0.5x` 各自独立录制、独立验证，未通过独立盲测的镜头配置禁止触发。
2. **候选与发布分离**：行驶中人工纠错（标记误报/漏报/时机偏晚）仅写入 `candidate` 候选集，**不会即时修改线上模型/路线**；必须经过独立回放集复测通过后，才发布为新的本机路线版本，并保留历史版本随时回退。
3. **自然地标优先，AprilTag 兜底**：第一轮直接利用门牌、柱号、坡道、墙面标识等自然特征；仅当同一弱纹理地库路口反复误识别时，才在获得许可前提下粘贴不同编号的哑光 AprilTag 作为辅助锚点。

---

## 4. 开源生态调研：录制 → 标注 → 训练 → 部署闭环

> **现状说明**：目前开源社区尚无单一开箱即用的「Android 一体化录制 + 标注 + 训练 + 车用视觉导航」成品 App，但可以通过以下经过验证的开源项目组合成极佳的端到端工程闭环：

### 4.1 视觉路线复走与地点识别（核心算法参考）
| 开源项目 | 定位与核心价值 | 本项目如何借鉴 / 取舍 |
| :--- | :--- | :--- |
| **[OpenCV ORB + Homography](https://docs.opencv.org/4.x/d7/dff/tutorial_feature_homography.html)** | 零训练局部特征提取与几何一致性校验 | **Phase 1 主力方案**：免训练，直接用 Android C++/NDK 跑通自然地标匹配与验证 |
| **[OpenSeqSLAM2.0](https://github.com/qcr/openseqslam2)** ([论文](https://arxiv.org/abs/1804.02156)) | 多帧序列匹配，对昼夜/光照变化极鲁棒 | 借鉴「序列窗口评分 + 连续帧确认」思想，用 C++ 重写进 `vision-core`（不直接用 MATLAB 代码） |
| **[QVPR/teach-repeat](https://github.com/QVPR/teach-repeat)** | 单目视觉教-复走架构 | 借鉴「录制关键帧图库 + 复走重定位」数据结构；不照搬机器人轮速控制部分 |
| **[ASRL/vtr3](https://github.com/utiasASRL/vtr3)** | 工业级 Visual Teach & Repeat 3（C++） | 参考多经验（Multi-Experience，如白天/夜晚同一路线）拓扑图组织方式 |
| **[AprilRobotics/apriltag](https://github.com/AprilRobotics/apriltag)** | 高鲁棒低算力视觉基准标签 | 仅作暗光/弱纹理地库的低成本兜底锚点 |
| **[occamLab/Clew](https://github.com/occamLab/Clew)** | 手机端室内录路、标点与语音引导 App | 借鉴移动端录路、停车标点与语音交互 UX（不照搬其步行室内定位逻辑） |
| **[Google Project Guideline](https://github.com/google-research/project-guideline)** | Android C++/JNI + ARCore 位姿 + 低延迟音频 | 借鉴 Android NDK/JNI 线程架构、跟踪置信状态机与低延迟音频播报；不照搬其引导线分割模型 |

### 4.2 开源「录制 → 标注 → 训练 → 端侧部署」工具链（Phase 1.5+ 升级路线）
当传统 ORB 特征在极端暗光、雨夜或大视角变化下出现漏报时，可无缝接入以下端到端开源训练与量化部署闭环：

1. **录制端（Android App 内置）**：
   - CameraX 同步录制前挡视频 + 时间戳对齐的 `GPS / IMU / 镜头倍率 (1x / 0.5x) / 曝光参数` 元数据，打包为标准 Session Bundle。
   - 停车后在 App 内直接拖动时间轴打标（`LEFT_TURN` / `RIGHT_TURN` / `STRAIGHT` / `NONE` + 来向），导出与原型兼容的 JSON 标签（先进入 `candidate` 候选集）。
2. **标注工具（PC 端深度标注）**：
   - **[CVAT](https://github.com/cvat-ai/cvat)** 或 **[Label Studio](https://github.com/HumanSignal/label-studio)**：导入 App 录制的路测视频与元数据，进行关键帧分类、地标框选（柱号 / 闸机 / 指示牌）或序列起止区间标注，支持多人复核与版本管理。
3. **训练与端侧导出（模型升级与硬件适配）**：
   - **全局地点识别（VPR 推荐）**：**[OpenVPRLab](https://github.com/amaralibey/OpenVPRLab)** / **[Deep Visual Geo-localization Benchmark](https://github.com/gmberton/deep-visual-geo-localization-benchmark)** —— 训练或微调 **EigenPlaces / MixVPR / MegaLoc** 等轻量骨干与聚合头，将每帧压缩为紧凑全局特征向量，导出 **ONNX / TFLite / RKNN** 部署至手机或边缘 NPU，大幅提升跨昼夜认路鲁棒性。
   - **轻量局部特征匹配增强**：**[XFeat](https://github.com/verlab/accelerated_features)** / **[XFeat-ONNX](https://github.com/DavideCatto/XFeat-ONNX)**（64 维紧凑描述子，替代传统 ORB）—— 导出固定输入分辨率的 `.onnx` 后，在 Android 端通过 **ONNX Runtime Mobile + NNAPI / GPU Delegate** 加速推理，改善暗光与强逆光匹配。
   - **特定地标检测与 ESP32-P4 量化部署**：**[Ultralytics YOLO](https://github.com/ultralytics/ultralytics)** 配合乐鑫 **[esp-detection](https://github.com/espressif/esp-detection)** 与 **[ESP-DL](https://github.com/espressif/esp-dl)**，训练车库编号/指示牌/闸机检测模型，完成 INT8 量化校准并导出 `.espdl`（同时支持导出 TFLite / NCNN / RKNN）；在 **ESP32-P4** 上可通过 **[ESP-VISION](https://github.com/espressif/esp-vision)** / **[ESP-WHO](https://github.com/espressif/esp-who)** 直接跑通 **AprilTag** 与 **YOLO INT8** 推理。
4. **离线回放盲测（PC 评测门槛）**：
   - 任何新训练模型或新路线版本，必须先用本地独立盲测视频跑通统计评测（误报、漏报、提前量、单帧延迟），达标后再替换 `verified` 版本。

---

## 5. 外部指令输出接口与 ESP32-CAN 桥接协议规划

为满足「Android 端输出左转/右转/直行指令，调用外部接口，未来对接 ESP32 转 CAN 模拟拨杆」的需求，系统定义统一的 **指令事件契约（Navigation Command Contract）**。

### 5.1 标准 JSON 指令格式（HTTP Webhook / WebSocket / MQTT / BLE-JSON）

```json
{
  "protocol_version": "1.0",
  "seq": 1024,
  "timestamp_ms": 1765267200123,
  "route_id": "company_b2_east",
  "route_version": "v1.2-verified",
  "approach": "south_to_north",
  "lens": "1x",
  "command": "LEFT_TURN",
  "command_code": "L",
  "confidence": 0.94,
  "matched_frames": 6,
  "lead_time_ms": 2500,
  "dry_run": true
}
```

- `command` 枚举：`LEFT_TURN` | `RIGHT_TURN` | `STRAIGHT` | `CANCEL` | `NONE`
- `command_code` 短码：`L` | `R` | `S` | `C` | `N`（与上面枚举一一对应，便于外部接口及蓝牙/串口模块快速解析）
- `seq`：单调递增序列号，用于接收端去重与幂等校验
- `dry_run`：安全标志位；`true` 表示仅做测试/日志/模拟，ESP32 收到后**禁止**向 CAN 总线发包
- **两阶段外发开关**：App 默认处于「语音验证阶段」，先对 `L/R/S/C/N` 做本地中文语音与 HUD 验证（阻断外部通信下发）；验证通过后在「接口」页开启「指令互通」，再放行 HTTP Webhook / WebSocket / 蓝牙 BLE 下发。

### 5.2 支持的输出通道（插件化 `CommandSink`）
- **LocalVoiceHudSink**（默认开启）：Android 本地 TTS 语音播报 + 屏幕方向箭头提示
- **HttpWebhookSink**：POST JSON 至指定外部服务地址（支持超时控制与失败不阻塞视觉主线程）
- **WebSocket / MqttSink**：低延迟双向长连接，适合车机大屏、远程调试台或车载树莓派/网关订阅
- **Esp32BridgeSink（Phase 2）**：通过 **BLE GATT**、**USB Serial (OTG CDC)** 或 **Wi-Fi UDP/TCP** 发送紧凑指令帧（含帧头、命令字、置信度、序列号、CRC16 校验与 1Hz 心跳）至 ESP32

### 5.3 ESP32-CAN 桥接安全机制（Phase 2 设计）
```
Android Vision App ──(BLE / USB-CDC, 带CRC+心跳)──▶ ESP32 (S3/C3 + TWAI/CAN) ──▶ 车辆 CAN 总线
```
- **物理使能开关**：ESP32 预留独立硬件拨动开关，断开时物理切断 CAN TX。
- **单脉冲与冷却锁（Cooldown）**：同一路口触发一次模拟拨杆后强制进入冷却窗口（如 8~15 秒），防止连续误触发。
- **人工接管优先**：监听 CAN 总线原有转向拨杆/方向盘状态，一旦检测到人工操作立即中止模拟输出。

---

## 6. 硬件演进路线图

遵循「**先在手机验证认路精度，再决定买哪块板**」的务实路线：

| 阶段 | 目标平台 | 核心任务 | 升级准入门槛 |
| :--- | :--- | :--- | :--- |
| **Phase 1（当前）** | **Android 手机**（现有机型，不买新硬件） | CameraX 取帧 + GPS 围栏 + 录制回放标注 + `vision-core` (C++/JNI ORB 序列匹配) + TTS/HUD + 外部 HTTP/WS/BLE 接口 | 独立盲测回放（白天/夜晚/反向/相似柱号/地库失锁）达标，**零误报**或误报受控 |
| **Phase 2** | **Android + ESP32-CAN 桥接** / **ESP32-P4 视觉评估** | 1. 手机通过 BLE/USB 联调 ESP32-CAN 模拟转向拨杆（先台架测试）<br>2. 用同一批留存视频评估 **ESP32-P4**（ESP-WHO / ESP-DL + 固定地标/AprilTag）的识别率与延迟 | 端到端指令延迟稳定，硬件看门狗与急停验证通过；P4 跑通同批回放 |
| **Phase 3** | **专用视觉板 / 开源行车记录仪形态** | 若 P4 算力不足或不愿贴标，迁移 `vision-core` + 轻量 VPR/YOLO 模型至：<br>• **Luckfox Pico Ultra (RV1106 + RKNN)** / **MaixCAM**<br>• **瑞芯微 RK3566 / RK3568 / RK3588**（Android/Linux + RKNN NPU）<br>• 参考 **Pi-Videoreg** 采集插件架构与 **openpilot** 温控实践，镜头与主机分体避热 | 高温暴晒冷启动、掉电恢复、长期稳定运行验证通过 |

---

## 7. 规划目录结构

```text
Tsl-FSD-VisionLab/
├── README.md                              # 项目总览与规划（本文档）
├── docs/
│   ├── research/
│   │   └── tesla-fsd-vision-navigate.html # 初始交互原型与硬件/开源调研文档
│   ├── architecture.md                    # 系统架构与状态机详细设计
│   └── acceptance-criteria.md             # 路测与盲测验收清单
├── protocol/
│   ├── command-schema.json                # 外部转向指令标准 JSON Schema
│   └── esp32-bridge-frame.md              # ESP32 串口/BLE 二进制帧与安全规范
├── vision-core/                           # 跨平台 C++ 视觉核心（Android JNI / Linux / 桌面评测共用）
│   ├── CMakeLists.txt
│   ├── include/                           # 匹配器、序列状态机、地理围栏接口
│   └── src/                               # ORB 特征匹配、序列一致性校验、AprilTag 扩展
├── android-app/                           # Android 客户端（Kotlin + Jetpack Compose + CameraX + JNI）
│   ├── app/                               # 录制、回放标注、实时识别、HUD/TTS、外部接口配置
│   └── gradle/
├── tools/                                 # PC 端离线评测与数据闭环脚本（Python）
│   ├── replay_eval/                       # 独立盲测回放评测（误报/漏报/提前量统计）
│   └── export_cvat/                       # App 标注 JSON <-> CVAT / OpenVPRLab 格式转换
└── firmware/                              # 后续硬件端代码预留
    ├── esp32-can-bridge/                  # ESP32 接收指令 -> CAN 模拟拨杆（含安全锁）
    └── esp32-p4-vision/                   # ESP32-P4 轻量视觉识别移植验证
```

### 核心规划文档索引
- 交互研究原型：[`docs/research/tesla-fsd-vision-navigate.html`](docs/research/tesla-fsd-vision-navigate.html)
- 系统架构与状态机详细设计：[`docs/architecture.md`](docs/architecture.md)
- 路测与独立盲测验收清单：[`docs/acceptance-criteria.md`](docs/acceptance-criteria.md)
- 外部转向指令 JSON Schema：[`protocol/command-schema.json`](protocol/command-schema.json)
- ESP32 串口/BLE 二进制帧与安全规范：[`protocol/esp32-bridge-frame.md`](protocol/esp32-bridge-frame.md)

---

## 8. 开发里程碑（Milestone）

- [x] **M0 · 项目调研与规划**：整理视觉路线记忆原型、开源工具链选型、外部指令协议与硬件演进规划
- [x] **M1 · Android 录制与回放标注闭环**：CameraX 固定倍率（`1x` / `0.5x`）录制 Session Bundle（视频 + GPS 元数据）；停车后本地回放打标（支持多方向快捷选择、内置道路交通/地库快捷词典、`LEFT_TURN` / `RIGHT_TURN` / `STRAIGHT` / `NONE`）；支持 **独立 PC 标注工作台（[`tools/pc_studio/`](tools/pc_studio/server.py)）+ 手机端「文件导入」与「扫码导入（局域网发现 / 同网段检测 / 二维码下载）」**，并导出 `labels.candidate.json`
- [x] **M2 · OpenCV ORB 端侧识别引擎与建库闭环**：已接入 OpenCV 4.9.0（`arm64-v8a`）ORB 500 特征提取 + Hamming KNN Ratio Test + RANSAC Homography 内点校验；支持同场景多来向独立建库（`routeId + approach + lens`）、自动并行匹配（含多来向冲突静默）、**场景级 Wi-Fi MAC / BLE 信标加权室内围栏**（`INDOOR_BEACON_FENCE`，BLE/Wi-Fi 权重评分 `>= 1.0` 激活）与 P0~P4 激发优先级状态机
- [x] **M3 · 语音/HUD 提示与外部接口输出**：已实现本地 TTS 语音（含 `L/R/S/C/N` 语音验证阶段及「设置」页激活语音提醒开关）、大箭头 HUD、两阶段外发总开关、HTTP Webhook / WebSocket 网关、ESP32 13 字节二进制帧编码、`Dry-Run` 审计日志与 App 内可维护「帮助说明」（`HelpGuideContent.kt`）
- [ ] **M4 · 独立盲测验收**：同一机位采集白天、夜晚、反向、陌生地库相似柱号、进库失锁等独立测试视频，统计误报率、漏报率、提醒提前量与单帧耗时
- [ ] **M5 · 数据闭环与硬件延伸**：接入 CVAT + OpenVPRLab/XFeat 应对暗光难题；联调 ESP32-CAN 桥接台架测试与 ESP32-P4 移植评估

---

## 9. 最低成本验收标准（先证伪，再扩大范围）

1. **同机位多工况采集**：同一固定机位录制熟悉入口的白天、夜晚、反向经过视频，并保留至少 1 趟**完全未参与标注**的独立视频作为盲测集。
2. **必测负样本**：
   - 围栏外的相似柱号/相似路口 → 必须静默
   - 同一入口反方向经过 → 必须静默
   - 进地库后 GPS 失锁 → 必须仅在已确认入口前提下续接提示
   - 地库未知地点直接冷启动 → 必须静默
   - 切换到未验证的镜头倍率（如 0.5×） → 必须静默
3. **量化记录**：按镜头倍率、来向、光线分组记录 **误报数、漏报数、方向报反次数、提醒提前量（秒）、端侧单帧延迟（ms）**。

---

## 10. 快速开始与本地构建

1. **体验离线研究原型**：直接在桌面或手机浏览器打开 [`docs/research/tesla-fsd-vision-navigate.html`](docs/research/tesla-fsd-vision-navigate.html)，查看 5 种典型工况状态机、试听语音提示并测试本地视频回放打标导出 JSON。
2. **编译并测试跨平台 C++17 核心（`vision-core/`）**：
   ```bash
   cmake -S vision-core -B vision-core/build
   cmake --build vision-core/build
   ctest --test-dir vision-core/build --output-on-failure
   ```
3. **运行 Android 单元测试、编译 Debug APK 并 ADB 安装到手机**（需 JDK 17）：
   ```bash
   cd android-app
   JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home ./gradlew testDebugUnitTest assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   adb shell am start -n com.tsl.fsd.visionlab/.MainActivity
   ```
4. **启动独立 PC 端视频标注工作台（大屏标注 + 手机扫码/局域网拉取）**：
   ```bash
   python3 tools/pc_studio/server.py
   ```
   浏览器打开终端打印的 `http://<PC局域网IP>:8765`，导入视频快捷键打标并点击「发布到局域网供手机扫码」，然后在手机 App **「标注 → 扫码导入 (PC)」** 扫码或自动发现拉取。
5. **阅读架构与验收规范**：路测前核对 [`docs/architecture.md`](docs/architecture.md)、[`protocol/command-schema.json`](protocol/command-schema.json) 与 [`docs/acceptance-criteria.md`](docs/acceptance-criteria.md)。
