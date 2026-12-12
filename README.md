# Tsl-FSD-VisionLab · 1.0 DEV

Android 端为固定路线提供画面和语音提示。支持手持录制、手机标定和 PC 辅助标注。目前处于验证阶段，未接入车辆控制，驾驶时请勿操作手机。

## 试用

1. 在「设置」确认识别镜头和策略。默认均衡，设备没有可用超广角时用主摄。录制与识别保持相同镜头和安装位置。
2. 打开「路线」，选择场景并录制新路线。先标一个地标，再标方向提示。支持 0.25×、0.5×、0.8×、1× 播放，也可暂停后微调。
3. 同一路线从不同方向进入时，点该路线的「补录视角」。旧录像可在样本库中标注，先选场景，再选已有路线。新样本默认待验证，核对后按视角启用。
4. 在场景设置中核对围栏和策略，返回「识别」。环境或方向有冲突时保持静默。用独立录像验证，避免用建库录像自测识别率。

## 本地运行

Android 使用 JDK 17 和 Android SDK。在 android-app 下执行 `./gradlew testDebugUnitTest assembleDebug lintDebug`。调试包为 VisionLab DEV，独立于已安装的原版，数据不会自动迁移。

PC 端运行 `python tools/pc_studio/server.py`，在本机打开 [工作台](http://127.0.0.1:8765)。原始录像、语音和位置数据仅在可信设备上处理，不提交到仓库。

[架构](docs/architecture.md) · [回放评测](tools/replay_eval/README.md) · [验收清单](docs/acceptance-criteria.md) · [开发交接](docs/HANDOFF.md)
