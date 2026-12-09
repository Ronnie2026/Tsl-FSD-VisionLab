#!/usr/bin/env python3
"""
M5 暗光对比学习微调脚本（Day-Night / Dark-Garage VPR Fine-tuning）

输入：手机 App 录制的会话目录（或任意视频/图像文件夹），自动构造：
- 正样本对（Anchor = 原图, Positive = 随机暗光退化 / Gamma 压缩 / ISO 噪点 / 运动模糊 / 轻微视角裁切）
- 负样本（同批内不同时刻或不同地点的帧）
使用对称 InfoNCE 对比损失微调 MobileNetV3-Small + GeM 描述子头，
提升暗光地库、雨夜强逆光下同一位置与白天建库帧的余弦相似度，并直接导出 ONNX。
"""

from __future__ import annotations

import argparse
import random
from pathlib import Path
from typing import List

import cv2
import numpy as np
import torch
import torch.nn.functional as F
from torch.utils.data import DataLoader, Dataset

from export_onnx_models import MobileNetV3GeMVPR, export_vpr


def synthesize_low_light(img_rgb: np.ndarray, rng: random.Random) -> np.ndarray:
    """模拟地库暗光、夜间低照度、轻微运动模糊与车灯局部高光。"""
    out = img_rgb.astype(np.float32) / 255.0

    # 1. 随机暗光 Gamma 与亮度衰减
    gamma = rng.uniform(1.6, 2.8)
    gain = rng.uniform(0.32, 0.72)
    out = np.power(np.clip(out, 0.0, 1.0), gamma) * gain

    # 2. 模拟传感器暗电流与读取噪声
    sigma = rng.uniform(0.015, 0.045)
    noise = np.random.normal(0.0, sigma, size=out.shape).astype(np.float32)
    out = np.clip(out + noise, 0.0, 1.0)

    # 3. 随机轻微模糊或缩放抖动
    if rng.random() < 0.5:
        k = rng.choice([3, 5])
        out = cv2.GaussianBlur(out, (k, k), 0)

    return (out * 255.0).astype(np.uint8)


def preprocess_tensor(img_rgb: np.ndarray, size: int = 224) -> torch.Tensor:
    resized = cv2.resize(img_rgb, (size, size), interpolation=cv2.INTER_AREA)
    arr = resized.astype(np.float32) / 255.0
    mean = np.array([0.485, 0.456, 0.406], dtype=np.float32)
    std = np.array([0.229, 0.224, 0.225], dtype=np.float32)
    arr = (arr - mean) / std
    return torch.from_numpy(arr.transpose(2, 0, 1))


class LowLightContrastiveDataset(Dataset):
    def __init__(self, frames_rgb: List[np.ndarray], seed: int = 42) -> None:
        self.frames = frames_rgb
        self.rng = random.Random(seed)

    def __len__(self) -> int:
        return len(self.frames)

    def __getitem__(self, idx: int):
        img = self.frames[idx]
        h, w = img.shape[:2]
        # 轻度随机视角裁切增强
        crop_scale = self.rng.uniform(0.85, 1.0)
        ch, cw = int(h * crop_scale), int(w * crop_scale)
        y0 = self.rng.randint(0, max(0, h - ch))
        x0 = self.rng.randint(0, max(0, w - cw))
        view_a = img[y0 : y0 + ch, x0 : x0 + cw]
        view_b = synthesize_low_light(view_a, self.rng)
        return preprocess_tensor(view_a), preprocess_tensor(view_b)


