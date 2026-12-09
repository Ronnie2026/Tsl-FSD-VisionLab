#!/usr/bin/env python3
"""
将手机 Session Bundle (video.mp4 + labels.candidate.json) 导出为 CVAT 1.1 / Label Studio 任务包。

用途（对应 docs/architecture.md 第 5 节）：
对白天或暗光漏报的视频片段，按秒抽取关键帧并附带时间轴标签，方便在 CVAT / Label Studio
中精修柱号/指示牌 Bounding Box 后再训练 YOLO11n (.onnx / .espdl)。
"""

from __future__ import annotations

import argparse
import json
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Any, Dict, List


def export_cvat_bundle(
    video_path: Path,
    labels_json: Path | None,
    output_dir: Path,
    interval_sec: float,
    task_name: str,
) -> None:
    try:
        import cv2  # type: ignore
    except ImportError as exc:
        raise SystemExit(f"缺少 opencv-python ({exc})，请执行 pip install -r tools/dl_studio/requirements.txt") from exc

    images_dir = output_dir / "images"
    images_dir.mkdir(parents=True, exist_ok=True)

    labels_data: List[Dict[str, Any]] = []
    if labels_json is not None and labels_json.exists():
        raw = json.loads(labels_json.read_text(encoding="utf-8"))
        if isinstance(raw, list):
            labels_data = raw
        elif isinstance(raw, dict):
            labels_data = raw.get("labels", []) or raw.get("annotations", [])

    cap = cv2.VideoCapture(str(video_path))
    if not cap.isOpened():
        raise SystemExit(f"无法打开视频: {video_path}")

    fps = cap.get(cv2.CAP_PROP_FPS) or 30.0
    step_frames = max(1, int(round(fps * interval_sec)))

    root = ET.Element("annotations")
    ET.SubElement(root, "version").text = "1.1"
    meta = ET.SubElement(root, "meta")
    task = ET.SubElement(meta, "task")
    ET.SubElement(task, "name").text = task_name

    ls_tasks: List[Dict[str, Any]] = []
    frame_idx = 0
    saved_idx = 0
    width = 0
    height = 0

    try:
        while True:
            ok, frame = cap.read()
            if not ok:
                break
            if frame_idx % step_frames == 0:
                height, width = frame.shape[:2]
                sec = round(frame_idx / fps, 2)
                img_name = f"frame_{saved_idx:05d}_{sec:.2f}s.jpg"
                cv2.imwrite(str(images_dir / img_name), frame)

                img_el = ET.SubElement(
                    root,
                    "image",
                    id=str(saved_idx),
                    name=img_name,
                    width=str(width),
                    height=str(height),
                )
                matched_labels = [
                    lb for lb in labels_data
                    if lb.get("videoSeconds") is not None and abs(float(lb["videoSeconds"]) - sec) <= interval_sec * 0.6
                ]
                for lb in matched_labels:
                    cmd = str(lb.get("command", "NONE"))
                    note = str(lb.get("landmark_note", ""))
                    tag_el = ET.SubElement(img_el, "tag", label=cmd)
                    attr_el = ET.SubElement(tag_el, "attribute", name="landmark_note")
                    attr_el.text = note

                ls_tasks.append({
                    "data": {"image": f"images/{img_name}", "video_seconds": sec},
                    "meta": {"matched_labels": matched_labels},
                })
                saved_idx += 1
            frame_idx += 1
    finally:
        cap.release()

    ET.SubElement(task, "size").text = str(saved_idx)
    cvat_xml = output_dir / "annotations_cvat11.xml"
    ET.ElementTree(root).write(cvat_xml, encoding="utf-8", xml_declaration=True)

    ls_path = output_dir / "label_studio_tasks.json"
    ls_path.write_text(json.dumps(ls_tasks, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"[CVAT] 导出完成: {saved_idx} 帧 -> {output_dir} (CVAT XML + Label Studio JSON)")


def main() -> None:
    parser = argparse.ArgumentParser(description="导出 Session Bundle 到 CVAT / Label Studio")
    parser.add_argument("--video", type=Path, required=True, help="录制的 video.mp4")
    parser.add_argument("--labels", type=Path, default=None, help="可选 labels.candidate.json")
    parser.add_argument("--output-dir", type=Path, required=True, help="导出目录")
    parser.add_argument("--interval-sec", type=float, default=0.5, help="抽帧间隔（秒）")
    parser.add_argument("--task-name", default="tsl_fsd_dark_garage", help="CVAT 任务名称")
    args = parser.parse_args()

    export_cvat_bundle(args.video, args.labels, args.output_dir, args.interval_sec, args.task_name)


if __name__ == "__main__":
    main()
