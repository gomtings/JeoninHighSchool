"""D-FINE(굵은 클래스 13개)로 학습한 박스 검출기를 평가 세트(Open Images 검증 분할)로 평가하고, 현재 모델(YOLO26n-seg)과 비교한다.

재는 것
  1. 옷 4종(상의/아우터/하의/원피스): 사진에 그 카테고리의 정답 박스가 있을 때
       - presence 재현율: 검출기가 그 카테고리를 어디서든 찾았나 (현재 모델과 같은 방식이라 비교가 된다)
       - box 재현율: 정답 박스와 IoU 0.5 이상으로 겹치게 찾았나 (위치까지 맞았나)
  2. 소품 9종(신발/가방/모자/안경/시계/벨트/목걸이/스카프/장갑): 사진 전체를 프레임으로 넣었을 때 box 재현율
  3. 옷 없는 장면(음성): 점수 기준 이상의 검출이 하나라도 있으면 오탐
점수 기준(threshold)을 여러 개 훑어서 재현율과 오탐의 균형을 본다.

주의: 학습 데이터와 평가 데이터가 같은 Open Images라서 실제 폰 카메라 환경보다 낙관적이다.
현재 모델의 값은 evaluate.py 가 캐시한 YOLO 검출(features.pkl)을 쓰며, CLIP 확인(일반 물체 거르기) 없이 YOLO만의 값이다.

사용법: python evaluate_detector.py --dfine best_stg1.onnx [--features data/results/features.pkl]
필요 패키지: onnxruntime, numpy, Pillow
"""
import argparse
import json
import pickle
import sys
from collections import defaultdict
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
ROOT = Path(__file__).resolve().parents[2]
THRESHOLDS = (0.2, 0.3, 0.4, 0.5, 0.6)
CLOTHING = {"top": "상의", "outer": "아우터", "bottom": "하의", "dress": "원피스"}  # 굵은 클래스 -> 앱 카테고리
ITEMS = ("shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove")

parser = argparse.ArgumentParser()
parser.add_argument("--dfine", type=Path, required=True)
parser.add_argument("--data", type=Path, default=Path(__file__).parent / "data")
parser.add_argument("--classes", type=Path, default=ROOT / "tools/train/classes.json")
parser.add_argument("--features", type=Path, default=Path(__file__).parent / "data/results/features.pkl")
parser.add_argument("--size", type=int, default=416)
parser.add_argument("--cache", type=Path, help="검출 결과 캐시 (같은 모델로 기준값만 바꿔 다시 볼 때)")
parser.add_argument("--limit", type=int, default=0)
args = parser.parse_args()

spec = json.loads(args.classes.read_text(encoding="utf-8"))["classes"]
names = [c["name"] for c in spec]                                   # 클래스 번호 -> 굵은 클래스 이름
oi_to_coarse = {oi: c["name"] for c in spec for oi in c["openimages"]}  # Open Images 클래스 -> 굵은 클래스
app_to_coarse = {v: k for k, v in CLOTHING.items()}

session = ort.InferenceSession(str(args.dfine), providers=["CPUExecutionProvider"])


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


