# VisionLab 1.0 DEV 架构

Android 维持识别、场景、设置三个入口。MainActivity 管理导航与前后台状态，AppContainer 负责相机、传感器、推理和 UI 状态的协调。DEV 使用独立包名，原版不会自动迁移。仅启用语音及画面提示。

## 数据和标定

- 场景管理围栏、启用状态、可选的识别策略以及样本引用。ScenePlan 按场景内的引用顺序分组展示，移除一条方案只解除当前场景内该线路全部视角的关联。场景围栏优先，清除后回退至各录像自带的范围。路线由场景 ID 与 routeGroupId 确定，显示名不参与匹配。每个视角独立保存 packId、来向、录像、镜头、标注、关键帧和启用状态。无分组的旧包各自成组，不按名称猜测关联。
- DatasetCapture 记录相机配置及同步信号。CameraCalibration 核对机型、逻辑和指定的物理 ID、档位、变焦值。物理 ID 为空时设备仍可自行选择传感器。旧样本只能按已有信息筛选。
- RouteReview 同时支持本机和外部视频。帧步进按标称帧率计算，播放器定位到最近帧，变帧率视频不保证逐帧精度。PC 工作台、Android VideoIdentity、回放工具按顺序对每 4 MiB 数据做 SHA-256，再对拼接的二进制摘要做 SHA-256，编码为 vl1 加冒号与小写十六进制。旧无指纹标注需人工核对。
- CalibrationPlan 排序并补充过渡帧。CalibrationBuilder 解码、提取特征并校验所有点，RoutePackStore 用临时文件原子替换单个 JSON。样本与场景文件分别写入，异常中断时可从样本库检查未关联样本。

## 识别

1. RecognitionSession 按场景、镜头和启用状态筛选，结合 GPS 与室内信标缩小候选集合。无候选时采样间隔 800 ms。
2. 场景策略覆盖默认策略。正常时节能、均衡和增强的目标间隔分别为 330、180 和 130 ms，多场景采用最短间隔，各样本按自己的模式评分。InferenceBudget 在 Android 10 及以上读取系统温控等级，中度起停用目标检测并降至 400 ms，严重时限为 ORB 与 650 ms。实际耗时可能更长。
3. HybridVisualEngine 提取共享帧特征。RouteSelection 每个场景只取最高分，接近的跨场景、矛盾方向或触发类型冲突保持静默。同场景兼容线路或视角相差不超过 0.03 时优先保持当前视角。
4. VisionStateMachine 按样本跟踪前进序列，静止帧、跨视角索引不能凑成连续命中。RecognitionSession 在路线内按转向序号和方向去重，候选消失 15 秒后清空。不同视角若有缺失或次序不同的转向点，仍需人工核对。
5. 暂停、镜头变化及后台切换使旧推理结果失效。调试显示与模型开关独立。

---

# 历史设计与研究方向

以下保留早期方案供查阅。涉及外部输出、硬件迁移及训练的内容不代表 DEV 已启用或通过验收。

## 1. 分层总体架构

系统坚持 **「端侧采集与输出壳」与「跨平台视觉判定内核」解耦**：

- **Android 壳层（`android-app/`）**：Kotlin + Jetpack Compose，负责 CameraX 双用例采集、定位与 IMU 传感器同步、本地录制回放标注 UI、TTS/HUD 提示以及插件化外部指令网关（`CommandDispatcher`）。
- **跨平台核心（`vision-core/`）**：纯 C++17 编写（无 Android API 强依赖），通过 JNI 暴露给 Android，同时可直接编译为桌面 C++ 命令行或 Python 绑定的离线盲测引擎，保证未来迁移到 **ESP32-P4 / RV1106 / RK3568** 时，路线数据与判定规则 **100% 复用**。
- **外部与车端执行层（`protocol/` & `firmware/`）**：遵循 [`command-schema.json`](../protocol/command-schema.json) 与 [`esp32-bridge-frame.md`](../protocol/esp32-bridge-frame.md)，所有危险操作默认由 `dry_run = true` 拦截，车端安全由 ESP32 固件独立兜底。

