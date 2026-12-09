"""D-FINE 검출 캐시와 평가 세트 정답으로 클래스별 AP를 계산한다.

evaluate_detector.py 가 만든 캐시(data/results/dfine_v3_dets.pkl)를 그대로 쓴다. 모델을 다시 돌리지 않는다.
- AP50, AP50:95: 클래스별로 모든 사진의 검출을 점수 순으로 모아 계산한다 (COCO와 같은 101점 보간).
- 정답은 평가 세트 박스 중 굵은 클래스에 매핑되는 것 전부 (작은 박스 포함). Open Images 라벨은 부분적이라 AP가 실제보다 낮게 나온다.
- 캐시는 점수 0.2 이상만 담고 있어서, 낮은 점수 구간의 재현율은 빠져 있다 (AP가 조금 낮게 나올 수 있다).
사용법: python per_class_ap.py --cache data/results/dfine_v3_dets.pkl [--cache2 data/results/dfine_v2_dets.pkl]
"""
import argparse
import json
import pickle
import sys
from collections import defaultdict
from pathlib import Path

import numpy as np

sys.stdout.reconfigure(encoding="utf-8")
ROOT = Path(__file__).resolve().parents[2]

parser = argparse.ArgumentParser()
parser.add_argument("--cache", type=Path, required=True)
parser.add_argument("--cache2", type=Path, help="비교할 두 번째 캐시 (예: 이전 버전)")
parser.add_argument("--data", type=Path, default=Path(__file__).parent / "data")
parser.add_argument("--classes", type=Path, default=ROOT / "tools/train/classes.json")
args = parser.parse_args()

spec = json.loads(args.classes.read_text(encoding="utf-8"))["classes"]
names = [c["name"] for c in spec]
oi_to_coarse = {oi: c["name"] for c in spec for oi in c["openimages"]}
manifest = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]
IOUS = np.arange(0.5, 0.96, 0.05)


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


def ground_truth():
    gt = defaultdict(lambda: defaultdict(list))  # 클래스 -> 사진 id -> [박스]
    for e in manifest:
        w, h = e["width"], e["height"]
        for b in e["boxes"]:
            coarse = oi_to_coarse.get(b["cls"])
            if coarse:
                gt[coarse][e["id"]].append((b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h))
    return gt


def average_precision(dets, gts, thr):
    """dets: [(점수, 사진 id, 박스)], gts: 사진 id -> [박스]. 101점 보간 AP."""
    n_gt = sum(len(v) for v in gts.values())
    if n_gt == 0:
        return float("nan")
    used = {k: [False] * len(v) for k, v in gts.items()}
    tp = []
    for score, img, box in sorted(dets, key=lambda d: -d[0]):
        best, best_j = 0.0, -1
        for j, g in enumerate(gts.get(img, [])):
            if used[img][j]:
                continue
            o = iou(box, g)
            if o > best:
                best, best_j = o, j
        if best >= thr:
            used[img][best_j] = True
            tp.append(1)
        else:
            tp.append(0)
    tp = np.array(tp)
    if len(tp) == 0:
        return 0.0
    ctp = np.cumsum(tp)
    cfp = np.cumsum(1 - tp)
    recall = ctp / n_gt
    precision = ctp / (ctp + cfp)
    precision = np.maximum.accumulate(precision[::-1])[::-1]
    ap = 0.0
    for r in np.linspace(0, 1, 101):
        idx = np.searchsorted(recall, r, side="left")
        ap += precision[idx] if idx < len(precision) else 0.0
    return ap / 101


def evaluate(cache_path):
    cache = pickle.loads(cache_path.read_bytes())
    gt = ground_truth()
    result = {}
    for cls in names:
        dets = [(s, img, b) for img, ds in cache.items() for c, s, b in ds if c == cls]
        aps = [average_precision(dets, gt[cls], t) for t in IOUS]
        n_gt = sum(len(v) for v in gt[cls].values())
        n_hit = 0  # 점수 0.5 이상, IoU 0.5로 맞춘 정답 수
        for img, boxes in gt[cls].items():
            ds = [b for c, s, b in cache.get(img, []) if c == cls and s >= 0.5]
            n_hit += sum(any(iou(d, g) >= 0.5 for d in ds) for g in boxes)
        n_fp_img = sum(1 for img, ds in cache.items() if img not in gt[cls] and any(c == cls and s >= 0.5 for c, s, b in ds))
        result[cls] = (n_gt, aps[0], float(np.nanmean(aps)), n_hit / n_gt if n_gt else float("nan"), n_fp_img)
    return result


r1 = evaluate(args.cache)
r2 = evaluate(args.cache2) if args.cache2 else None
head = f"{'클래스':9s}{'정답':>5s} | {'AP50':>6s} {'AP50:95':>8s} {'재현율@0.5':>10s} {'정답없는 사진 검출':>16s}"
print(f"== {args.cache.name} ==")
print(head)
for cls in names:
    n, a50, a, rec, fp = r1[cls]
    print(f"{cls:9s}{n:5d} | {a50:6.3f} {a:8.3f} {rec:10.1%} {fp:16d}")
mean = lambda r, i: float(np.nanmean([v[i] for v in r.values()]))
print(f"{'평균':9s}{'':5s} | {mean(r1, 1):6.3f} {mean(r1, 2):8.3f}")
if r2:
    print(f"\n== 변화 ({args.cache.name} - {args.cache2.name}) ==")
    print(f"{'클래스':9s}| {'AP50':>7s} {'AP50:95':>8s} {'재현율@0.5':>10s}")
    for cls in names:
        print(f"{cls:9s}| {r1[cls][1] - r2[cls][1]:+7.3f} {r1[cls][2] - r2[cls][2]:+8.3f} {r1[cls][3] - r2[cls][3]:+10.1%}")
    print(f"{'평균':9s}| {mean(r1, 1) - mean(r2, 1):+7.3f} {mean(r1, 2) - mean(r2, 2):+8.3f}")
