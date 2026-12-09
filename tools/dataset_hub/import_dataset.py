#!/usr/bin/env python3
"""将外部 YOLO / COCO 道路交通数据集转换为 Tsl-FSD-VisionLab App 可导入的预标注 JSON。"""

import argparse
import json
import re
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple


COMMAND_TO_ZH = {
    "LEFT_TURN": "左转",
    "RIGHT_TURN": "右转",
    "STRAIGHT": "直行",
    "CANCEL": "取消",
    "NONE": "不提示",
}


def load_catalogs(repo_root: Path) -> Tuple[Dict[str, Dict[str, Any]], Dict[str, Dict[str, Any]]]:
    coco_map: Dict[str, Dict[str, Any]] = {}
    tt100k_map: Dict[str, Dict[str, Any]] = {}

    coco_path = repo_root / "datasets" / "catalog" / "coco_road_classes.json"
    if coco_path.exists():
        data = json.loads(coco_path.read_text(encoding="utf-8"))
        for item in data.get("classes", []) + data.get("custom_road_extensions", []):
            coco_map[item["en"].strip().lower()] = item

    tt_path = repo_root / "datasets" / "catalog" / "tt100k_cn_signs.json"
    if tt_path.exists():
        data = json.loads(tt_path.read_text(encoding="utf-8"))
        for item in data.get("signs", []):
            tt100k_map[item["code"].strip().lower()] = item

    return coco_map, tt100k_map


def resolve_label_meta(
    raw_name: str,
    coco_map: Dict[str, Dict[str, Any]],
    tt100k_map: Dict[str, Dict[str, Any]],
) -> Tuple[str, str, bool]:
    key = raw_name.strip().lower()
    if key in tt100k_map:
        item = tt100k_map[key]
        return item["zh"], item.get("default_command", "NONE"), True
    if key in coco_map:
        item = coco_map[key]
        return item["zh"], item.get("default_command", "NONE"), bool(item.get("is_road_core", True))
    # 兜底启发式关键字匹配
    if any(k in key for k in ("left", "左转")):
        return raw_name, "LEFT_TURN", True
    if any(k in key for k in ("right", "右转")):
        return raw_name, "RIGHT_TURN", True
    if any(k in key for k in ("straight", "直行")):
        return raw_name, "STRAIGHT", True
    return raw_name, "NONE", True


def extract_frame_seconds(stem: str, index_fallback: int, fps: float) -> float:
    m = re.search(r"(\d+)$", stem)
    if m and fps > 0:
        return round(int(m.group(1)) / fps, 2)
    return round(index_fallback / max(fps, 1.0), 2)


def import_yolo_dir(
    input_dir: Path,
    coco_map: Dict[str, Dict[str, Any]],
    tt100k_map: Dict[str, Dict[str, Any]],
    route_id: str,
    approach: str,
    lens: str,
    fps: float,
    road_only: bool,
) -> List[Dict[str, Any]]:
    classes_file = input_dir / "classes.txt"
    if not classes_file.exists():
        raise FileNotFoundError(f"未找到 YOLO classes.txt: {classes_file}")
    class_names = [line.strip() for line in classes_file.read_text(encoding="utf-8").splitlines() if line.strip()]

    labels_dir = input_dir / "labels" if (input_dir / "labels").is_dir() else input_dir
    txt_files = sorted(p for p in labels_dir.glob("*.txt") if p.name != "classes.txt")

    entries: List[Dict[str, Any]] = []
    for file_idx, txt_path in enumerate(txt_files):
        lines = [ln.strip() for ln in txt_path.read_text(encoding="utf-8").splitlines() if ln.strip()]
        if not lines:
            continue

        frame_sec = extract_frame_seconds(txt_path.stem, file_idx + 1, fps)
        detected_notes: List[str] = []
        chosen_command = "NONE"

        for ln in lines:
            parts = ln.split()
            cls_idx = int(parts[0])
            raw_name = class_names[cls_idx] if 0 <= cls_idx < len(class_names) else f"class_{cls_idx}"
            zh_name, cmd, is_road = resolve_label_meta(raw_name, coco_map, tt100k_map)
            if road_only and not is_road:
                continue
            detected_notes.append(zh_name)
            if chosen_command == "NONE" and cmd != "NONE":
                chosen_command = cmd

        if not detected_notes:
            continue

        unique_notes = list(dict.fromkeys(detected_notes))
        entries.append({
            "version": 1,
            "session_id": f"imported_yolo_{input_dir.name}",
            "route_id": route_id,
            "scenario": "road_dataset_import",
            "lens": lens,
            "approach": approach,
            "videoSeconds": frame_sec,
            "replayStep": None,
            "direction": COMMAND_TO_ZH.get(chosen_command, "不提示"),
            "command": chosen_command,
            "lead_time_ms": 2500,
            "landmark_note": " + ".join(unique_notes[:3]),
            "state": "candidate",
        })

    return entries


