"""클래스별 점수 임계값을 바꿔 가며 재현율/정밀도/빈 장면 오탐을 본다 (검출 캐시만 사용, 모델을 다시 돌리지 않는다).
- 재현율: 정답 박스(IoU 0.5) 중 찾은 비율. 정밀도: 검출 중 정답과 맞은 비율. Open Images 라벨은 부분적이라 정밀도는 낮게 나온다 (임계값끼리의 비교용).
- 빈 장면 오탐: kind 가 negative* 인 사진(옷/소품이 없는 사진) 중 그 클래스가 임계값 이상으로 검출된 사진 수. 정답 누락의 영향이 없는 오탐 지표.
- 앱은 클래스(카테고리)마다 점수 최고 하나만 쓰므로, 사진당 클래스별 최고 점수 검출만 센다 (앱과 같은 방식).
사용법: python threshold_sweep.py data_b/results/dfine_v3_dets.pkl [--data data_b] [--min-area 0.0]"""
import argparse, json, pickle, sys
from collections import defaultdict
from pathlib import Path
import numpy as np

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).parent; ROOT = HERE.parents[1]
ap = argparse.ArgumentParser()
ap.add_argument("cache", type=Path)
ap.add_argument("--data", type=Path, default=HERE / "data_b")
ap.add_argument("--min-area", type=float, default=0.0, help="이 비율보다 작은 정답 박스는 제외")
args = ap.parse_args()

spec = json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]
names = [c["name"] for c in spec]
oi = {o: c["name"] for c in spec for o in c["openimages"]}
dets = pickle.loads(args.cache.read_bytes())
man = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]
THR = [0.3, 0.35, 0.4, 0.45, 0.5, 0.55, 0.6, 0.7]


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0])); iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1])); i = ix * iy
    u = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - i
    return i / u if u > 0 else 0.0


# 클래스별: 사진마다 (정답 박스들, 최고 점수 검출 하나)와, 빈 장면에서의 최고 점수
gt_n = defaultdict(int)
per = defaultdict(list)       # 클래스 -> [(사진의 정답 박스 수, 점수, 최고 검출이 정답과 맞는지)]
neg_max = defaultdict(list)   # 클래스 -> 빈 장면별 최고 점수
n_neg = 0
for e in man:
    w, h = e["width"], e["height"]
    boxes = defaultdict(list)
    for b in e["boxes"]:
        c = oi.get(b["cls"])
        if c and b["area"] >= args.min_area:
            boxes[c].append((b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h))
    for c, v in boxes.items():
        gt_n[c] += len(v)
    d = dets.get(e["id"], [])
    if e["kind"].startswith("negative"):
        n_neg += 1
        for c in names:
            s = [x[1] for x in d if x[0] == c]
            neg_max[c].append(max(s) if s else 0.0)
        continue
    for c in names:
        cand = sorted((x for x in d if x[0] == c), key=lambda x: -x[1])
        if not cand and not boxes.get(c):
            continue
        if cand:
            best = cand[0]
            hit = any(iou(best[2], g) >= 0.5 for g in boxes.get(c, []))
            per[c].append((len(boxes.get(c, [])), best[1], hit, [x for x in cand]))
        else:
            per[c].append((len(boxes.get(c, [])), 0.0, False, []))

print(f"빈 장면 {n_neg}장. 정답 박스는 최소 면적 {args.min_area:.0%} 이상. 사진당 클래스별 최고 점수 검출 하나만 센다 (앱과 같은 방식)\n")
for c in names:
    rows = per[c]
    n_img = sum(1 for r in rows if r[0] > 0)
    if n_img == 0:
        continue
    print(f"[{c}] 정답이 있는 사진 {n_img}장 (박스 {gt_n[c]}개)")
    print("  임계값  재현율(사진 단위)  정밀도  F1    빈 장면 오탐")
    best_f1, best_t = -1, None
    for t in THR:
        tp = fp = 0
        found = 0
        for g, s, hit, cand in rows:
            if s >= t:
                if hit:
                    tp += 1
                else:
                    fp += 1
            if g > 0 and s >= t and hit:
                found += 1
        rec = found / n_img
        prec = tp / (tp + fp) if tp + fp else 0
        f1 = 2 * prec * rec / (prec + rec) if prec + rec else 0
        nfp = sum(1 for s in neg_max[c] if s >= t)
        mark = ""
        if f1 > best_f1:
            best_f1, best_t = f1, t
        print(f"  {t:.2f}   {rec:6.1%}           {prec:6.1%}  {f1:.3f}  {nfp:2d}/{n_neg}")
    print(f"  → F1이 가장 높은 임계값: {best_t}\n")
