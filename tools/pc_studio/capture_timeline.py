#!/usr/bin/env python3
"""Read an Android capture bundle and emit telemetry at video-relative times."""

import argparse
import json
import math
import os
import sys
from contextlib import ExitStack
from pathlib import Path
from zipfile import BadZipFile, ZipFile

KINDS = ("accelerometer", "gyroscope", "attitude", "location", "magnetometer",
         "pressure", "wifi", "ble", "status", "video_anchor")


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
    args = parser.parse_args()
    if args.end is not None and args.end < args.start:
        parser.error("结束时间须大于或等于开始时间")
    try:
        write_timeline(args.capture, sys.stdout, args.start, args.end, args.kind)
    except BrokenPipeError:
        sys.stdout = open(os.devnull, "w")
    except (OSError, TypeError, ValueError, KeyError, BadZipFile) as exc:
        parser.exit(1, f"无法读取采集包：{exc}\n")


if __name__ == "__main__":
    main()
