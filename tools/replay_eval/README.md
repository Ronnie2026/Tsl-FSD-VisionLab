# DEV 多视角离线回放

安装 numpy、opencv-python-headless 后在本目录运行 `python project.py project.json --mode orb`。也支持 orb_lowlight。路径相对项目文件。每个项目只评估一个场景的一条路线，示例使用两个建库视角和两段独立录像。

```json
{
  "version": 1, "scene": "garage", "route": "entry",
  "views": [
    {"video": "east.mp4", "labels": "east.json"},
    {"video": "west.mp4", "labels": "west.json"}
  ],
  "cases": [
    {"video": "another-entry.mp4", "positive": true},
    {"video": "other-road.mp4", "positive": false}
  ]
}
```

每条标注需包含对应原视频的 video_fingerprint 和 videoSeconds。请使用同一镜头配置。重复文件会被拒绝，但裁剪、转码或镜像无法凭指纹判定同源。正例至少命中两帧，负例任一帧命中即失败。输出 JSON 包含各视频 P50、P95、命中帧数与汇总。退出码 0 表示通过，1 表示指标未过，2 表示输入错误。此工具仅筛查视觉匹配，未复现手机的方向时序、定位及信标门控，不能代替 M4。

---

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
