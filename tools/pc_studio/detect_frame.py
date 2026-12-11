"""Run the bundled Ultralytics ONNX models against one playback frame."""

import ast
import json
from functools import lru_cache
from io import BytesIO
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]
MODEL_DIR = REPO_ROOT / "android-app/app/src/main/assets/models"
MODELS = {
    "coco": ("yolo11n_landmarks.onnx", 0.38),
    "tt100k": ("yolo_tt100k.onnx", 0.35),
}
INPUT_SIZE = 640
MAX_DETECTIONS = 12


@lru_cache(maxsize=len(MODELS))
def load_model(key):
    import onnxruntime as ort

    filename, _ = MODELS[key]
    path = MODEL_DIR / filename
    if not path.is_file():
        raise FileNotFoundError(f"缺少模型 {filename}，请从完整项目目录启动工作台")
    options = ort.SessionOptions()
    options.intra_op_num_threads = 2
    options.enable_cpu_mem_arena = False
    options.enable_mem_pattern = False
    model = ort.InferenceSession(str(path), sess_options=options, providers=["CPUExecutionProvider"])
    names = ast.literal_eval(model.get_modelmeta().custom_metadata_map["names"])
    if key == "coco":
        catalog = REPO_ROOT / "datasets/catalog/coco_road_classes.json"
        if catalog.is_file():
            names.update({item["id"]: item["zh"] for item in json.loads(catalog.read_text(encoding="utf-8"))["classes"]})
    return model, names


def suppress(boxes, scores, classes):
    import numpy as np

    remaining = scores.argsort()[::-1]
    kept = []
    areas = (boxes[:, 2:] - boxes[:, :2]).prod(axis=1)
    while remaining.size and len(kept) < MAX_DETECTIONS:
        best, remaining = remaining[0], remaining[1:]
        kept.append(best)
        overlap = np.minimum(boxes[best, 2:], boxes[remaining, 2:]) - np.maximum(boxes[best, :2], boxes[remaining, :2])
        intersections = overlap.clip(min=0).prod(axis=1)
        iou = intersections / (areas[best] + areas[remaining] - intersections)
        remaining = remaining[(classes[remaining] != classes[best]) | (iou <= 0.45)]
    return kept


def detect_frame(jpeg, key):
    import numpy as np
    from PIL import Image

    with Image.open(BytesIO(jpeg), formats=("JPEG",)) as frame:
        if frame.size != (INPUT_SIZE, INPUT_SIZE):
            raise ValueError("识别帧必须为 640 × 640 JPEG")
        # Use three identical grayscale planes, as in the Android detector.
        plane = np.asarray(frame.convert("L"), dtype=np.float32) / 255
    tensor = np.repeat(plane[None, None, :, :], 3, axis=1)
    model, names = load_model(key)
    output, = model.run(None, {model.get_inputs()[0].name: tensor})
    rows = output[0].T
    classes = rows[:, 4:].argmax(axis=1)
    scores = rows[np.arange(len(rows)), 4 + classes]
    selected = np.isfinite(rows[:, :4]).all(axis=1) & (scores > MODELS[key][1])
    coords = rows[selected, :4] / INPUT_SIZE
    scores, classes = scores[selected], classes[selected]
    half_size = coords[:, 2:] / 2
    boxes = np.concatenate((coords[:, :2] - half_size, coords[:, :2] + half_size), axis=1).clip(0, 1)
    valid = (boxes[:, 2:] > boxes[:, :2]).all(axis=1)
    boxes, scores, classes = boxes[valid], scores[valid], classes[valid]

    return [
        {
            "label": names[int(classes[i])],
            "confidence": round(float(scores[i]), 3),
            "box": boxes[i].tolist(),
        }
        for i in suppress(boxes, scores, classes)
    ]
