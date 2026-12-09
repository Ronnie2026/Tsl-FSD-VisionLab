# M4/M5 独立盲测离线回归评测 (`tools/replay_eval/`)

用于按 [acceptance-criteria.md](../../docs/acceptance-criteria.md) 对比评测 **ORB 基线**、**暗光自适应增强 + ORB**、**ONNX VPR/XFeat 混合引擎** 在独立盲测视频上的误报率 (FP)、漏报率 (FN) 与 P95 单帧延迟。

```bash
python3 tools/replay_eval/replay_eval.py \
  --gallery-video /path/to/day_train.mp4 \
  --gallery-labels /path/to/labels.json \
  --blind-video /path/to/night_garage_blind.mp4 \
  --expect-positive \
  --vpr-onnx android-app/app/src/main/assets/models/vpr_mobilenetv3_gem.onnx \
  --xfeat-onnx android-app/app/src/main/assets/models/xfeat_m5.onnx \
  --modes orb orb_lowlight vpr_onnx xfeat_onnx hybrid
```
