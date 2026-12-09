# M5 暗光深度学习工具链 (`tools/dl_studio/`)

面向 **暗光地下车库、雨夜、强逆光** 场景，提供从「视频标注导出 → 暗光对比微调 → ONNX 端侧导出 → 独立盲测回归」的完整工具链，模型可直接热导入 Android 手机端运行（`ONNX Runtime Mobile + NNAPI/CPU`）。

---

## 1. 一键导出端侧 ONNX 模型（XFeat + 暗光 VPR + YOLO11n）

```bash
pip install -r tools/dl_studio/requirements.txt

# 导出 XFeat (64D 局部特征) 与 MobileNetV3-GeM VPR (256D 全局特征) 到 Android assets
python3 tools/dl_studio/export_onnx_models.py \
  --target all \
  --out-dir android-app/app/src/main/assets/models

# 可选：导出自定义训练的车库柱号 / TT100K 标志 YOLO11n ONNX 模型
python3 tools/dl_studio/export_onnx_models.py \
  --target yolo \
  --yolo-weights path/to/best.pt \
  --out-dir ./exported_models
```

## 2. 使用实车路测视频微调暗光 VPR（Day-Night 对比学习）

利用手机端录制的 `video.mp4`，自动合成暗光 Gamma 压缩 + 传感器噪点 + 运动模糊正样本对，使用 InfoNCE 对比损失微调 VPR 嵌入头并导出 `.onnx`：

```bash
python3 tools/dl_studio/train_vpr_lowlight.py \
  --input /path/to/day_and_garage_videos \
  --epochs 10 \
  --onnx-out ./vpr_lowlight_finetuned.onnx
```

导出后的 `.onnx` 可在手机 App **「设置 → M5 暗光深度学习引擎」** 直接点击导入替换（无需重新编译 APK）。

## 3. 导出至 CVAT / Label Studio 精修目标框

```bash
python3 tools/dl_studio/export_cvat.py \
  --video /path/to/video.mp4 \
  --labels /path/to/labels.candidate.json \
  --output-dir ./cvat_bundle
```
