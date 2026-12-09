#!/usr/bin/env python3
"""使用 Ultralytics YOLO 对手机录屏视频自动抽帧检测并生成预标注 JSON 与 YOLO 标签文件。"""

import argparse
import json
from pathlib import Path
from typing import List

from import_dataset import COMMAND_TO_ZH, load_catalogs, resolve_label_meta


def main() -> None:
    parser = argparse.ArgumentParser(description="对路测视频自动抽帧预标注，减轻人工逐帧打标负担")
    parser.add_argument("--video", required=True, help="手机录制的 video.mp4 路径")
    parser.add_argument("--output-dir", required=True, help="预标注导出目录（生成 prelabels.json 与 yolo_labels/）")
    parser.add_argument("--model", default="yolo11n.pt", help="YOLO 权重（默认 yolo11n.pt，也可传自定义 TT100K/地库权重）")
    parser.add_argument("--interval-sec", type=float, default=1.0, help="抽帧间隔（秒），默认每 1.0 秒 1 帧")
    parser.add_argument("--conf", type=float, default=0.35, help="检测置信度阈值")
    parser.add_argument("--route-id", default="home_east", help="目标场景路线 ID")
    parser.add_argument("--approach", default="南向北", help="目标来向")
    parser.add_argument("--lens", default="1x", choices=["1x", "0.5x"], help="镜头倍率")
    args = parser.parse_args()

    try:
        import cv2  # type: ignore
        from ultralytics import YOLO  # type: ignore
    except ImportError as exc:
        raise SystemExit(
            f"缺少依赖 ({exc})。请先执行: pip install -r tools/dataset_hub/requirements.txt"
        ) from exc

    repo_root = Path(__file__).resolve().parents[2]
    coco_map, tt100k_map = load_catalogs(repo_root)

    video_path = Path(args.video).resolve()
    out_dir = Path(args.output_dir).resolve()
    yolo_labels_dir = out_dir / "yolo_labels"
    yolo_labels_dir.mkdir(parents=True, exist_ok=True)

    model = YOLO(args.model)
    cap = cv2.VideoCapture(str(video_path))
    if not cap.isOpened():
        raise SystemExit(f"无法打开视频: {video_path}")

    fps = cap.get(cv2.CAP_PROP_FPS) or 30.0
    step_frames = max(1, int(round(fps * args.interval_sec)))
    entries: List[dict] = []
    frame_idx = 0

    try:
        while True:
            ok, frame = cap.read()
            if not ok:
                break
            if frame_idx % step_frames != 0:
                frame_idx += 1
                continue

            sec = round(frame_idx / fps, 2)
            results = model.predict(frame, conf=args.conf, verbose=False)
            r0 = results[0]

            yolo_lines: List[str] = []
            notes: List[str] = []
            chosen_cmd = "NONE"

            if r0.boxes is not None and len(r0.boxes) > 0:
                for box in r0.boxes:
                    cls_id = int(box.cls.item())
                    raw_name = str(r0.names.get(cls_id, f"class_{cls_id}"))
                    xywhn = box.xywhn[0].tolist()
                    yolo_lines.append(
                        f"{cls_id} {xywhn[0]:.6f} {xywhn[1]:.6f} {xywhn[2]:.6f} {xywhn[3]:.6f}"
                    )
                    zh_name, cmd, is_road = resolve_label_meta(raw_name, coco_map, tt100k_map)
                    if is_road:
                        notes.append(zh_name)
                    if chosen_cmd == "NONE" and cmd != "NONE":
                        chosen_cmd = cmd

            if yolo_lines:
                (yolo_labels_dir / f"frame_{frame_idx:06d}.txt").write_text(
                    "\n".join(yolo_lines), encoding="utf-8"
                )
            if notes:
                unique_notes = list(dict.fromkeys(notes))
                entries.append({
                    "version": 1,
                    "session_id": f"auto_prelabel_{video_path.stem}",
                    "route_id": args.route_id,
                    "scenario": "yolo_auto_prelabel",
                    "lens": args.lens,
                    "approach": args.approach,
                    "videoSeconds": sec,
                    "replayStep": None,
                    "direction": COMMAND_TO_ZH.get(chosen_cmd, "不提示"),
                    "command": chosen_cmd,
                    "lead_time_ms": 2500,
                    "landmark_note": " + ".join(unique_notes[:3]),
                    "state": "candidate",
                })

            frame_idx += 1
    finally:
        cap.release()

    prelabels_path = out_dir / "prelabels.json"
    prelabels_path.write_text(json.dumps(entries, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"自动预标注完成：共生成 {len(entries)} 条候选帧 -> {prelabels_path}")


if __name__ == "__main__":
    main()
