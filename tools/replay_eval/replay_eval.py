#!/usr/bin/env python3
"""
M4/M5 独立盲测离线回归评测器 (tools/replay_eval/replay_eval.py)

用途（对应 docs/acceptance-criteria.md 第 3 节）：
在 PC 端使用「建库帧（训练集）」与「独立盲测视频（测试集）」对比评估不同算法后端：
  - orb:        OpenCV CLAHE(2.5) + ORB(500) + RANSAC Homography (M2 基线)
  - orb_lowlight: 自适应暗光 Gamma + CLAHE(4.0) + 轻度降噪 + ORB (M5 暗光前处理)
  - vpr_onnx:   MobileNetV3-GeM / EigenPlaces ONNX 全局余弦相似度 (M5 VPR)
  - xfeat_onnx: XFeat 64-D 局部特征 + Mutual NN + RANSAC Homography (M5 XFeat)
  - hybrid:     ORB + 暗光增强 + VPR/XFeat 融合（暗光时自动加权深度特征）

输出量化统计表与 Markdown 评测报告（FP/FN、单帧 P50/P95 延迟、是否通过 Gate 3）。
"""

from __future__ import annotations

import argparse
import json
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Dict, List, Optional, Tuple

import cv2
import numpy as np


@dataclass
class KeyframeRef:
    landmark_id: str
    seq_idx: int
    command: str
    kp: List[cv2.KeyPoint]
    desc: Optional[np.ndarray]
    vpr_vec: Optional[np.ndarray] = None
    xfeat_pts: Optional[np.ndarray] = None
    xfeat_desc: Optional[np.ndarray] = None


def preprocess_lowlight(gray: np.ndarray) -> Tuple[np.ndarray, float]:
    mean_luma = float(np.mean(gray))
    if mean_luma < 45.0:
        gamma = 0.48
        clip = 4.2
        blur = True
    elif mean_luma < 90.0:
        gamma = 0.65
        clip = 3.2
        blur = False
    else:
        gamma = 1.0
        clip = 2.5
        blur = False

    work = gray
    if blur:
        work = cv2.GaussianBlur(work, (3, 3), 0)
    if abs(gamma - 1.0) > 1e-3:
        lut = np.array([((i / 255.0) ** gamma) * 255.0 for i in range(256)], dtype=np.uint8)
        work = cv2.LUT(work, lut)
    clahe = cv2.createCLAHE(clipLimit=clip, tileGridSize=(8, 8))
    return clahe.apply(work), mean_luma


def compute_vpr_embedding(sess, bgr: np.ndarray) -> np.ndarray:
    rgb = cv2.cvtColor(cv2.resize(bgr, (224, 224)), cv2.COLOR_BGR2RGB).astype(np.float32) / 255.0
    mean = np.array([0.485, 0.456, 0.406], dtype=np.float32)
    std = np.array([0.229, 0.224, 0.225], dtype=np.float32)
    chw = ((rgb - mean) / std).transpose(2, 0, 1)[None, ...]
    out = sess.run(None, {sess.get_inputs()[0].name: chw})[0][0]
    norm = float(np.linalg.norm(out)) + 1e-8
    return out / norm


def compute_xfeat_features(
    sess,
    gray_enhanced: np.ndarray,
    top_k: int = 400,
    width: int = 480,
    height: int = 352,
) -> Tuple[np.ndarray, np.ndarray]:
    resized = cv2.resize(gray_enhanced, (width, height)).astype(np.float32) / 255.0
    inp = resized[None, None, :, :]
    desc_map, kpt_logits, rel_map = sess.run(None, {sess.get_inputs()[0].name: inp})
    # desc_map: [1, 64, H/8, W/8], kpt_logits: [1, 65, H/8, W/8], rel_map: [1, 1, H/8, W/8]
    rel = rel_map[0, 0]
    desc = desc_map[0]  # [64, gh, gw]
    gh, gw = rel.shape
    flat_scores = rel.reshape(-1)
    k = min(top_k, flat_scores.size)
    top_idx = np.argpartition(flat_scores, -k)[-k:]
    top_idx = top_idx[np.argsort(-flat_scores[top_idx])]

    ys = top_idx // gw
    xs = top_idx % gw
    pts = np.stack([xs * 8.0 + 4.0, ys * 8.0 + 4.0], axis=1).astype(np.float32)
    vecs = desc[:, ys, xs].T.astype(np.float32)  # [k, 64]
    return pts, vecs