---

## 2. Android 客户端模块划分

| 模块包 | 核心职责 | 关键技术栈 |
| :--- | :--- | :--- |
| `camera` | 固定机位双倍率隔离采集（`1x` / `0.5x`），禁止自动切换变焦；输出 `VideoCapture` 录片流与 `ImageAnalysis` 抽帧缓冲 | CameraX (`YUV_420_888` 直传 JNI，零额外 JPEG 编解码开销) |
| `sensor` | 记录带单调时钟（`elapsedRealtimeNanos`）的 GPS 经纬度/精度/航向角与 IMU 陀螺仪/加速度计数据 | FusedLocationProvider + SensorManager |
| `recorder` | 管理录制会话目录（Session Bundle）、异常短片留存与停车后本地视频时间轴打标 | MediaStore / App 私有外部存储 + JSON 序列化 |
| `route` | 路线包版本管理（区分 `candidate` 候选集与 `verified` 已验集），支持一键回退历史版本 | Room / 本地版本化目录 |
| `engine` | JNI 封装层，将灰度/RGB 帧、镜头倍率、GPS 状态送入 `vision-core`，异步回收判定结果 | Android NDK + JNI + 独立单线程推理队列（背压丢旧帧） |
| `dispatcher` | 标准化指令输出网关（`CommandDispatcher`），管理序号 `seq` 递增、限流与多路 `CommandSink` 异步分发 | Kotlin Coroutines + OkHttp / WebSocket / BLE / USB-OTG |
| `ui` | 录制/标注工作台、行车 HUD（仅作只读大箭头 + 状态灯）、TTS 语音播报与外部接口配置页 | Jetpack Compose + Android `TextToSpeech` |

### 2.1 `CommandDispatcher` 插件化输出通道

所有外部输出共享同一份 `NavigationCommandEvent`（详见 [`command-schema.json`](../protocol/command-schema.json)），严禁网络 IO 阻塞视觉线程：

1. **`LocalVoiceHudSink`**（默认启用）：触发低延迟中文 TTS（如「左转」「右转」「直行」）与 HUD 方向提示；仅当状态机输出非 `NONE` 时触发，带同路口防重复播报冷却。
2. **`HttpWebhookSink`**：异步 `POST` JSON 到用户配置的外部 REST 接口（超时 `<= 800 ms`，失败仅记录审计日志，不影响识别循环）。
3. **`WebSocketSink` / `MqttSink`**：维持低延迟长连接，供车机大屏、远程调试台或车载网关实时订阅状态流与转向指令。
4. **`Esp32BridgeSink`（Phase 2）**：将事件编码为 13 字节二进制帧，通过 USB-CDC 串口或 BLE GATT 发送至 ESP32-CAN 桥接板，并负责 1 Hz 心跳保活与 `ACK` 状态回显。

---

## 3. 录制 Session Bundle 与标注 JSON 规范

### 3.1 Session Bundle 目录结构

在「路线」选择场景并点「录制路线」，每次录像会创建一份采集包。回看打标并保存后，路线样本自动加入该场景。可在「路线 → 路线样本库 → 已录采集包」重新打开或导出。ZIP 包与 App 私有目录使用同一结构：

```text
20261211_091530_dataset_<id>/
├── manifest.json
├── video.mp4
└── telemetry.jsonl
```

