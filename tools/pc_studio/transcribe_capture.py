#!/usr/bin/env python3
"""Transcribe a local capture and flag spoken 一二三 for review."""

import argparse
import json
import re
import shutil
import subprocess
import wave
from pathlib import Path
from tempfile import TemporaryDirectory
from unicodedata import normalize
from zipfile import BadZipFile, ZipFile

MARKER = re.compile(r"(?<![0-9])[一1][二2][三3](?![0-9])")
SAMPLE_RATE = 16000


def read_media(capture, temporary):
    if capture.is_dir():
        return capture / "video.mp4"
    if capture.suffix.lower() == ".zip":
        video = temporary / "video.mp4"
        with ZipFile(capture) as bundle, bundle.open("video.mp4") as original, video.open("wb") as output:
            shutil.copyfileobj(original, output)
        return video
    return capture


def extract_audio(video, wav):
    probe = subprocess.run(
        ["ffprobe", "-v", "error", "-show_entries", "stream=codec_type,start_time", "-of", "json", str(video)],
        check=True, capture_output=True, text=True,
    )
    streams = json.loads(probe.stdout).get("streams", [])
    if not any(s["codec_type"] == "audio" for s in streams):
        raise ValueError("录制文件没有音轨，请选择「录制原声」生成的文件")
    video_stream = next((s for s in streams if s["codec_type"] == "video"), None)
    if video_stream is None:
        raise ValueError("缺少视频轨")
    zero = float(video_stream.get("start_time", 0))
    # Preserve gaps and the audio lead-in on the video clock.
    subprocess.run(
        ["ffmpeg", "-v", "error", "-nostdin", "-copyts", "-i", str(video), "-map", "0:a:0",
         "-af", f"asetpts=PTS-({zero})/TB,aresample={SAMPLE_RATE}:async=1:first_pts=0",
         "-ac", "1", "-c:a", "pcm_s16le", str(wav)],
        check=True, capture_output=True, text=True,
    )


def make_transcript(segments):
    subtitles = []
    candidates = []
    for segment in segments:
        text = segment.text.strip()
        if not text:
            continue
        subtitles.append({"start_seconds": segment.start, "end_seconds": segment.end, "text": text})
        words = segment.words or []
        parts = [re.sub(r"[\s,，。.!！?？、]+", "", normalize("NFKC", word.word)) for word in words]
        character_words = [word for word, part in zip(words, parts) for _ in part]
        if character_words:
            for match in MARKER.finditer("".join(parts)):
                start = character_words[match.start()].start
                end = character_words[match.end() - 1].end
                candidates.append({"start_seconds": start, "end_seconds": end, "text": match.group(),
                                   "preview_seconds": round(max(0, start - 2), 3), "state": "candidate"})
        elif MARKER.search(re.sub(r"[\s,，。.!！?？、]+", "", normalize("NFKC", text))):
            candidates.append({"start_seconds": segment.start, "end_seconds": segment.end, "text": text,
                               "preview_seconds": round(max(0, segment.start - 2), 3), "state": "candidate"})
    return {"schema_version": 1, "time_base": "video_seconds", "subtitles": subtitles, "candidates": candidates}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("capture", type=Path, help="MP4、采集 ZIP 或解压后的目录")
    parser.add_argument("--model", required=True, type=Path, help="本地 CTranslate2 Whisper 模型目录")
    parser.add_argument("--output", required=True, type=Path, help="新建转写 JSON 文件")
    args = parser.parse_args()
    if not (args.model / "model.bin").is_file() or not (args.model / "tokenizer.json").is_file():
        parser.error("需要包含 model.bin 和 tokenizer.json 的本地模型目录")
    if args.output.exists():
        parser.error("输出文件已存在，请选择新路径")
    try:
        import numpy as np
        from faster_whisper import WhisperModel
        from faster_whisper.vad import VadOptions, get_speech_timestamps

        with TemporaryDirectory(prefix="visionlab-asr-") as folder:
            temporary = Path(folder)
            video = read_media(args.capture, temporary)
            wav = temporary / "original.wav"
            extract_audio(video, wav)
            with wave.open(str(wav), "rb") as stream:
                audio = np.frombuffer(stream.readframes(stream.getnframes()), dtype="<i2").astype(np.float32)
            audio /= 32768.0
            speech = get_speech_timestamps(audio, VadOptions(min_silence_duration_ms=1000), SAMPLE_RATE)
            segments = []
            if speech:
                clips = [clip[edge] / SAMPLE_RATE for clip in speech for edge in ("start", "end")]
                model = WhisperModel(str(args.model), device="cpu", compute_type="int8", local_files_only=True)
                segments, _ = model.transcribe(audio, language="zh", clip_timestamps=clips, word_timestamps=True,
                                               condition_on_previous_text=False)
            output = json.dumps(make_transcript(segments), ensure_ascii=False, indent=2, allow_nan=False)
        with args.output.open("x", encoding="utf-8") as stream:
            stream.write(output + "\n")
    except subprocess.CalledProcessError as exc:
        parser.exit(1, f"音轨读取失败：{exc.stderr.strip()}\n")
    except (OSError, ValueError, KeyError, ImportError, RuntimeError, BadZipFile) as exc:
        parser.exit(1, f"转写失败：{exc}\n")


if __name__ == "__main__":
    main()
