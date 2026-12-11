# Tsl-FSD-VisionLab

> **单摄像头 · 后视镜固定路线记忆 · 多来向视觉识别 · Wi-Fi/BLE 室内围栏 · 标准化转向指令输出**  
> 面向车载日常高频场景（小区门口、公司附近复杂路口、地下车库）的视觉导航实验平台：先在 **Android 手机** 跑通「后视镜录制 → 多方向标注（或 PC 大屏标注扫码同步）→ OpenCV ORB 匹配 → 语音验证 → 外部指令输出」完整闭环，再按验收门槛平滑演进至 **ESP32-CAN 转向拨杆桥接**、**ESP32-P4** 及 **开源行车记录仪 / 边缘 NPU 硬件**。
>
> **📦 成品下载（Releases）**：前往 [**GitHub Releases (v0.6.0)**](https://github.com/Ronnie2026/Tsl-FSD-VisionLab/releases/tag/v0.6.0) 可直接下载已编译好的 **Android 安装包（`.apk`）** 与 **PC 标注工作台便携包（`.zip`）**。

---

## 📑 文档目录（快速跳转）

- [⚠️ 安全边界与免责声明](#%EF%B8%8F-安全边界与免责声明)
- [1. 项目背景与核心定位](#1-项目背景与核心定位)
- [2. 运行平台与硬件演进路线](#2-运行平台与硬件演进路线)
- [3. 核心应用场景、激发优先级与防误报规则](#3-核心应用场景激发优先级与防误报规则)
- [4. 系统总体架构](#4-系统总体架构)
- [5. 视觉识别选型与数据集/训练闭环](#5-视觉识别选型与数据集训练闭环)
- [6. 外部指令接口与 ESP32-CAN 桥接协议](#6-外部指令接口与-esp32-can-桥接协议)
- [7. 完整使用指南（手机端 + PC 工作台 + 数据集导入）](#7-完整使用指南手机端--pc-工作台--数据集导入)
- [8. 项目目录结构与核心模块索引](#8-项目目录结构与核心模块索引)
- [9. 本地构建、测试与真机部署](#9-本地构建测试与真机部署)
- [10. 开发里程碑与验收标准](#10-开发里程碑与验收标准)

---

## ⚠️ 安全边界与免责声明

1. **第一阶段严禁直接控车**：本项目 Phase 1 仅做 **视觉识别、本地语音/HUD 提示与外部指令协议输出**；App 默认处于「**阶段一：语音验证中**」（阻断外部下发）且默认开启 **`dry_run = true`**。
2. **错误输出比漏报更严重**：遵循「认不准就不播、不发指令」原则（Precision 优先于 Recall）。未知入口、反方向经过、镜头未验、多来向冲突、未激活区域或视觉失锁时一律静默。
3. **车端 CAN 桥接安全隔离**：未来对接 ESP32 转 CAN 模拟转向拨杆时，手机端仅输出高层语义指令（`LEFT_TURN`/`L`、`RIGHT_TURN`/`R`），底层 CAN 报文封装、物理急停开关、人工接管优先、冷却防抖（8~15s）与 1Hz 心跳看门狗均由独立 MCU 侧强约束执行（详见 [`protocol/esp32-bridge-frame.md`](protocol/esp32-bridge-frame.md)）。任何实车联调须在封闭安全场地完成，并由驾驶员全程接管车辆。

---

## 1. 项目背景与核心定位

在小区大门、公司园区入口、无 GPS 或 GPS 漂移严重的地下车库坡道等日常固定路线中，传统地图导航往往提前结束导航、在地下失联，或无法区分长相极其相似的岔口与柱号。本项目借鉴 **Visual Teach & Repeat（视觉教-复走）** 与 **Visual Place Recognition（视觉地点识别）** 思想，不做陌生环境通用全图 SLAM，而是聚焦：

- **后视镜固定机位 · 同场景多来向记忆**：同一路口/地库支持录入「南向北 / 北向南 / 东向西 / 进地库 / 出地库」等多个来向包且互不覆盖，行车时自动并行比对。
- **地理/信标先筛 + 视觉序列再确认**：地面靠 GPS 围栏激活，进地库靠入口确认继承，车位无 GPS 冷启动靠 **场景级 Wi-Fi MAC / 蓝牙信标加权围栏** 激活；激活后再经 OpenCV ORB + RANSAC 几何内点与连续正向序列确认，才允许输出提示。
- **跨平台核心解耦**：核心地理围栏、序列状态机与协议契约已同时在 C++17（[`vision-core/`](vision-core/CMakeLists.txt)）与 Android Kotlin 中实现同构验证，确保未来迁移至 **ESP32-P4 / RV1106 / RK3568** 时，**路线数据、盲测数据集与判定规则 100% 复用**。

> 延伸阅读：
> - 离线交互研究原型：[`docs/research/tesla-fsd-vision-navigate.html`](docs/research/tesla-fsd-vision-navigate.html)
> - 系统架构与状态机详细设计：[`docs/architecture.md`](docs/architecture.md)
> - 路测与独立盲测验收清单：[`docs/acceptance-criteria.md`](docs/acceptance-criteria.md)

---

## 2. 运行平台与硬件演进路线

遵循「**先用现成手机跑通闭环与盲测，再决定采购哪块硬件**」的务实路径：

| 阶段 | 运行平台 | 核心定位与能力 | 升级准入门槛 |
| :--- | :--- | :--- | :--- |
| **Phase 1（当前主力）** | **Android 手机**（`arm64-v8a`，Android 8.0+ / API 26+） | CameraX 固定倍率取帧/录像 + GPS/Wi-Fi/BLE 激活 + **OpenCV 4.9 ORB+RANSAC** 实时识别 + 多来向并行匹配 + 语音/HUD + HTTP/WS/ESP32 预览 | 独立盲测（白天/夜晚/反向/相似柱号/地库失锁）达标，**零误报** |
| **配套桌面端（已上线）** | **独立 PC 标注工作台**（Python 3 + 浏览器，macOS / Linux / Windows） | 大屏回放路测视频、快捷键打标、导入导出 JSON、生成离线二维码 + UDP 局域网自动发现供手机扫码下载；支持 YOLO/COCO 数据集转换与预标注 | 与手机 App「文件导入 / 扫码导入」无缝打通 |
| **Phase 2** | **Android + ESP32-CAN 桥接** / **ESP32-P4 评估** | 1. 手机通过 USB-CDC / BLE GATT 发送 13 字节帧联动 ESP32-S3/C3 模拟拨杆（先桌面台架测试）<br>2. 用同一批盲测视频评估 **ESP32-P4**（ESP-DL `.espdl` YOLO / AprilTag）识别率与延迟 | 硬件看门狗、急停与人工接管 100% 验证通过；P4 跑通同批回放 |
| **Phase 3** | **专用视觉板 / 开源行车记录仪形态** | 迁移 `vision-core` + 轻量 VPR/YOLO 至 **Luckfox Pico Ultra (RV1106)** / **MaixCAM** / **RK3568 (RKNN)**；参考 **Pi-Videoreg** 插件架构与 **openpilot** 分体避热设计 | 高温暴晒冷启动、掉电恢复、长期稳定运行验证通过 |

---

## 3. 核心应用场景、激发优先级与防误报规则

### 3.1 场景激发优先级（P0 ~ P4）

为兼顾地面、地下车库与纯室内调试，同时保证**陌生地库 100% 不误报**，系统严格按以下优先级激活场景识别（对应源码 [`AppContainer.kt`](android-app/app/src/main/java/com/tsl/fsd/visionlab/AppContainer.kt) 与 [`VisionStateMachine.kt`](android-app/app/src/main/java/com/tsl/fsd/visionlab/engine/VisionStateMachine.kt)）：

| 优先级 | 激活方式 | 适用场景 | 状态枚举 (`geo_state`) | 默认激活语音提醒 |
| :--- | :--- | :--- | :--- | :--- |
| **P0** | **手动纯视觉调试模式** | 室内桌面测试、未绑信标的无 GPS 车位临时出库 | `IN_FENCE`（跳过围栏） | *「已开启纯视觉场景识别」* |
| **P1** | **地面 GPS 电子围栏** | 小区门口、公司附近路口（默认半径 150m） | `IN_FENCE` | *「已进入视觉导航区域，开始识别」* |
| **P2** | **场景级 Wi-Fi / BLE 信标围栏** | 地库车位冷启动、进库无 GPS 或 GPS 漂移区域 | `INDOOR_BEACON_FENCE` | *「已通过室内信标激活视觉导航」* |
| **P3** | **地库入口确认后失锁继承** | 地面已确认入口后下坡入库失锁（默认保留 90 秒） | `GARAGE_INHERITED` | *「已进入地库，切换视觉续接」* |
| **P4** | **全部不满足 → 静默** | 陌生地库、围栏外、未验证镜头、未知冷启动 | `OUT_OF_FENCE` / `GPS_LOST_UNVERIFIED` | 静默，跳过视觉匹配 |

### 3.2 室内信标库关联与加权评分规则（防穿墙误触）

- **场景级共享绑定**：信标库按**场景（`routeId`）**关联（在 App「路线 → 管理场景信标库」中勾选，同一场景下的多个来向自动共享）；信标**仅负责激活场景进入识别**，不直接替代视觉触发转向。
- **加权评分门槛（总分 `>= 1.0` 才激活**，详见 [`IndoorBeaconScanner.kt`](android-app/app/src/main/java/com/tsl/fsd/visionlab/sensor/IndoorBeaconScanner.kt)）：
  - **BLE 蓝牙信标**：`>= -82 dBm` 计 **`1.0` 分**（近距单信标即可激活）；`-88 ~ -83 dBm` 计 `0.6` 分。
  - **Wi-Fi BSSID (MAC)**：贴脸极强（`>= -68 dBm`）计 **`1.0` 分**；普通强信号（`-82 ~ -69 dBm`）计 **`0.6` 分**（需至少 2 个绑定 AP 凑满 `1.2` 分）；弱信号（`-88 ~ -83 dBm`）计 **`0.35` 分**（单弱信号穿墙绝不误激活）。

### 3.3 核心防误报与状态机判定表

| 工况场景 | 激活 / 地理状态 | 视觉证据 | 来向 / 镜头校验 | 系统判定 | 输出指令 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **TC-01** 熟悉入口正常进入 | `IN_FENCE` | ORB 内点 `>= 10`；连续正向序列 `0 → 1` | 来向匹配 + 已验 `1x` | 允许触发 | `LEFT_TURN` (`L`) / `RIGHT_TURN` (`R`) |
| **TC-02** 入库后 GPS 失锁 | `GARAGE_INHERITED` | 入口已确认 → 坡道 → 柱号连续续接 | 进库方向一致 | 允许触发 | 按标注输出（带 10s 冷却锁） |
| **TC-03** 反方向经过同一入口 | `IN_FENCE` | 地标序号逆序（如 `1 → 0`） | **来向不匹配** | 拦截 (`approach_mismatch`) | `NONE`（静默） |
| **TC-04** 陌生地库相似柱号 | `OUT_OF_FENCE` | 画面相似 | 无围栏且无绑定信标 | 地理拦截 (`out_of_fence`) | `NONE`（静默） |
| **TC-05** 地库未知点冷启动 | `GPS_LOST_UNVERIFIED` | 画面相似 | 未经入口且无信标 | 拦截 (`gps_lost_unverified`) | `NONE`（静默） |
| **TC-06** 切换到未验证镜头 | 任意 | 任意 | `0.5x` 未验样本 | 镜头拦截 (`lens_unverified`) | `NONE`（静默） |
| **多来向相似冲突** | `IN_FENCE` / `INDOOR_BEACON_FENCE` | Top-1 与 Top-2 来向内点差 `< 3` | 来向歧义 | 冲突拦截 (`ambiguous_conflict`) | `NONE`（静默） |

---

## 4. 系统总体架构

```mermaid
flowchart LR
    subgraph Mobile["Android 手机端 (Kotlin + Compose + CameraX)"]
        CAM["CameraX 固定机位\n1x / 0.5x 隔离取帧与录像"]
        SEN["多源激活感知\nGPS 围栏 + Wi-Fi MAC / BLE 加权信标"]
        REC["录制与标注工作台\nSession Bundle + 词典 + 扫码/文件导入"]
        ORB["OpenCV 4.9 视觉引擎\nORB(500) + KNN + RANSAC Homography"]
        FSM["多来向序列状态机\n正反向校验 / 失锁继承 / 冲突静默 / 冷却锁"]
        GW["两阶段指令网关 CommandDispatcher\n语音验证阶段 <-> 指令互通阶段"]
    end

    subgraph PC["PC 独立工具链 (tools/)"]
        PCS["PC 标注工作台 server.py\n视频快捷键打标 + 离线二维码 + UDP发现"]
        HUB["数据集导入与预标注 dataset_hub\nCOCO/TT100K 映射 + YOLO11n 自动打标"]
        CORE["跨平台 C++17 核心 vision-core\n桌面盲测 & 未来 NDK/Linux/边缘端复用"]
    end

    subgraph Ext["外部执行与车端 (Phase 2+)"]
        API["HTTP Webhook / WebSocket\n标准 JSON (含 command_code L/R/S/C/N)"]
        ESP["ESP32-CAN 桥接板\n13字节帧(CRC16) + 1Hz心跳 + 物理急停"]
        CAN["车辆 CAN 总线\n人工接管最高优先"]
    end

    CAM --> REC
    CAM --> ORB
    SEN --> FSM
    ORB --> FSM
    PCS -->|"扫码下载 / 局域网发现 / 导出JSON"| REC
    HUB -->|"prelabels.json"| PCS
    HUB -->|"prelabels.json"| REC
    REC -->|"抽帧建库 (多来向独立包)"| ORB
    FSM --> GW
    GW --> API
    GW -->|"Phase 2 BLE/USB-CDC"| ESP
    ESP --> CAN
```

详细接口定义与类结构请查阅 [`docs/architecture.md`](docs/architecture.md)。

---

## 5. 视觉识别选型与数据集/训练闭环

### 5.1 为什么选三阶段渐进架构（及对 VSLAM / VLM / LSVM 的取舍）

1. **阶段 A（已落地 · 免训练基线）：`OpenCV 4.9 ORB + RANSAC Homography` + `序列窗口状态机`**
   - 无需训练 GPU，手机端录完标注即可当场抽取关键帧描述子跑通认路；配合多来向并行匹配与序列约束，单帧延迟可控且零外场即可验证。
2. **阶段 B（后续 M5 暗光/雨夜主力）：`OpenVPRLab (EigenPlaces/MixVPR)` + `XFeat-ONNX` + `YOLO11n`**
   - 当 ORB 在暗光地库/逆光漏报偏多时，导出固定尺寸 `.onnx` 走 **ONNX Runtime Mobile (NNAPI)** 替换特征提取后端，**不改动状态机与外部协议**；地库固定柱号/标志检测可训练 **YOLO11n** 并通过乐鑫 `esp-detection` 量化为 `.espdl` 部署至 **ESP32-P4**（极端弱纹理拐角再用 **AprilTag** 贴标兜底）。
3. **关于常见模型缩写取舍**：
   - **VSLAM（ARCore / ORB-SLAM3）**：管连续相对位姿，不直接负责跨趟认入口；仅留作后期增强（如贴地 AR 箭头）。
   - **VLM（大模型）**：端侧实时太重，定位为 PC 端离线自动预标注助手。
   - **LSVM / LVSM**：传统线性分类器已被 YOLO/深度特征取代，LVSM 用于新视角合成，均不作为主力。

### 5.2 开源道路交通数据集与自动预标注工具

为避免每帧手工打标，仓库已内置类别词典与一键导入工具（详见 [`tools/dataset_hub/README.md`](tools/dataset_hub/README.md)）：
- **类别词典**：[`datasets/catalog/coco_road_classes.json`](datasets/catalog/coco_road_classes.json)（COCO 80 类道路核心筛选）、[`datasets/catalog/tt100k_cn_signs.json`](datasets/catalog/tt100k_cn_signs.json)（中国 TT100K 标志与 `L/R/S/N` 推荐映射）。
- **数据集导入转换**：[`tools/dataset_hub/import_dataset.py`](tools/dataset_hub/import_dataset.py) 支持 **YOLO / COCO** 标注集一键转为 App 可导入的 JSON（仓库已附带示例转换结果 [`datasets/samples/tsl_road_prelabels.json`](datasets/samples/tsl_road_prelabels.json)）。
- **视频自动预打标**：[`tools/dataset_hub/auto_prelabel.py`](tools/dataset_hub/auto_prelabel.py) 调用 `YOLO11n` 对手机录制的 `video.mp4` 按秒抽帧识别路标/车辆/红绿灯，自动生成候选预标注 JSON。

---

## 6. 外部指令接口与 ESP32-CAN 桥接协议

### 6.1 标准 JSON 指令契约（[`protocol/command-schema.json`](protocol/command-schema.json)）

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
  "dry_run": true,
  "geo_state": "IN_FENCE"
}
```

- `command` / `command_code` 映射：`LEFT_TURN` (`L`) | `RIGHT_TURN` (`R`) | `STRAIGHT` (`S`) | `CANCEL` (`C`) | `NONE` (`N`)。
- `geo_state` 枚举：`OUT_OF_FENCE` | `IN_FENCE` | `GARAGE_INHERITED` | `INDOOR_BEACON_FENCE` | `GPS_LOST_UNVERIFIED`。
- **两阶段安全开关**：App **「设置」** 页默认开启 **「阶段一：语音验证中」**，只播报语音与预览 13 字节帧；先点击 **`L / R / S / C / N`** 按钮验证语音准确无误后，再手动打开 **「阶段二：指令互通」** 放行 HTTP Webhook / WebSocket / 蓝牙 BLE 下发。
- **场景激活语音提醒**：在 **「设置」** 页可独立开关并试听「GPS 电子围栏激活」「地库失锁继承激活」「室内 Wi-Fi/蓝牙围栏激活」「纯视觉/视觉锁定」4 项提醒（边沿触发 + 6 秒防抖）。

### 6.2 ESP32-CAN 13 字节二进制帧（[`protocol/esp32-bridge-frame.md`](protocol/esp32-bridge-frame.md)）

- 帧结构：`SOF(2B 0xAA55)` | `VER(1B)` | `TYPE(1B)` | `SEQ(2B LE)` | `CMD(1B)` | `FLAGS(1B: bit0=DRY_RUN)` | `CONF(1B)` | `LEAD_MS(2B LE)` | `CRC16_CCITT(2B LE)`。
- 编码器源码：[`Esp32BridgeCodec.kt`](android-app/app/src/main/java/com/tsl/fsd/visionlab/gateway/Esp32BridgeCodec.kt)。

---

## 7. 完整使用指南（手机端 + PC 工作台 + 数据集导入）

> 提示：App 顶部栏右上角常驻 **`? 帮助`** 按钮（[`HelpGuideContent.kt`](android-app/app/src/main/java/com/tsl/fsd/visionlab/ui/HelpGuideContent.kt)），行车/调试期间随时可点击查看完整说明。

### 7.1 手机端 5 步快速上手（无需电脑也可闭环）

1. **固定机位录制（底部「行车」页）**
   - 将手机固定在车内后视镜附近不挡视线处，授权相机、定位与蓝牙附近设备权限，选择 **`1x`** 倍率。
   - 点击 **「录制路线」** 驶过小区入口/地库并 **「停止录制」**（室内测试可直接打开 **「室内纯视觉调试模式」**）。
2. **多方向回放标注（底部「标注」页）**
   - 点选刚录制的会话或手机本地视频，拖动时间轴停在需提前提示的瞬间。
   - 选中来向（`南向北 / 北向南 / 东向西 / 西向东 / 进地库 / 出地库`），点选内置快捷词典（交通标志/地库/常见目标）填入备注，点击 **`标左转 / 标右转 / 标直行 / 标不提示`**。
3. **提取 OpenCV ORB 建库与绑定信标**
   - 保持开启「发布时自动抓取强信号 Wi-Fi/BLE 加入场景信标库」，点击 **`提取 ORB 关键帧并发布为本机路线`**。
   - 同一场景换不同来向重复录制发布时，会保存为独立来向包，**互不覆盖**。
4. **场景管理与信标库精调（底部「路线」页）**
   - 按场景查看已录入的多个来向，可单独启用/停用或删除；点击 **`管理场景信标库`** 可勾选或刷新周边 Wi-Fi/BLE 信标。
   - 可点击 **`一键运行 TC-01 ~ TC-06 核心状态机自检`** 验证安全规则。
5. **语音验证与开启外部互通（底部「设置」页）**
   - 在阶段一用 **`L / R / S / C / N`** 试听验证，确认行车与语音提醒准确后，打开 **「指令互通」** 并配置你的 HTTP Webhook / WebSocket 地址。

#### 7.1.1 实车高效打标黄金法则（确保高识别率与零误报）

> 本平台并非依靠「目标检测/语义分割认出某块牌子」来判断转向，而是依靠 **连续多帧路况画面的视觉相似度（ORB + XFeat + VPR）+ 状态机顺序推进** 来触发意图。因此，只需用你自己的实拍路段视频按以下 5 条规则打标，同一份数据集即可同时驱动 ORB、XFeat 与 VPR 三套引擎：

1. **标点选在「转弯前 2~3 秒」直行逼近段**：车辆正对前方闸机/门柱/路口、尚未大幅度打方向且画面清晰不糊时打点；避免标在已经急转弯的末尾瞬间。
2. **保证「至少 2~3 个顺序关键点」，间隔 ≤ 5 秒**：状态机要求正向连续推进（`0 → 1`）才会播报（防误报与防反向）。
   - **单弯短视频（最省事）**：直接点击 **「整段→左转 / 右转 / 直行」**，自动抽取 `25% 过渡 → 55% 过渡 → 78% 触发`；
   - **车内录制即打标**：录制视频时可直接点击 **`记:过渡 / 记:左转 / 记:右转 / 记:直行`**，录完自动带入时间点，无需再回看视频；
   - **手工打点**：在转弯前 4~5 秒先标一个 `+ 过渡地标`，再在转弯前 2~3 秒标 `+ 左转/右转`（相邻两点间隔保持在 `5s` 时序容错窗口内）。
3. **同机位 + 同镜头倍率**：录制与行车检测统一固定在后视镜附近机位，且统一使用 **`1x`** 倍率（`0.5x` 未经独立建库验证会被状态机静默拦截）。
4. **昼夜/暗光差异大的路口分开建库、并入同一场景**：为同一逻辑来向（如 `进地库`）分别录制「白天」与「地库弱光/夜间」两份数据集，全部加入到同一个场景下，系统自动无冲突接力，并在暗光时自动启用 XFeat + VPR 融合兜底。
5. **地库开关与纯视觉预验**：
   - 从地面入库会断 GPS 的数据集，打开 **「地库失锁允许视觉续接」**；
   - 从无 GPS 地下车位冷启动的场景，先在「设置」建信标分组并关联到场景；
   - 标完后先在「识别」页打开 **「纯视觉」** 对着视频或实景试跑，确认状态由 `未命中` 变为 `命中 ... [ORB/XFeat/VPR]` 并弹出方向提示后再上路。

### 7.2 独立 PC 标注工作台 + 手机扫码 / 局域网同步

适合录制了多段长视频、希望在电脑大屏快速打标后写入手机：

1. **电脑端启动工作台**。要回放目标框，从完整源码目录启动并加载本地推理依赖。
   ```bash
   uv run --python 3.12 --with onnxruntime --with pillow python tools/pc_studio/server.py
   ```
   只做标注和同步时，也可直接用 `python3 tools/pc_studio/server.py` 启动。
2. 电脑浏览器打开 [本机工作台](http://127.0.0.1:8765)。
   - 导入视频后可勾选「显示目标框」，切换道路目标 COCO 或中国交通标志 TT100K。工作台在本机抽帧推理，随播放和拖动更新类别、置信度和边框。
   - 导入与视频对应的预标注 JSON，点击清单里的标注跳转并查看方向和备注。也可用 **`A`**（左转）、**`D`**（右转）、**`W`**（直行）、**`S`**（不提示）、**`Space`**（播放或暂停）快速打标。
   - 「导入离线转写」可加载字幕和口令候选，生成方式见[开发交接](docs/HANDOFF.md#pc-离线转写)。
   - 点击 **「发布到局域网供手机扫码」**，页面右侧自动生成离线二维码（或点「导出本地 JSON」下载存盘）。
3. **手机端导入（App「标注」页）**：
   - 确保手机与电脑连接同一 Wi-Fi，点击 **`扫码导入 (PC)`** → **`扫 PC 二维码`**（或 **`自动发现局域网 PC`**），App 会自动校验是否同一局域网并下载导入候选列表；若使用文件传输也可点 **`文件导入`** 选取 `.json`。

直接打开 `tools/pc_studio/web/index.html` 可播放本地视频、审校标注和导出 JSON。目标识别及手机扫码通过本机工作台提供。

### 7.3 外部开源道路数据集转换 / YOLO 自动预标注

```bash
# 方式 A：将开源 YOLO/COCO 道路标注集一键转为 App 可导入 JSON（零依赖）
python3 tools/dataset_hub/import_dataset.py \
  --format yolo \
  --input datasets/samples/yolo_road_demo \
  --output datasets/samples/tsl_road_prelabels.json \
  --route-id home_east \
  --approach 南向北 \
  --road-only

# 方式 B：用 YOLO11n 对手机录制的视频自动抽帧预标注（需安装 tools/dataset_hub/requirements.txt）
pip install -r tools/dataset_hub/requirements.txt
python3 tools/dataset_hub/auto_prelabel.py \
  --video /path/to/video.mp4 \
  --output-dir ./prelabel_out \
  --route-id company_b2_east \
  --approach 进地库
```

---

## 8. 项目目录结构与核心模块索引

### 8.1 各文件夹职责一览表

| 文件夹 / 路径 | 核心职责与定位 | 主要技术栈 / 适用对象 |
| :--- | :--- | :--- |
| **[`android-app/`](android-app/app/build.gradle.kts)** | **Android 车用主客户端**（后视镜录制、多来向标注、OpenCV ORB 实时识别、Wi-Fi/BLE 信标扫描、语音/HUD 提示、HTTP/WS/ESP32 外部网关、扫码同步与 7 套 JVM 单元测试） | Kotlin + Jetpack Compose + CameraX + OpenCV 4.9 + ZXing |
| **[`vision-core/`](vision-core/CMakeLists.txt)** | **跨平台 C++17 视觉导航内核**（封装地理围栏、正反来向序列状态机与地库失锁继承规则，独立于 Android UI，含 CTest 单元测试，供桌面评测与未来 NDK/Linux/边缘板复用） | C++17 + CMake + CTest |
| **[`tools/pc_studio/`](tools/pc_studio/server.py)** | **独立 PC 端视频标注与局域网同步工作台**（浏览器大屏播放视频、快捷键打标、生成离线二维码、UDP 局域网广播发现与 HTTP 扫码下载） | 纯 Python 3 标准库 + HTML/JS |
| **[`tools/dataset_hub/`](tools/dataset_hub/README.md)** | **开源道路数据集导入与自动预标注工具链**（支持将 YOLO/COCO 标注转为 App JSON，或用 YOLO11n 对录屏视频自动抽帧预打标） | Python 3 + Ultralytics YOLO11n（可选） |
| **[`datasets/`](datasets/catalog/coco_road_classes.json)** | **类别映射词典与示例数据**（`catalog/` 存放 COCO 80 类及 TT100K 中国交通标志映射；`samples/` 存放示例 YOLO 数据集与可直接导入手机的 `tsl_road_prelabels.json`） | JSON + YOLO 标注格式 |
| **[`protocol/`](protocol/command-schema.json)** | **跨端标准化通信协议规范**（定义 HTTP/WS/MQTT 标准指令 JSON Schema，含 `L/R/S/C/N` 短码，以及 Phase 2 ESP32-CAN 13 字节二进制帧与安全锁） | JSON Schema + Markdown 协议规范 |
| **[`docs/`](docs/architecture.md)** | **架构设计、验收标准与离线研究原型**（包含详细分层架构图、状态机、路测与独立盲测清单，以及原始离线 HTML 交互原型） | Markdown + 离线 HTML 原型 |
| **[`scripts/`](scripts/build_all.sh)** | **一键全平台编译与发布打包脚本**（串联测试 `vision-core`、编译 Android APK、打包带跨平台启动脚本的 PC 便携版到 `dist/`） | Bash + CMake + Gradle |

### 8.2 完整仓库目录树

```text
Tsl-FSD-VisionLab/
├── README.md                                       # 项目全景文档、架构、选型与使用指南（本文档）
├── scripts/
│   └── build_all.sh                                # 一键编译 vision-core + Android APK + PC 便携版脚本
├── docs/
│   ├── research/tesla-fsd-vision-navigate.html     # 初始离线交互原型与硬件/开源调研
│   ├── architecture.md                             # 系统分层架构、数据契约与状态机设计
│   └── acceptance-criteria.md                      # 路测采集规范与独立盲测验收清单
├── protocol/
│   ├── command-schema.json                         # 外部转向指令 JSON Schema (Draft 2020-12)
│   └── esp32-bridge-frame.md                       # ESP32 串口/BLE 13 字节二进制帧与安全规范
├── vision-core/                                    # 跨平台 C++17 核心（含 CTest 单元测试）
│   ├── CMakeLists.txt
│   ├── include/vision_navigator.hpp
│   ├── src/vision_navigator.cpp
│   └── tests/vision_navigator_test.cpp
├── android-app/                                    # Android 客户端 (Kotlin + Jetpack Compose + CameraX)
│   └── app/src/
│       ├── main/java/com/tsl/fsd/visionlab/
│       │   ├── MainActivity.kt                     # 顶部帮助入口 + 4 Tab 主框架
│       │   ├── AppContainer.kt                     # 状态编排、多来向匹配、边沿激活语音提醒
│       │   ├── engine/OrbFeatureEngine.kt          # OpenCV 4.9 ORB(500) + KNN + RANSAC Homography
│       │   ├── engine/VisionStateMachine.kt        # P0~P4 状态机与 TC-01~TC-06 自检引擎
│       │   ├── sensor/IndoorBeaconScanner.kt       # Wi-Fi MAC / BLE 扫描与加权评分引擎
│       │   ├── sensor/LocationTracker.kt           # 系统 LocationManager GPS 追踪
│       │   ├── recorder/RoutePackStore.kt          # 视频抽帧 ORB 建库与场景信标库持久化
│       │   ├── recorder/SessionRecorder.kt         # Session Bundle 录制与候选 JSON 导出
│       │   ├── gateway/CommandDispatcher.kt        # 两阶段网关 + TTS + Webhook + WebSocket
│       │   ├── gateway/Esp32BridgeCodec.kt         # ESP32 13 字节帧 + CRC16-CCITT 编码器
│       │   ├── gateway/PcLanSyncClient.kt          # UDP 局域网发现、同网段校验与拉取客户端
│       │   ├── model/VisionModels.kt               # 指令模型与 JSON Schema 序列化/解析
│       │   ├── model/TrafficLabelCatalog.kt        # 内置道路交通/地库/常见物品快捷词典
│       │   └── ui/                                 # Drive / Annotate / Gateway / Routes / Help / QrScanner
│       └── test/java/com/tsl/fsd/visionlab/        # 7 个 JVM 单元测试套件
├── datasets/
│   ├── catalog/                                    # COCO 80 类 & TT100K 中国交通标志映射词典
│   └── samples/                                    # 示例 YOLO 道路数据集与导出预标注 JSON
└── tools/
    ├── dataset_hub/                                # YOLO/COCO 数据集转换与 YOLO11n 自动预标注
    └── pc_studio/                                  # 独立 PC 视频标注工作台 + 离线二维码 + UDP发现服务
```

---

## 9. 本地构建、测试与真机部署

1. **一键全平台编译打包（同时产出 C++ 测试、Android APK 与 PC 便携包）**：
   ```bash
   ./scripts/build_all.sh v0.6.0
   # 产物位于 dist/ 目录：
   # - dist/Tsl-FSD-VisionLab-Android-v0.6.0-debug.apk
   # - dist/Tsl-FSD-VisionLab-PC-Studio-v0.6.0.zip
   ```
2. **体验离线研究原型**：直接在浏览器打开 [`docs/research/tesla-fsd-vision-navigate.html`](docs/research/tesla-fsd-vision-navigate.html)。
2. **编译并测试跨平台 C++17 核心（`vision-core/`）**：
   ```bash
   cmake -S vision-core -B vision-core/build
   cmake --build vision-core/build
   ctest --test-dir vision-core/build --output-on-failure
   ```
3. **运行 Android 单元测试、编译 Debug APK 并 ADB 安装到真机**（需 JDK 17）：
   ```bash
   cd android-app
   JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home ./gradlew testDebugUnitTest assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   adb shell am start -n com.tsl.fsd.visionlab/.MainActivity
   ```
4. **启动独立 PC 端视频标注工作台**：
   ```bash
   python3 tools/pc_studio/server.py
   ```
5. **校验协议 Schema 合法性**：
   ```bash
   python3 -m json.tool protocol/command-schema.json > /dev/null
   ```

---

## 10. 开发里程碑与验收标准

> **继续开发前**：先读 [开发交接（M0–M4 与下一步验收）](docs/HANDOFF.md)，再对照当前分支的新提交。

- [x] **M0 · 项目调研与规划**：视觉路线记忆原型、开源工具链选型、外部指令协议与硬件演进规划
- [x] **M1 · 录制与多源标注闭环**：CameraX 固定倍率（`1x`/`0.5x`）录制 Session Bundle；手机端多方向打标 + 快捷词典；独立 PC 标注工作台 + 局域网发现/扫码下载/文件导入；YOLO/COCO 数据集导入与自动预标注
- [x] **M2 · OpenCV CLAHE+ORB 端侧识别引擎与时序/多光线闭环**：接入 OpenCV 4.9.0（`arm64-v8a`）`CLAHE(2.5)` 昼夜局部均衡 + ORB+RANSAC；支持同场景多来向 × 多光线（`白天/夜间/地库暗光/雨夜`）独立建库与无冲突接力、5s/4帧滑动时间窗口遮挡容错；实现 **GPS 围栏 + 场景级 Wi-Fi/BLE 加权信标围栏 + 地库失锁继承 + 纯视觉模式** 四层激活
- [x] **M3 · 语音/HUD 提示与外部指令网关**：实现本地 TTS（`L/R/S/C/N` 语音验证 + 4 项激活语音提醒开关）、大箭头 HUD、两阶段外发总开关、HTTP Webhook / WebSocket、ESP32 13 字节帧编码与 App 内常驻帮助说明
- [ ] **M4 · 实车独立盲测验收**：按 [`docs/acceptance-criteria.md`](docs/acceptance-criteria.md) 在固定机位采集白天、夜晚、反向、陌生地库相似柱号、进库失锁等独立盲测视频，统计误报率、漏报率、提醒提前量与端侧单帧延迟
- [x] **M5 · 深度学习升级（端侧 ONNX + 暗光训练导出工具链已落地）**：Android 端接入 `ONNX Runtime Mobile (NNAPI/CPU)`，内置预置 [`xfeat_m5.onnx`](android-app/app/src/main/assets/models/xfeat_m5.onnx) 与 [`vpr_mobilenetv3_gem.onnx`](android-app/app/src/main/assets/models/vpr_mobilenetv3_gem.onnx)，实现自适应暗光 Gamma+CLAHE 增强、`ORB + XFeat/VPR/YOLO11n` 三模式融合及 `.onnx` 热导入；PC 端落地 [`tools/dl_studio/`](tools/dl_studio/README.md)（导出/暗光对比微调/CVAT 导出）与 [`tools/replay_eval/`](tools/replay_eval/README.md)（盲测回归评测）；ESP32-CAN 台架与 ESP32-P4/RV1106 硬件移植继续按 Gate 3/4 推进