def orb_homography_inliers(
    orb: cv2.ORB,
    matcher: cv2.BFMatcher,
    query_gray: np.ndarray,
    ref_kp: List[cv2.KeyPoint],
    ref_desc: Optional[np.ndarray],
) -> int:
    if ref_desc is None or len(ref_kp) < 8:
        return 0
    q_kp, q_desc = orb.detectAndCompute(query_gray, None)
    if q_desc is None or len(q_kp) < 8:
        return 0
    knn = matcher.knnMatch(q_desc, ref_desc, k=2)
    good = [pair[0] for pair in knn if len(pair) == 2 and pair[0].distance < 0.75 * pair[1].distance]
    if len(good) < 8:
        return 0
    src = np.float32([q_kp[m.queryIdx].pt for m in good]).reshape(-1, 1, 2)
    dst = np.float32([ref_kp[m.trainIdx].pt for m in good]).reshape(-1, 1, 2)
    homography, mask = cv2.findHomography(src, dst, cv2.RANSAC, 5.0)
    if homography is None or mask is None:
        return 0
    return int(mask.ravel().sum())


def xfeat_homography_inliers(
    q_pts: np.ndarray,
    q_desc: np.ndarray,
    r_pts: np.ndarray,
    r_desc: np.ndarray,
    cos_thresh: float = 0.80,
) -> int:
    if len(q_pts) < 8 or len(r_pts) < 8:
        return 0
    sim = q_desc @ r_desc.T  # [Nq, Nr]
    q2r = np.argmax(sim, axis=1)
    r2q = np.argmax(sim, axis=0)
    good_q = [qi for qi, ri in enumerate(q2r) if r2q[ri] == qi and sim[qi, ri] >= cos_thresh]
    if len(good_q) < 8:
        return 0
    src = q_pts[good_q].reshape(-1, 1, 2)
    dst = r_pts[q2r[good_q]].reshape(-1, 1, 2)
    homography, mask = cv2.findHomography(src, dst, cv2.RANSAC, 6.0)
    if homography is None or mask is None:
        return 0
    return int(mask.ravel().sum())


def load_gallery_from_video(
    video_path: Path,
    labels_path: Path,
    orb: cv2.ORB,
    vpr_sess,
    xfeat_sess,
    lowlight_pre: bool,
) -> List[KeyframeRef]:
    labels = json.loads(labels_path.read_text(encoding="utf-8"))
    if isinstance(labels, dict):
        labels = labels.get("labels", [])
    cap = cv2.VideoCapture(str(video_path))
    if not cap.isOpened():
        raise SystemExit(f"无法打开建库视频: {video_path}")
    fps = cap.get(cv2.CAP_PROP_FPS) or 30.0
    gallery: List[KeyframeRef] = []
    try:
        for idx, item in enumerate(sorted(labels, key=lambda x: float(x.get("videoSeconds") or 0.0))):
            sec = float(item.get("videoSeconds") or 0.0)
            cap.set(cv2.CAP_PROP_POS_FRAMES, int(round(sec * fps)))
            ok, bgr = cap.read()
            if not ok:
                continue
            resized = cv2.resize(bgr, (480, int(round(bgr.shape[0] * 480 / bgr.shape[1]))))
            gray = cv2.cvtColor(resized, cv2.COLOR_BGR2GRAY)
            proc, _ = preprocess_lowlight(gray) if lowlight_pre else (
                cv2.createCLAHE(2.5, (8, 8)).apply(gray),
                float(np.mean(gray)),
            )
            kp, desc = orb.detectAndCompute(proc, None)
            vpr_vec = compute_vpr_embedding(vpr_sess, bgr) if vpr_sess is not None else None
            xf_pts, xf_desc = compute_xfeat_features(xfeat_sess, proc) if xfeat_sess is not None else (None, None)
            gallery.append(
                KeyframeRef(
                    landmark_id=str(item.get("landmark_note") or f"lm_{idx}"),
                    seq_idx=idx,
                    command=str(item.get("command") or "NONE"),
                    kp=kp,
                    desc=desc,
                    vpr_vec=vpr_vec,
                    xfeat_pts=xf_pts,
                    xfeat_desc=xf_desc,
                )
            )
    finally:
        cap.release()
    return gallery