- `video.mp4` 保持 CameraX 原始输出，录像使用横屏，开启「高级 → 录制原声」时包含相机写入的音轨。目标框只叠加在预览或标注画面上。
- 新录制的 `manifest.json` 增加 `capture_lens`（`1x` 或 `0.5x`）。相机绑定和变焦请求成功后才启用分析或录制。保存样本优先读取采集镜头。NX888J 检测不到超广角时，本机旧版采集包若缺少此字段，按 1× 加载，不在加载时改写文件。外部视频和显式镜头记录不使用这一兼容规则。
- 新采集包和路线 JSON 同时保存 `camera_calibration`。识别前逐项比对镜头档位、机型、CameraX 绑定的逻辑相机 ID、显式指定的物理相机 ID 和变焦倍率（千分之一为单位）。物理 ID 为 null 表示由系统选镜，无法保证厂商内部不切换传感器。旧路线没有配置时按倍率筛选。没有镜头记录的外部视频在保存前由用户指定倍率。
- `telemetry.jsonl` 的每一行包含 `kind`、`elapsed_ns` 和该数据流字段。惯性数据按设备轴输出，三轴加速度为 m/s²，角速度为 rad/s，地磁为 µT，气压为 hPa。姿态优先用旋转向量，输出横滚、俯仰和方位角。降级到加速度估算时记录方法与两个角度。惯性和姿态目标为 50 Hz，地磁 10 Hz，气压 5 Hz，实际频率取决于设备。
- 定位保留 Android 的提供方、经纬度及可用的精度、海拔、速度和航向。禁用、未授权、没有近期 GPS 定位和设备缺少传感器使用 `status` 行表达。Wi-Fi 与 BLE 默认开启，GPS 由录制高级选项选择。无线观测保存时间和 RSSI，Wi-Fi 还记录频道频率。同次安装中，同一无线类型的稳定地址跨趟使用同一个匿名标识。新包以 `signal_id_scheme=install_hmac_sha256_v1` 标识，密钥留在 App 的免备份私有目录。旧包的逐趟标识、重新安装后的标识、使用随机地址的设备无法按标识直接关联。原始地址和 SSID 不写入采集包。 标注页从采集包按视频秒数显示 GPS 和无线参考。用户移除的信号写入路线排除列表，保留的信号写入对应路线的识别参考。旧版手动分组仅供既有路线兼容读取。
- `manifest.json` 的 `video_zero_elapsed_ns` 将单调时钟映射至视频第 0 秒。各条记录的 `video_seconds = (elapsed_ns - video_zero_elapsed_ns) / 1e9`。对齐优先用 CameraX 录制统计回调的单调时间减已录时长，取较小的偏移以减少回调延迟影响。极短录像可退回录制开始回调。采集包记录所用方法、锚点数量与估计值跨度，并标明是近似对齐。跨度用于诊断回调波动，实际对齐误差由真机测量。不同数据流按到达顺序写入，读取端按需要对各流排序。

PC 可直接读取 ZIP 或解压目录，按视频秒数查询：

```bash
python3 tools/pc_studio/capture_timeline.py capture.zip --from 3 --to 4 --kind attitude --kind location
```

人工校准时，在停车状态记录同一个可见的轻碰动作，例如拍击手机支架，让画面变化和加速度尖峰来自同一次接触。先在视频中定位动作帧，再用上面的命令找加速度行的 `elapsed_ns`。在解压副本上执行以下命令，替换为实测值。

```bash
python3 tools/pc_studio/capture_timeline.py extracted_capture --sync-video 2.40 --sync-elapsed-ns 123456789000
```

命令将有效视频零点、原始估算和本次偏差写入解压副本的 `manifest.json`。后续查询使用校准后的零点。人工单锚点校准保留 `alignment_approximate=true`，用另一个独立同步动作测量剩余误差。

旧版 `sessions/` 目录、旧视频和候选标注继续走各自已有的读取入口。

### 3.2 停车回放标注 JSON 格式（兼容原型）

直接兼容研究原型 [`tesla-fsd-vision-navigate.html`](research/tesla-fsd-vision-navigate.html) 导出的 `vision-navigate-labels.json` 结构，并扩展路线发布所需的版本与时间窗口字段：

```json
[
  {
    "version": 1,
    "session_id": "20261209_183012_company_b2_east_1x",
    "route_id": "company_b2_east",
    "scenario": "garage",
    "lens": "1x",
    "approach": "south_to_north",
    "videoSeconds": 18.45,
    "replayStep": null,
    "direction": "左转",
    "command": "LEFT_TURN",
    "lead_time_ms": 2500,
    "landmark_note": "B2东入口闸机后A12柱",
    "state": "candidate"
  }
]
```

