"""Offline ORB screening for a scene and a single logical route with multiple views."""
import argparse
import hashlib
import json
import math
from pathlib import Path

import cv2
from replay_eval import evaluate_video, load_gallery_from_video


def fingerprint(path):
    root = hashlib.sha256()
    with path.open("rb") as source:
        while block := source.read(4 * 1024 * 1024):
            root.update(hashlib.sha256(block).digest())
    return "vl1:" + root.hexdigest()


def run(path, mode):
    project = json.loads(path.read_text(encoding="utf-8-sig"))
    if project["version"] != 1 or not project["scene"] or not project["route"]:
        raise ValueError("项目版本或场景、路线无效")
    seen = set()

    def video(entry):
        file = path.parent / entry["video"]
        identity = fingerprint(file)
        if identity in seen:
            raise ValueError("建库及盲测录像必须各自独立，发现重复文件")
        seen.add(identity)
        return file, identity

    gallery = []
    views = []
    for entry in project["views"]:
        file, identity = video(entry)
        labels_file = path.parent / entry["labels"]
        labels = json.loads(labels_file.read_text(encoding="utf-8"))
        if isinstance(labels, dict):
            labels = labels["labels"]
        if not labels or any(item.get("video_fingerprint") != identity for item in labels):
            raise ValueError("缺少标注或录像指纹不匹配，请用新版工作台核对后导出")
        times = [float(item["videoSeconds"]) for item in labels]
        if any(not math.isfinite(t) or t < 0 for t in times) or len(set(times)) != len(times):
            raise ValueError("关键帧时间无效或重复")
        frames = load_gallery_from_video(file, labels_file, cv2.ORB_create(500),
                                         None, None, mode == "orb_lowlight")
        if len(frames) != len(labels) or any(ref.desc is None for ref in frames):
            raise ValueError("关键帧无法解码或没有可用特征")
        views.append(dict(fingerprint=identity, frames=len(frames)))
        gallery.extend(frames)

    cases = project["cases"]
    if (not views or any(type(c["positive"]) is not bool for c in cases)
            or {c["positive"] for c in cases} != {True, False}):
        raise ValueError("至少需要一个视角和正、负两种盲测视频")
    results = []
    for entry in cases:
        file, identity = video(entry)
        result = evaluate_video(file, gallery, mode, entry["positive"], None, None)
        if result["frames_evaluated"] < 2:
            raise ValueError("盲测视频有效帧不足")
        results.append(dict(fingerprint=identity, positive=entry["positive"], **result))
    return dict(version=1, scene=project["scene"], route=project["route"], mode=mode,
                views=views, cases=results, passed=all(row["passed"] for row in results),
                false_positive_frames=sum(row["false_positives"] for row in results),
                missed_positive_videos=sum(row["false_negatives"] for row in results))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("project", type=Path)
    parser.add_argument("--mode", choices=["orb", "orb_lowlight"], default="orb")
    args = parser.parse_args()
    try:
        report = run(args.project, args.mode)
    except (ValueError, KeyError, TypeError, OSError, cv2.error) as error:
        parser.error(str(error))
    print(json.dumps(report, indent=2))
    raise SystemExit(0 if report["passed"] else 1)
