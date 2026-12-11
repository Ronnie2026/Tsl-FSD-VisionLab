#!/usr/bin/env python3
"""Read an Android capture bundle and emit telemetry at video-relative times."""

import argparse
import json
import math
import os
import sys
from contextlib import ExitStack
from pathlib import Path
from tempfile import NamedTemporaryFile
from zipfile import BadZipFile, ZipFile

KINDS = ("accelerometer", "gyroscope", "attitude", "location", "magnetometer",
         "pressure", "wifi", "ble", "status", "video_anchor")


def calibrate_manifest(directory, video_seconds, sensor_elapsed_ns):
    if not directory.is_dir():
        raise ValueError("请先解压采集包，在解压目录上校准")
    manifest_path = directory / "manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    if manifest.get("schema_version") != 1 or manifest.get("clock") != "elapsed_realtime_ns":
        raise ValueError("不支持的采集包版本或时钟")
    video_event_ns = round(video_seconds * 1_000_000_000)
    if not 0 <= video_event_ns <= int(manifest["video_duration_ns"]):
        raise ValueError("同步动作时间超出视频范围")
    start = int(manifest["capture_requested_ns"])
    end = int(manifest["capture_end_ns"])
    zero = sensor_elapsed_ns - video_event_ns
    if not start <= zero <= sensor_elapsed_ns <= end:
        raise ValueError("传感器同步动作或推算起点超出采集时间范围")

    original_zero = manifest.get("alignment_calibration", {}).get(
        "original_video_zero_elapsed_ns", manifest["video_zero_elapsed_ns"]
    )
    original_method = manifest.get("alignment_calibration", {}).get(
        "original_method", manifest["alignment_method"]
    )
    manifest.update(
        video_zero_elapsed_ns=zero,
        alignment_method="manual_sync_event",
        alignment_approximate=True,
        alignment_calibration={
            "original_video_zero_elapsed_ns": original_zero,
            "original_method": original_method,
            "video_event_ns": video_event_ns,
            "sensor_elapsed_ns": sensor_elapsed_ns,
            "video_zero_offset_ns": zero - original_zero,
        },
    )
    with NamedTemporaryFile(mode="w", encoding="utf-8", dir=directory, delete=False) as stream:
        pending = Path(stream.name)
        try:
            json.dump(manifest, stream, ensure_ascii=False, indent=2)
            stream.write("\n")
            stream.close()
            pending.replace(manifest_path)
        finally:
            pending.unlink(missing_ok=True)
    return manifest["alignment_calibration"]


def write_timeline(source, output, start=0.0, end=None, kinds=()):
    with ExitStack() as stack:
        if source.is_dir():
            manifest = json.loads((source / "manifest.json").read_text(encoding="utf-8"))
            rows = stack.enter_context((source / "telemetry.jsonl").open("rb"))
        else:
            archive = stack.enter_context(ZipFile(source))
            manifest = json.loads(archive.read("manifest.json"))
            rows = stack.enter_context(archive.open("telemetry.jsonl"))
        if manifest.get("schema_version") != 1 or manifest.get("clock") != "elapsed_realtime_ns":
            raise ValueError("不支持的采集包版本或时钟")
        zero = int(manifest["video_zero_elapsed_ns"])
        duration = int(manifest["video_duration_ns"])
        if zero <= 0 or duration <= 0:
            raise ValueError("缺少有效的视频时间轴")
        start_ns = round(start * 1_000_000_000)
        end_ns = min(round(end * 1_000_000_000), duration) if end is not None else duration
        for row in rows:
            record = json.loads(row)
            relative_ns = int(record["elapsed_ns"]) - zero
            if start_ns <= relative_ns <= end_ns and (not kinds or record["kind"] in kinds):
                record["video_seconds"] = relative_ns / 1_000_000_000
                print(json.dumps(record, ensure_ascii=False, allow_nan=False), file=output)


def nonnegative_time(value):
    seconds = float(value)
    if not math.isfinite(seconds) or seconds < 0:
        raise argparse.ArgumentTypeError("视频秒数必须为非负有限值")
    return seconds


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("capture", type=Path, help="ZIP 或解压后的采集包目录")
    parser.add_argument("--from", dest="start", type=nonnegative_time, default=0.0, help="视频起始秒")
    parser.add_argument("--to", dest="end", type=nonnegative_time, help="视频结束秒")
    parser.add_argument("--kind", action="append", choices=KINDS, help="可重复指定数据流")
    parser.add_argument("--sync-video", type=nonnegative_time, help="同一同步动作在视频中的秒数")
    parser.add_argument("--sync-elapsed-ns", type=int, help="同步动作对应的传感器 elapsed_ns")
    args = parser.parse_args()
    if (args.sync_video is None) != (args.sync_elapsed_ns is None):
        parser.error("校准须同时提供 --sync-video 和 --sync-elapsed-ns")
    if args.end is not None and args.end < args.start:
        parser.error("结束时间须大于或等于开始时间")
    try:
        if args.sync_video is not None:
            print(json.dumps(calibrate_manifest(args.capture, args.sync_video, args.sync_elapsed_ns)))
        else:
            write_timeline(args.capture, sys.stdout, args.start, args.end, args.kind)
    except BrokenPipeError:
        sys.stdout = open(os.devnull, "w")
    except (OSError, TypeError, ValueError, KeyError, BadZipFile) as exc:
        parser.exit(1, f"无法读取采集包：{exc}\n")


if __name__ == "__main__":
    main()
