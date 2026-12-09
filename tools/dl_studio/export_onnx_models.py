#!/usr/bin/env python3
"""
M5 端侧深度学习模型导出工具 (XFeat / VPR-GeM / YOLO11n -> ONNX)

统一输入输出契约（供 Android OnnxVisualEngine / OnnxYoloDetector 直接加载）：
1. VPR 全局地点描述子:
   - input:  "image" [1, 3, 224, 224] float32 (RGB, 0..1 经 ImageNet 均值方差归一化)
   - output: "embedding" [1, 256] float32 (L2 归一化全局向量)
2. XFeat 轻量暗光局部特征 (Apache-2.0, verlab/accelerated_features):
   - input:  "image" [1, 1, H, W] float32 (灰度图 0..1, 建议 480x360 或 320x240)
   - output: "descriptors" [1, 64, H/8, W/8], "keypoints" [1, 65, H/8, W/8], "reliability" [1, 1, H/8, W/8]
3. YOLO11n 地标检测器:
   - input:  "images" [1, 3, 640, 640] float32 (RGB, 0..1)
   - output: "output0" [1, 4+nc, 8400] float32
"""

from __future__ import annotations

import argparse
import os
import urllib.request
from pathlib import Path
from typing import Tuple

import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F

XFEAT_WEIGHTS_URL = "https://github.com/verlab/accelerated_features/raw/main/weights/xfeat.pt"


# ---------------------------------------------------------------------------
# 1. XFeat 模型定义 (与 verlab/accelerated_features 官方权重 1:1 对齐)
# ---------------------------------------------------------------------------


class BasicLayer(nn.Module):
    def __init__(
        self,
        in_channels: int,
        out_channels: int,
        kernel_size: int = 3,
        stride: int = 1,
        padding: int = 1,
        dilation: int = 1,
        bias: bool = False,
    ) -> None:
        super().__init__()
        self.layer = nn.Sequential(
            nn.Conv2d(
                in_channels,
                out_channels,
                kernel_size,
                padding=padding,
                stride=stride,
                dilation=dilation,
                bias=bias,
            ),
            nn.BatchNorm2d(out_channels, affine=False),
            nn.ReLU(inplace=True),
        )

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        return self.layer(x)