### 3.3 候选与发布分离原则
- 行驶中人工点击「纠错 / 漏报 / 时机偏晚」或停车后新打的标签，**状态一律为 `candidate`**，绝对不直接覆盖当前行驶正在使用的路线库。
- 必须先用未参与打标的独立盲测视频运行回放评测，确认零误报且提前量合格后，才将整套路线关键帧与规则打包发布为 `vX.Y-verified`；历史 `verified` 目录保留，随时支持一键回退。

---

## 4. `vision-core`（C++17）核心接口与状态机

### 4.1 跨平台 C++ 核心接口草案

`vision-core` 对外只暴露最小稳定 C/C++ 接口，屏蔽平台相机框架差异：

```cpp
namespace tsl::vision {

enum class LensType { kUnknown, k1x, k0_5x };
enum class CommandType { kNone, kLeftTurn, kRightTurn, kStraight, kCancel };
enum class GeoState { kOutOfFence, kInFence, kGarageInherited, kGpsLostUnverified };

struct FrameInput {
    int64_t timestamp_ms;
    int width;
    int height;
    const uint8_t* gray_data;   // 灰度图指针（或 Y 平面）
    int stride;
    LensType lens;
    bool lens_verified;         // 当前镜头倍率是否有已验路线样本
    bool gps_valid;
    double lat;
    double lon;
    float gps_accuracy_m;
};

struct DecisionOutput {
    CommandType command;
    GeoState geo_state;
    float confidence;           // 0.0 ~ 1.0
    int matched_frames;
    int lead_time_ms;
    std::string route_id;
    std::string route_version;
    std::string approach;
    std::string landmark_id;
    std::string suppress_reason; // 非 NONE 时为空；静默时记录拦截原因供日志审计
};

class VisionNavigator {
public:
    bool LoadVerifiedRoutePack(const std::string& pack_dir);
    DecisionOutput ProcessFrame(const FrameInput& frame);
    void ResetSession();
};

} // namespace tsl::vision
```

### 4.2 多级匹配流水线（Phase 1 主线）

1. **前置闸门（Pre-Gate）**：检查 `lens_verified == true` 与地理状态；若镜头未验证或在围栏外且无已继承地库上下文，**直接返回 `kNone`（静默）**，跳过后续视觉计算以省电降延迟。
2. **地理先筛（Geo Fence Filter）**：地面有有效 GPS 时，仅激活当前位置所落入围栏关联的候选路线与对应来向模板库。
3. **特征提取与几何校验（ORB + Homography）**：提取当前帧降采样图像（如 `640x360` 灰度）的 ORB 特征点，与候选路线当前期望窗口内的关键帧进行 KNN + Ratio Test 匹配，再通过 RANSAC Homography 内点率过滤误匹配（若贴有兜底 AprilTag，则优先校验 Tag ID 与尺度一致性）。
4. **序列一致性窗口确认（OpenSeqSLAM2 思想）**：单帧高分不允许直接触发！要求在滑动时间窗口内 **连续 $N$ 帧（例如 $N \ge 4 \sim 6$ 帧）单调递增命中同一路线的顺序地标序列**（如 `入口 -> 闸机 -> 坡道 -> B2_A12`）。若命中序列呈逆序（如 `东门 -> 入口`），判定为**来向不匹配**，立即拦截。
5. **地库 GPS 失锁继承机制**：当且仅当在地面围栏内**已经完成入口视觉确认**，随后 GPS 信号丢失（进入坡道/地库）时，状态机切入 `kGarageInherited`，保留该已验证路线并在设定超时窗口内（如 90 秒）继续依靠连续地标匹配触发入库提示；若在地库未知点直接冷启动且无入口确认历史，状态为 `kGpsLostUnverified`，强制静默。

### 4.3 核心状态机流转图