def import_coco_json(
    coco_file: Path,
    coco_map: Dict[str, Dict[str, Any]],
    tt100k_map: Dict[str, Dict[str, Any]],
    route_id: str,
    approach: str,
    lens: str,
    fps: float,
    road_only: bool,
) -> List[Dict[str, Any]]:
    data = json.loads(coco_file.read_text(encoding="utf-8"))
    categories = {c["id"]: c["name"] for c in data.get("categories", [])}
    images = {img["id"]: img for img in data.get("images", [])}

    ann_by_img: Dict[int, List[Dict[str, Any]]] = {}
    for ann in data.get("annotations", []):
        ann_by_img.setdefault(ann["image_id"], []).append(ann)

    entries: List[Dict[str, Any]] = []
    for idx, img_id in enumerate(sorted(ann_by_img.keys())):
        img_meta = images.get(img_id, {})
        stem = Path(img_meta.get("file_name", f"frame_{idx + 1}")).stem
        frame_sec = extract_frame_seconds(stem, idx + 1, fps)

        detected_notes: List[str] = []
        chosen_command = "NONE"
        for ann in ann_by_img[img_id]:
            raw_name = categories.get(ann.get("category_id"), f"cat_{ann.get('category_id')}")
            zh_name, cmd, is_road = resolve_label_meta(raw_name, coco_map, tt100k_map)
            if road_only and not is_road:
                continue
            detected_notes.append(zh_name)
            if chosen_command == "NONE" and cmd != "NONE":
                chosen_command = cmd

        if not detected_notes:
            continue

        unique_notes = list(dict.fromkeys(detected_notes))
        entries.append({
            "version": 1,
            "session_id": f"imported_coco_{coco_file.stem}",
            "route_id": route_id,
            "scenario": "road_dataset_import",
            "lens": lens,
            "approach": approach,
            "videoSeconds": frame_sec,
            "replayStep": None,
            "direction": COMMAND_TO_ZH.get(chosen_command, "不提示"),
            "command": chosen_command,
            "lead_time_ms": 2500,
            "landmark_note": " + ".join(unique_notes[:3]),
            "state": "candidate",
        })

    return entries


def main() -> None:
    parser = argparse.ArgumentParser(description="将 YOLO/COCO 道路数据集转换为 App 可导入的预标注 JSON")
    parser.add_argument("--format", choices=["yolo", "coco"], required=True, help="输入数据集格式")
    parser.add_argument("--input", required=True, help="YOLO 目录路径或 COCO instances.json 路径")
    parser.add_argument("--output", required=True, help="输出预标注 JSON 路径")
    parser.add_argument("--route-id", default="home_east", help="目标场景路线 ID")
    parser.add_argument("--approach", default="南向北", help="目标来向描述")
    parser.add_argument("--lens", default="1x", choices=["1x", "0.5x"], help="镜头倍率")
    parser.add_argument("--fps", type=float, default=1.0, help="帧文件名编号换算视频秒数的 FPS")
    parser.add_argument("--road-only", action="store_true", help="仅保留道路交通与车载核心类别")
    args = parser.parse_args()

    repo_root = Path(__file__).resolve().parents[2]
    coco_map, tt100k_map = load_catalogs(repo_root)
    input_path = Path(args.input).resolve()

    if args.format == "yolo":
        entries = import_yolo_dir(
            input_dir=input_path,
            coco_map=coco_map,
            tt100k_map=tt100k_map,
            route_id=args.route_id,
            approach=args.approach,
            lens=args.lens,
            fps=args.fps,
            road_only=args.road_only,
        )
    else:
        entries = import_coco_json(
            coco_file=input_path,
            coco_map=coco_map,
            tt100k_map=tt100k_map,
            route_id=args.route_id,
            approach=args.approach,
            lens=args.lens,
            fps=args.fps,
            road_only=args.road_only,
        )

    out_path = Path(args.output)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(json.dumps(entries, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"已导出 {len(entries)} 条预标注 -> {out_path}")


if __name__ == "__main__":
    main()