def collect_frames(inputs: List[Path], sample_every_sec: float = 1.0, max_frames: int = 800) -> List[np.ndarray]:
    frames: List[np.ndarray] = []
    exts_img = {".jpg", ".jpeg", ".png", ".webp"}
    exts_vid = {".mp4", ".mov", ".avi", ".mkv"}

    for path in inputs:
        if path.is_dir():
            for p in sorted(path.rglob("*")):
                if p.suffix.lower() in exts_img or p.suffix.lower() in exts_vid:
                    frames.extend(collect_frames([p], sample_every_sec, max_frames - len(frames)))
                    if len(frames) >= max_frames:
                        return frames
        elif path.suffix.lower() in exts_img:
            bgr = cv2.imread(str(path))
            if bgr is not None:
                frames.append(cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB))
        elif path.suffix.lower() in exts_vid:
            cap = cv2.VideoCapture(str(path))
            if not cap.isOpened():
                continue
            fps = cap.get(cv2.CAP_PROP_FPS) or 30.0
            step = max(1, int(round(fps * sample_every_sec)))
            idx = 0
            try:
                while len(frames) < max_frames:
                    ok, bgr = cap.read()
                    if not ok:
                        break
                    if idx % step == 0:
                        frames.append(cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB))
                    idx += 1
            finally:
                cap.release()
    return frames[:max_frames]


def train(
    inputs: List[Path],
    ckpt_out: Path,
    onnx_out: Path,
    epochs: int,
    batch_size: int,
    lr: float,
    embed_dim: int,
) -> None:
    frames = collect_frames(inputs)
    if len(frames) < 4:
        raise SystemExit(f"有效训练帧不足 ({len(frames)} < 4)，请提供录制视频或关键帧目录")

    device = torch.device("mps" if torch.backends.mps.is_available() else "cuda" if torch.cuda.is_available() else "cpu")
    print(f"[Train] 收集 {len(frames)} 帧，训练设备: {device}")

    dataset = LowLightContrastiveDataset(frames)
    loader = DataLoader(dataset, batch_size=min(batch_size, len(dataset)), shuffle=True, drop_last=len(dataset) >= batch_size)

    model = MobileNetV3GeMVPR(embed_dim=embed_dim, pretrained=True).to(device)
    optimizer = torch.optim.AdamW(model.parameters(), lr=lr, weight_decay=1e-4)
    temperature = 0.07

    model.train()
    for epoch in range(1, epochs + 1):
        total_loss = 0.0
        steps = 0
        for anc, pos in loader:
            anc, pos = anc.to(device), pos.to(device)
            z_a = model(anc)
            z_p = model(pos)
            logits = (z_a @ z_p.T) / temperature
            labels = torch.arange(logits.size(0), device=device)
            loss = 0.5 * (F.cross_entropy(logits, labels) + F.cross_entropy(logits.T, labels))
            optimizer.zero_grad()
            loss.backward()
            optimizer.step()
            total_loss += float(loss.item())
            steps += 1
        print(f"[Epoch {epoch}/{epochs}] InfoNCE loss = {total_loss / max(1, steps):.4f}")

    ckpt_out.parent.mkdir(parents=True, exist_ok=True)
    torch.save(model.cpu().state_dict(), ckpt_out)
    print(f"[Train] 权重已保存 -> {ckpt_out}")
    export_vpr(onnx_out, embed_dim=embed_dim, checkpoint_path=ckpt_out)


def main() -> None:
    parser = argparse.ArgumentParser(description="M5 暗光对比学习 VPR 微调与 ONNX 导出")
    parser.add_argument("--input", nargs="+", type=Path, required=True, help="路测视频(.mp4)或关键帧目录")
    parser.add_argument("--ckpt-out", type=Path, default=Path("out/vpr_lowlight.pt"), help="微调权重保存路径")
    parser.add_argument("--onnx-out", type=Path, default=Path("out/vpr_mobilenetv3_gem.onnx"), help="导出 ONNX 路径")
    parser.add_argument("--epochs", type=int, default=8)
    parser.add_argument("--batch-size", type=int, default=16)
    parser.add_argument("--lr", type=float, default=2e-4)
    parser.add_argument("--embed-dim", type=int, default=256)
    args = parser.parse_args()

    train(args.input, args.ckpt_out, args.onnx_out, args.epochs, args.batch_size, args.lr, args.embed_dim)


if __name__ == "__main__":
    main()