```mermaid
stateDiagram-v2
    [*] --> IDLE_SILENT : 启动 / 围栏外 / 镜头未验

    IDLE_SILENT --> SEARCHING_CANDIDATE : 进入授权GPS围栏 && 镜头已验
    IDLE_SILENT --> IDLE_SILENT : 地库冷启动(GPS不可用且无入口历史) -> 静默

    SEARCHING_CANDIDATE --> IDLE_SILENT : 离开围栏 / 切换未验镜头
    SEARCHING_CANDIDATE --> IDLE_SILENT : 检测到地标反序(来向不匹配) -> 静默
    SEARCHING_CANDIDATE --> ROUTE_CONFIRMED : 连续N帧正向命中入口序列

    ROUTE_CONFIRMED --> GARAGE_INHERITED : 进库GPS失锁(继承当前已验路线)
    ROUTE_CONFIRMED --> TRIGGER_ALLOWED : 到达标注提前量窗口 && 无多路冲突
    GARAGE_INHERITED --> TRIGGER_ALLOWED : 连续地标续接命中提示点
    GARAGE_INHERITED --> IDLE_SILENT : 视觉失锁超时 / 多路置信冲突 -> 静默

    TRIGGER_ALLOWED --> COOLDOWN_SILENT : 输出指令(TTS/HUD/Webhook/ESP32)
    COOLDOWN_SILENT --> SEARCHING_CANDIDATE : 冷却结束(8~15s) / 离开当前路口
```

---

## 5. 开源「录制 → 标注 → 训练 → 端侧部署」闭环

当 Phase 1 的免训练 ORB 方案在暗光地库、雨夜或强逆光下出现漏报时，按以下流水线平滑升级模型能力，无需推翻状态机与接口契约：

| 环节 | 工具 / 开源项目 | 输入与产出 | 说明 |
| :--- | :--- | :--- | :--- |
| **1. 采集与初标** | Android App (`recorder`) | `video.mp4` + `telemetry.jsonl` + `labels.candidate.json` | 实车固定机位录制，停车后完成基础时序打标 |
| **2. 深度帧标注** | **CVAT** / **Label Studio** (`tools/export_cvat/`) | 地标 Bounding Box、入口起止区间、困难工况标签 | PC 端对漏报/暗光片段补充框选柱号、闸机、灯牌 |
| **3. 全局 VPR 训练** | **OpenVPRLab** (`EigenPlaces` / `MixVPR` / `MegaLoc`) | 紧凑全局描述子模型（`.onnx` / `.tflite` / `.rknn`） | 用于跨昼夜候选帧粗检索，替代纯手工阈值 |
| **4. 轻量局部匹配** | **XFeat** (`XFeat-ONNX`) | 固定分辨率特征提取 `.onnx`（64 维描述子） | Android 端用 ONNX Runtime Mobile + NNAPI 替代 ORB |
| **5. 特定地标检测** | **Ultralytics YOLO** + **esp-detection** | `.tflite` / `.rknn` / `.espdl` (INT8) | 专门识别固定车库编号、特定指示牌或 AprilTag 兜底 |
| **6. 盲测回归** | `tools/replay_eval/` | 误报、漏报、提前量、延迟报表 | 任何模型更新必须在独立盲测集跑赢旧版才允许上车 |

---

## 6. 跨平台硬件迁移边界

| 组件 / 资产 | Android (Phase 1) | Android + ESP32-CAN (Phase 2) | ESP32-P4 (Phase 2 评估) | RV1106 / RK3568 / 开源行车记录仪 (Phase 3) |
| :--- | :--- | :--- | :--- | :--- |
| **路线包与盲测视频** | 原生生成 | **100% 复用** | **100% 复用** | **100% 复用** |
| **地理围栏与序列状态机** | `vision-core` (C++17/JNI) | `vision-core` (C++17/JNI) | 复用核心状态机规则（裁剪重特征） | **100% 复用**（Linux C++ / Android JNI） |
| **特征/视觉推理后端** | OpenCV ORB / ONNX Runtime (NNAPI) | 同 Phase 1 | **ESP-DL (.espdl) + ESP-VISION** (YOLO INT8 / AprilTag) | **RKNN** (`librknn_api`) / OpenCV |
| **外部指令输出** | TTS / HUD / Webhook / WS | 新增 USB-CDC / BLE 13B 帧 | UART / USB / BLE 13B 帧对接 CAN 桥 | 同 Phase 2 + 本地继电器/串口记录仪框架（参考 Pi-Videoreg） |