class XFeatModel(nn.Module):
    """官方 XFeat Backbone + 64D 描述子 + 关键点热力图 + 可靠度分支。"""

    def __init__(self) -> None:
        super().__init__()
        self.norm = nn.InstanceNorm2d(1)

        self.skip1 = nn.Sequential(
            nn.AvgPool2d(4, stride=4),
            nn.Conv2d(1, 24, 1, stride=1, padding=0),
        )
        self.block1 = nn.Sequential(
            BasicLayer(1, 4, stride=1),
            BasicLayer(4, 8, stride=2),
            BasicLayer(8, 8, stride=1),
            BasicLayer(8, 24, stride=2),
        )
        self.block2 = nn.Sequential(
            BasicLayer(24, 24, stride=1),
            BasicLayer(24, 24, stride=1),
        )
        self.block3 = nn.Sequential(
            BasicLayer(24, 64, stride=2),
            BasicLayer(64, 64, stride=1),
            BasicLayer(64, 64, kernel_size=1, padding=0),
        )
        self.block4 = nn.Sequential(
            BasicLayer(64, 64, stride=2),
            BasicLayer(64, 64, stride=1),
            BasicLayer(64, 64, stride=1),
        )
        self.block5 = nn.Sequential(
            BasicLayer(64, 128, stride=2),
            BasicLayer(128, 128, stride=1),
            BasicLayer(128, 128, stride=1),
            BasicLayer(128, 64, kernel_size=1, padding=0),
        )
        self.block_fusion = nn.Sequential(
            BasicLayer(64, 64, stride=1),
            BasicLayer(64, 64, stride=1),
            nn.Conv2d(64, 64, 1, padding=0),
        )
        self.heatmap_head = nn.Sequential(
            BasicLayer(64, 64, 1, padding=0),
            BasicLayer(64, 64, 1, padding=0),
            nn.Conv2d(64, 1, 1),
            nn.Sigmoid(),
        )
        self.keypoint_head = nn.Sequential(
            BasicLayer(64, 64, 1, padding=0),
            BasicLayer(64, 64, 1, padding=0),
            BasicLayer(64, 64, 1, padding=0),
            nn.Conv2d(64, 65, 1),
        )
        self.fine_matcher = nn.Sequential(
            nn.Linear(128, 512),
            nn.BatchNorm1d(512, affine=False),
            nn.ReLU(inplace=True),
            nn.Linear(512, 512),
            nn.BatchNorm1d(512, affine=False),
            nn.ReLU(inplace=True),
            nn.Linear(512, 512),
            nn.BatchNorm1d(512, affine=False),
            nn.ReLU(inplace=True),
            nn.Linear(512, 512),
            nn.BatchNorm1d(512, affine=False),
            nn.ReLU(inplace=True),
            nn.Linear(512, 64),
        )

    def _unfold2d(self, x: torch.Tensor, ws: int = 2) -> torch.Tensor:
        b, c, h, w = x.shape
        x = x.unfold(2, ws, ws).unfold(3, ws, ws)
        x = x.reshape(b, c, h // ws, w // ws, ws * ws)
        return x.permute(0, 1, 4, 2, 3).reshape(b, -1, h // ws, w // ws)

    def forward(self, x: torch.Tensor) -> Tuple[torch.Tensor, torch.Tensor, torch.Tensor]:
        # 对灰度输入执行轻量空间下采样预处理以对齐官方 _unfold2d
        with torch.no_grad():
            x = x.mean(dim=1, keepdim=True)
            x = self.norm(x)

        x1 = self.block1(x)
        x2 = self.block2(x1 + self.skip1(x))
        x3 = self.block3(x2)
        x4 = self.block4(x3)
        x5 = self.block5(x4)

        x4 = F.interpolate(x4, size=(x3.shape[-2], x3.shape[-1]), mode="bilinear", align_corners=False)
        x5 = F.interpolate(x5, size=(x3.shape[-2], x3.shape[-1]), mode="bilinear", align_corners=False)
        feats = self.block_fusion(x3 + x4 + x5)
        feats = F.normalize(feats, dim=1)

        reliability = self.heatmap_head(feats)
        keypoints = self.keypoint_head(self._unfold2d(x, ws=8))
        return feats, keypoints, reliability


def export_xfeat(output_path: Path, width: int, height: int, weights_path: Path | None) -> None:
    if width % 32 != 0 or height % 32 != 0:
        raise ValueError(f"XFeat 输入分辨率需为 32 的倍数，当前为 {width}x{height}")

    cache_dir = output_path.parent / ".weights_cache"
    cache_dir.mkdir(parents=True, exist_ok=True)
    ckpt_file = weights_path or (cache_dir / "xfeat.pt")
    if not ckpt_file.exists():
        print(f"[XFeat] 正在下载官方预训练权重 -> {ckpt_file}")
        urllib.request.urlretrieve(XFEAT_WEIGHTS_URL, ckpt_file)

    model = XFeatModel()
    state = torch.load(ckpt_file, map_location="cpu", weights_only=True)
    model.load_state_dict(state, strict=True)
    model.eval()

    dummy = torch.randn(1, 1, height, width, dtype=torch.float32)
    output_path.parent.mkdir(parents=True, exist_ok=True)

    torch.onnx.export(
        model,
        dummy,
        str(output_path),
        export_params=True,
        opset_version=17,
        do_constant_folding=True,
        input_names=["image"],
        output_names=["descriptors", "keypoints", "reliability"],
        dynamo=False,
    )
    verify_onnx(output_path, {"image": dummy.numpy()})
    print(f"[XFeat] 导出完成: {output_path} ({output_path.stat().st_size / 1024:.1f} KB)")


# ---------------------------------------------------------------------------
# 2. 轻量全局 VPR 模型 (MobileNetV3-Small + GeM + L2 Norm)
# ---------------------------------------------------------------------------


class GeM(nn.Module):
    def __init__(self, p: float = 3.0, eps: float = 1e-6) -> None:
        super().__init__()
        self.p = nn.Parameter(torch.ones(1) * p)
        self.eps = eps

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        return F.avg_pool2d(
            x.clamp(min=self.eps).pow(self.p), (x.size(-2), x.size(-1))
        ).pow(1.0 / self.p).flatten(1)


class MobileNetV3GeMVPR(nn.Module):
    def __init__(self, embed_dim: int = 256, pretrained: bool = True) -> None:
        super().__init__()
        from torchvision.models import MobileNet_V3_Small_Weights, mobilenet_v3_small

        weights = MobileNet_V3_Small_Weights.DEFAULT if pretrained else None
        backbone = mobilenet_v3_small(weights=weights)
        self.features = backbone.features
        self.gem = GeM(p=3.0)
        self.proj = nn.Linear(576, embed_dim, bias=False)
        # 确定性正交初始化投影层，即使未微调也能保留丰富通道判别力
        nn.init.orthogonal_(self.proj.weight)

    def forward(self, x: torch.Tensor) -> torch.Tensor:
        feat = self.features(x)
        pooled = self.gem(feat)
        emb = self.proj(pooled)
        return F.normalize(emb, p=2, dim=1)


def export_vpr(
    output_path: Path,
    embed_dim: int = 256,
    checkpoint_path: Path | None = None,
) -> None:
    model = MobileNetV3GeMVPR(embed_dim=embed_dim, pretrained=(checkpoint_path is None))
    if checkpoint_path is not None and checkpoint_path.exists():
        state = torch.load(checkpoint_path, map_location="cpu", weights_only=True)
        model.load_state_dict(state, strict=False)
    model.eval()

    dummy = torch.randn(1, 3, 224, 224, dtype=torch.float32)
    output_path.parent.mkdir(parents=True, exist_ok=True)
    torch.onnx.export(
        model,
        dummy,
        str(output_path),
        export_params=True,
        opset_version=17,
        do_constant_folding=True,
        input_names=["image"],
        output_names=["embedding"],
        dynamo=False,
    )
    verify_onnx(output_path, {"image": dummy.numpy()})
    print(f"[VPR] 导出完成: {output_path} ({output_path.stat().st_size / 1024:.1f} KB)")


def export_yolo(model_path: str, output_path: Path, imgsz: int = 640) -> None:
    try:
        from ultralytics import YOLO  # type: ignore
    except ImportError as exc:
        raise SystemExit("缺少 ultralytics，请执行: pip install ultralytics") from exc

    model = YOLO(model_path)
    exported = Path(model.export(format="onnx", imgsz=imgsz, simplify=True, opset=17))
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_bytes(exported.read_bytes())
    print(f"[YOLO] 导出完成: {output_path} ({output_path.stat().st_size / 1024:.1f} KB)")


def verify_onnx(onnx_path: Path, feed_dict: dict[str, np.ndarray]) -> None:
    import onnx
    import onnxruntime as ort

    model = onnx.load(str(onnx_path))
    onnx.checker.check_model(model)
    sess = ort.InferenceSession(str(onnx_path), providers=["CPUExecutionProvider"])
    outs = sess.run(None, feed_dict)
    shapes = [tuple(o.shape) for o in outs]
    print(f"[Verify] {onnx_path.name} OK -> outputs={shapes}")


def main() -> None:
    parser = argparse.ArgumentParser(description="导出 M5 端侧 ONNX 模型")
    parser.add_argument(
        "--target",
        choices=["all", "xfeat", "vpr", "yolo"],
        default="all",
        help="导出目标模型",
    )
    parser.add_argument(
        "--out-dir",
        default="android-app/app/src/main/assets/models",
        help="ONNX 输出目录",
    )
    parser.add_argument("--xfeat-width", type=int, default=480, help="XFeat 输入宽度 (需为32倍数)")
    parser.add_argument("--xfeat-height", type=int, default=352, help="XFeat 输入高度 (需为32倍数)")
    parser.add_argument("--xfeat-weights", type=Path, default=None, help="本地 xfeat.pt 路径")
    parser.add_argument("--vpr-ckpt", type=Path, default=None, help="微调后的 VPR 权重 .pt")
    parser.add_argument("--vpr-dim", type=int, default=256, help="VPR 输出描述子维度")
    parser.add_argument("--yolo-weights", default="yolo11n.pt", help="YOLO 权重路径")
    parser.add_argument("--yolo-imgsz", type=int, default=640, help="YOLO 输入分辨率")
    args = parser.parse_args()

    out_dir = Path(args.out_dir).resolve()
    if args.target in ("all", "xfeat"):
        export_xfeat(out_dir / "xfeat_m5.onnx", args.xfeat_width, args.xfeat_height, args.xfeat_weights)
    if args.target in ("all", "vpr"):
        export_vpr(out_dir / "vpr_mobilenetv3_gem.onnx", args.vpr_dim, args.vpr_ckpt)
    if args.target == "yolo":
        export_yolo(args.yolo_weights, out_dir / "yolo11n_landmarks.onnx", args.yolo_imgsz)


if __name__ == "__main__":
    main()
