# 道路交通与常见物品数据集导入 & 自动预标注工具链

为减轻「每段视频全部人工手打标」的负担，本目录提供：
1. **外部开源 YOLO / COCO 道路数据集一键转换导入**（零第三方依赖 `import_dataset.py`）；
2. **手机录屏视频 YOLO11n 自动抽帧预标注**（`auto_prelabel.py`）。

---

## 1. 推荐开源数据集（道路交通 / 中国标志 / 常见目标）

| 数据集 | 覆盖内容 | 推荐用途 | 获取方式 |
| :--- | :--- | :--- | :--- |
| **TT100K（清华-腾讯）** | 中国大陆真实街景交通标志（左转/右转/直行/限速/禁令/让行等 45+ 常用类） | **首选**：直接匹配国内小区/公司路口标志 | https://cg.cs.tsinghua.edu.cn/traffic-sign/ |
| **COCO 2017** | 80 类常见物体（含车辆、行人、红绿灯、停车牌、消防栓等道路核心类） | 常见物品与道路参与者预标注、过滤通用目标 | https://cocodataset.org/ |
| **BDD100K** | 10 万段行车记录仪视频（含白天/夜晚/雨雪/城区道路目标框与车道线） | 车载记录仪视角、昼夜泛化训练 | https://bdd-data.berkeley.edu/ |
| **Mapillary Traffic Signs (MTSD)** | 全球超大规模街景交通标志（含转弯/车道指示） | 扩充复杂光照下的交通标志检测 | https://www.mapillary.com/dataset/trafficsign |
| **GTSDB / GTSRB** | 德国交通标志检测与分类基准 | 轻量模型（如 ESP32-P4 YOLO）快速验证 | https://benchmark.ini.rub.de/ |

> 本仓库已在 [`datasets/catalog/`](../../datasets/catalog/) 中预置好 **COCO 80 类道路映射**（`coco_road_classes.json`）和 **TT100K 中国交通标志映射**（`tt100k_cn_signs.json`）。

---

## 2. 将外部 YOLO / COCO 数据集转换为 App 可导入 JSON

```bash
# 1. 导入 YOLO 格式数据集（目录含 classes.txt 与 labels/*.txt）
python3 tools/dataset_hub/import_dataset.py \
  --format yolo \
  --input datasets/samples/yolo_road_demo \
  --output datasets/samples/tsl_road_prelabels.json \
  --route-id home_east \
  --approach 南向北 \
  --road-only

# 2. 导入 COCO instances_val2017.json（仅保留道路交通相关目标）
python3 tools/dataset_hub/import_dataset.py \
  --format coco \
  --input /path/to/instances_val2017.json \
  --output ./coco_road_prelabels.json \
  --road-only
```

转换出来的 JSON 可直接通过 `adb push` 放进手机 `Download/` 目录，在 App **「标注」** 页点击 **「导入预标注 JSON」** 即可加载复核，再一键提取 ORB 关键帧发布！

---

## 3. 对手机录屏视频自动跑 YOLO 预标注（省去手工找帧）

```bash
pip install -r tools/dataset_hub/requirements.txt
python3 tools/dataset_hub/auto_prelabel.py \
  --video /path/to/video.mp4 \
  --output-dir ./prelabel_out \
  --route-id company_b2_east \
  --approach 进地库
```

脚本会每隔 1 秒抽帧识别一次路标、车辆、红绿灯等目标，输出 `prelabels.json`（导进手机 App 核对改下方向即可）和 `yolo_labels/*.txt`（可直接导进 CVAT/Label Studio 继续精修训练）。