def evaluate_video(
    blind_video: Path,
    gallery: List[KeyframeRef],
    mode: str,
    expect_positive: bool,
    vpr_sess,
    xfeat_sess,
    sample_fps: float = 5.0,
) -> Dict[str, object]:
    orb = cv2.ORB_create(500)
    matcher = cv2.BFMatcher(cv2.NORM_HAMMING)
    cap = cv2.VideoCapture(str(blind_video))
    if not cap.isOpened():
        raise SystemExit(f"无法打开盲测视频: {blind_video}")

    fps = cap.get(cv2.CAP_PROP_FPS) or 30.0
    step = max(1, int(round(fps / sample_fps)))
    latencies_ms: List[float] = []
    hits = 0
    frames_eval = 0
    frame_idx = 0
    luma_sum = 0.0

    try:
        while True:
            ok, bgr = cap.read()
            if not ok:
                break
            if frame_idx % step != 0:
                frame_idx += 1
                continue
            t0 = time.perf_counter()
            resized = cv2.resize(bgr, (480, int(round(bgr.shape[0] * 480 / bgr.shape[1]))))
            gray = cv2.cvtColor(resized, cv2.COLOR_BGR2GRAY)
            if mode == "orb":
                proc = cv2.createCLAHE(2.5, (8, 8)).apply(gray)
                mean_luma = float(np.mean(gray))
            else:
                proc, mean_luma = preprocess_lowlight(gray)
            luma_sum += mean_luma

            matched_any = False
            if mode in ("orb", "orb_lowlight", "hybrid"):
                best_inliers = max(
                    (orb_homography_inliers(orb, matcher, proc, ref.kp, ref.desc) for ref in gallery),
                    default=0,
                )
                if best_inliers >= 10:
                    matched_any = True

            if not matched_any and mode in ("vpr_onnx", "hybrid") and vpr_sess is not None:
                q_emb = compute_vpr_embedding(vpr_sess, bgr)
                best_cos = max(
                    (float(q_emb @ ref.vpr_vec) for ref in gallery if ref.vpr_vec is not None),
                    default=0.0,
                )
                thresh = 0.78 if mean_luma < 85.0 else 0.84
                if best_cos >= thresh:
                    matched_any = True

            if not matched_any and mode in ("xfeat_onnx", "hybrid") and xfeat_sess is not None:
                q_pts, q_desc = compute_xfeat_features(xfeat_sess, proc)
                best_xf = max(
                    (
                        xfeat_homography_inliers(q_pts, q_desc, ref.xfeat_pts, ref.xfeat_desc)
                        for ref in gallery
                        if ref.xfeat_pts is not None and ref.xfeat_desc is not None
                    ),
                    default=0,
                )
                if best_xf >= 12:
                    matched_any = True

            latencies_ms.append((time.perf_counter() - t0) * 1000.0)
            if matched_any:
                hits += 1
            frames_eval += 1
            frame_idx += 1
    finally:
        cap.release()

    p50 = float(np.percentile(latencies_ms, 50)) if latencies_ms else 0.0
    p95 = float(np.percentile(latencies_ms, 95)) if latencies_ms else 0.0
    fp = hits if not expect_positive else 0
    fn = 1 if (expect_positive and hits < 2) else 0
    return {
        "mode": mode,
        "frames_evaluated": frames_eval,
        "avg_luma": round(luma_sum / max(1, frames_eval), 1),
        "hits": hits,
        "false_positives": fp,
        "false_negatives": fn,
        "latency_p50_ms": round(p50, 2),
        "latency_p95_ms": round(p95, 2),
        "passed": (fp == 0 and fn == 0),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="M4/M5 独立盲测回归评测")
    parser.add_argument("--gallery-video", type=Path, required=True, help="建库参考视频")
    parser.add_argument("--gallery-labels", type=Path, required=True, help="建库标注 JSON")
    parser.add_argument("--blind-video", type=Path, required=True, help="独立盲测视频")
    parser.add_argument("--expect-positive", action="store_true", help="盲测视频应正向命中（不传则视为负样本/反向）")
    parser.add_argument("--vpr-onnx", type=Path, default=None, help="VPR ONNX 模型路径")
    parser.add_argument("--xfeat-onnx", type=Path, default=None, help="XFeat ONNX 模型路径")
    parser.add_argument("--modes", nargs="+", default=["orb", "orb_lowlight", "hybrid"], help="对比评测模式列表")
    args = parser.parse_args()

    vpr_sess = None
    xfeat_sess = None
    if args.vpr_onnx or args.xfeat_onnx:
        import onnxruntime as ort

        if args.vpr_onnx and args.vpr_onnx.exists():
            vpr_sess = ort.InferenceSession(str(args.vpr_onnx), providers=["CPUExecutionProvider"])
        if args.xfeat_onnx and args.xfeat_onnx.exists():
            xfeat_sess = ort.InferenceSession(str(args.xfeat_onnx), providers=["CPUExecutionProvider"])

    orb = cv2.ORB_create(500)
    results = []
    for mode in args.modes:
        gallery = load_gallery_from_video(
            args.gallery_video,
            args.gallery_labels,
            orb,
            vpr_sess,
            xfeat_sess,
            lowlight_pre=(mode != "orb"),
        )
        res = evaluate_video(args.blind_video, gallery, mode, args.expect_positive, vpr_sess, xfeat_sess)
        results.append(res)

    print(json.dumps(results, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