def detect(img):
    """[(클래스 이름, 점수, (x1, y1, x2, y2))] 같은 클래스끼리는 겹치는 중복(IoU 0.7)을 점수 높은 것만 남긴다."""
    w, h = img.size
    x = (np.asarray(img.resize((args.size, args.size), Image.BILINEAR), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    labels, boxes, scores = session.run(None, {"images": x, "orig_target_sizes": np.array([[w, h]], dtype=np.int64)})
    out = []
    for k in np.argsort(-scores[0]):
        score = float(scores[0][k])
        if score < min(THRESHOLDS):
            break
        cls = names[int(labels[0][k])]
        box = tuple(float(v) for v in boxes[0][k])
        if any(c == cls and iou(box, b) > 0.7 for c, _, b in out):
            continue
        out.append((cls, score, box))
    return out


manifest = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]
if args.limit:
    manifest = manifest[: args.limit]
cache = pickle.loads(args.cache.read_bytes()) if args.cache and args.cache.exists() else {}
for e in manifest:
    if e["id"] not in cache:
        cache[e["id"]] = detect(Image.open(args.data / e["file"]).convert("RGB"))
if args.cache:
    args.cache.write_bytes(pickle.dumps(cache))

# 현재 모델(YOLO)의 검출: evaluate.py 가 캐시한 {카테고리: 최고 점수}. 이미 앱의 임계값(0.5, 일부 0.6)이 적용돼 있다
yolo = pickle.loads(args.features.read_bytes()) if args.features.exists() else {}


def gt_boxes(e, wanted_group=None):
    w, h = e["width"], e["height"]
    out = []
    for b in e["boxes"]:
        coarse = oi_to_coarse.get(b["cls"])
        if coarse is None or (wanted_group and b["group"] != wanted_group):
            continue
        out.append((coarse, (b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h), b["area"]))
    return out


def pct(a, b):
    return f"{100 * a / b:5.1f}%" if b else "   -  "


# 1. 옷 4종
print("== 1. 옷 4종: 정답 박스(화면의 10% 이상)가 있는 사진에서 ==")
clothing = [e for e in manifest if e["kind"] == "clothing"]
truth = defaultdict(int)
presence = defaultdict(lambda: defaultdict(int))
located = defaultdict(lambda: defaultdict(int))
yolo_hit = defaultdict(int)
for e in clothing:
    gts = [(c, b) for c, b, area in gt_boxes(e, "clothing") if area >= 0.10]
    for coarse in {c for c, _ in gts}:
        truth[coarse] += 1
        if (e["id"], "full") in yolo and CLOTHING[coarse] in yolo[(e["id"], "full")][0]:
            yolo_hit[coarse] += 1
        for t in THRESHOLDS:
            dets = [(c, s, b) for c, s, b in cache[e["id"]] if s >= t and c == coarse]
            presence[t][coarse] += bool(dets)
            located[t][coarse] += any(iou(b, g) >= 0.5 for _, _, b in dets for c, g in gts if c == coarse)
total = sum(truth.values())
print(f"{'':10s} 현재 모델(YOLO, presence)  | D-FINE presence @점수기준 " + "  ".join(f"{t:.1f}" for t in THRESHOLDS))
for coarse in CLOTHING:
    print(f"{CLOTHING[coarse]:6s}({truth[coarse]:2d}장)   {pct(yolo_hit[coarse], truth[coarse]):>8s}               | " + "  ".join(f"{pct(presence[t][coarse], truth[coarse]):>5s}" for t in THRESHOLDS))
print(f"{'전체':8s}({total:3d}장)   {pct(sum(yolo_hit.values()), total):>8s}               | " + "  ".join(f"{pct(sum(presence[t].values()), total):>5s}" for t in THRESHOLDS))
print(f"{'':32s}  D-FINE box(IoU 0.5) 재현율 | " + "  ".join(f"{pct(sum(located[t].values()), total):>5s}" for t in THRESHOLDS))

# 2. 소품
print("\n== 2. 소품 9종: 사진 전체를 넣었을 때 box 재현율 (IoU 0.5). 정답 박스는 화면의 2% 이상 ==")
items = [e for e in manifest if e["kind"] == "item"]
n_item = defaultdict(int)
hit_item = defaultdict(lambda: defaultdict(int))
for e in items:
    gts = [(c, b) for c, b, area in gt_boxes(e, "item") if area >= 0.02]
    for coarse in {c for c, _ in gts}:
        n_item[coarse] += 1
        for t in THRESHOLDS:
            dets = [(c, s, b) for c, s, b in cache[e["id"]] if s >= t and c == coarse]
            hit_item[t][coarse] += any(iou(b, g) >= 0.5 for _, _, b in dets for c, g in gts if c == coarse)
print(f"{'클래스':10s} {'장수':>4s} | 점수기준 " + "  ".join(f"{t:.1f}" for t in THRESHOLDS))
for coarse in ITEMS:
    if n_item[coarse]:
        print(f"{coarse:10s} {n_item[coarse]:4d} |          " + "  ".join(f"{pct(hit_item[t][coarse], n_item[coarse]):>5s}" for t in THRESHOLDS))
n_all = sum(n_item.values())
print(f"{'전체':10s} {n_all:4d} |          " + "  ".join(f"{pct(sum(hit_item[t].values()), n_all):>5s}" for t in THRESHOLDS))

# 3. 음성
print("\n== 3. 옷 없는 장면의 오탐 (점수 기준 이상의 검출이 하나라도 있는 사진) ==")
print(f"{'':16s} 현재 모델(YOLO) | D-FINE @점수기준 " + "  ".join(f"{t:.1f}" for t in THRESHOLDS))
for kind, title in (("negative_hard", "책상/실내 장면"), ("negative", "일반 장면")):
    group = [e for e in manifest if e["kind"] == kind]
    y = sum(bool(yolo.get((e["id"], "full"), ({},))[0]) for e in group)
    d = {t: sum(any(s >= t for _, s, _ in cache[e["id"]]) for e in group) for t in THRESHOLDS}
    print(f"{title:12s}({len(group):2d}장) {pct(y, len(group)):>8s}       | " + "  ".join(f"{pct(d[t], len(group)):>5s}" for t in THRESHOLDS))
print("\n현재 모델(YOLO) 열은 CLIP 확인(일반 물체 거르기) 없이 YOLO만의 값이라, 실제 앱의 오탐보다 높다.")
