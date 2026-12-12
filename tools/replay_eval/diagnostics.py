"""Turn exported VisionLab diagnostics into per-run and per-keyframe CSVs. Standard library only."""
import argparse
import csv
import json
import math
import zipfile
from collections import Counter
from pathlib import Path


def analyze(lines):
    head = json.loads(next(lines))
    if head.get("type") != "baseline" or head.get("schema") != 1:
        raise ValueError("Unsupported diagnostic schema")
    points = {}
    counts = Counter()
    reasons = Counter()
    latencies = []
    for pack in head["library"]:
        for point in pack["points"]:
            points[pack["pack"], point["index"]] = dict(
                pack=pack["pack"], revision=pack["revision"], route=pack["route"],
                index=point["index"], video_s=point.get("video_s"), direction=point["command"],
                template_orb=point["orb"], template_luma=point.get("luma"),
                candidate_hits=0, prompts=0, best_score=0, best_orb=0, first_hit_ms=None,
                last_hit_ms=None)
    for line in lines:
        try:
            frame = json.loads(line)
        except (ValueError, UnicodeError):
            counts["broken_lines"] += 1
            continue
        counts["dropped"] += frame.get("dropped", 0)
        if frame.get("type") != "frame":
            continue
        counts["frames"] += 1
        reasons[frame["reason"]] += 1
        if "match_ms" in frame:
            latencies.append(frame["match_ms"])
        for key in ("gps_fresh", "pure", "wifi", "ble", "hit", "conflict"):
            counts[key] += int(frame.get(key, False))
        counts["chimes"] += int("chime" in frame)
        counts["commands"] += int(frame["command"] != "NONE")
        counts["tts_queued"] += int(frame.get("tts") == "queued")
        if frame.get("before", {}).get("index", -1) >= 0 and frame.get("after", {}).get("index") == -1:
            counts["resets"] += 1
        for attempt in frame["attempts"]:
            ref = attempt["ref"]
            pack = ref.split("/", 1)[1]
            orb = points.get((pack, attempt.get("orb_index")))
            if orb is not None:
                orb["best_orb"] = max(orb["best_orb"], attempt["orb_inliers"])
            candidate = points.get((pack, attempt.get("index")))
            if candidate is None:
                continue
            candidate["candidate_hits"] += 1
            if candidate["first_hit_ms"] is None:
                candidate["first_hit_ms"] = frame["ms"]
            candidate["last_hit_ms"] = frame["ms"]
            candidate["best_score"] = max(candidate["best_score"], attempt["score"])
            if frame.get("used") == ref and frame["command"] != "NONE":
                candidate["prompts"] += 1
    meta = {k: head[k] for k in ("run", "part", "kind", "created_ms", "version")}
    p95 = sorted(latencies)[math.ceil(.95 * len(latencies)) - 1] if latencies else None
    summary = dict(**meta, compared=len(latencies), p95_ms=p95, reasons=json.dumps(reasons, sort_keys=True))
    for key in ("frames", "gps_fresh", "wifi", "ble", "pure", "hit", "conflict", "resets",
                "chimes", "commands", "tts_queued", "dropped", "broken_lines"):
        summary[key] = counts[key]
    return summary, [dict(**meta, **point) for point in points.values()]


def convert(archives, output):
    summaries, points, seen = [], [], set()
    for archive in archives:
        with zipfile.ZipFile(archive) as source:
            for info in source.infolist():
                if not info.filename.endswith(".jsonl"):
                    continue
                if info.file_size > 32 * 1024 * 1024:
                    raise ValueError("Diagnostic segment too large")
                with source.open(info) as stream:
                    summary, rows = analyze(iter(stream))
                key = (summary["run"], summary["part"])
                if key not in seen:
                    summaries.append(summary)
                    points.extend(rows)
                    seen.add(key)
    if not summaries:
        raise ValueError("No diagnostic segments")
    output.mkdir(parents=True, exist_ok=True)
    for name, rows in (("segments", summaries), ("keyframes", points)):
        with (output / (name + ".csv")).open("w", newline="", encoding="utf-8-sig") as f:
            if not rows:
                continue
            writer = csv.DictWriter(f, fieldnames=list(rows[0]))
            writer.writeheader()
            for row in rows:
                writer.writerow({k: "'" + v if isinstance(v, str) and v.startswith(("=", "+", "-", "@")) else v
                                 for k, v in row.items()})
    print(f"{len(summaries)} segments, {len(points)} keyframes")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", type=Path, nargs="+")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    convert(args.archives, args.out)
