"""학습 라벨과 모델 검출이 어긋나는 사진을 골라낸다 (라벨 검토 후보).

v3 모델을 학습 사진 전체에 돌리고(결과는 캐시), 아래 두 경우를 모은다.
  missing : 모델이 점수 --hi 이상으로 찾았는데 같은 클래스 정답과 IoU 0.3 이상 겹치지 않는 박스 (라벨이 빠졌을 가능성)
  weak    : 정답 박스인데 모델이 같은 클래스로 점수 0.2 이상, IoU 0.5 이상으로 못 찾은 박스 (박스가 틀렸거나 애매한 물체일 가능성)
결과: data/review/candidates.json  (사진마다 정답, 검출, 불일치 목록)

사용법: python find_label_gaps.py --model dfine_n_fashion_v3.onnx --data data
"""
import argparse
import json
import pickle
import sys
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
NAMES = ["top", "outer", "bottom", "dress", "shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove"]

parser = argparse.ArgumentParser()
parser.add_argument("--model", type=Path, default=Path(__file__).parent / "dfine_n_fashion_v3.onnx")
parser.add_argument("--data", type=Path, default=Path(__file__).parent / "data")
parser.add_argument("--split", default="train")
parser.add_argument("--hi", type=float, default=0.5)
parser.add_argument("--size", type=int, default=416)
parser.add_argument("--limit", type=int, default=0)
args = parser.parse_args()


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


session = ort.InferenceSession(str(args.model), providers=["CPUExecutionProvider"])


def detect(img):
    w, h = img.size
    x = (np.asarray(img.resize((args.size, args.size), Image.BILINEAR), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    labels, boxes, scores = session.run(None, {"images": x, "orig_target_sizes": np.array([[w, h]], dtype=np.int64)})
    out = []
    for k in np.argsort(-scores[0]):
        s = float(scores[0][k])
        if s < 0.2:
            break
        cls = NAMES[int(labels[0][k])]
        box = tuple(float(v) for v in boxes[0][k])
        if any(c == cls and iou(box, b) > 0.7 for c, _, b in out):
            continue
        out.append((cls, s, box))
    return out


img_dir = args.data / "images" / args.split
lbl_dir = args.data / "labels" / args.split
files = sorted(img_dir.glob("*.jpg"))
if args.limit:
    files = files[: args.limit]
review = args.data / "review"
review.mkdir(exist_ok=True)
cache_path = review / f"dets_{args.split}.pkl"
cache = pickle.loads(cache_path.read_bytes()) if cache_path.exists() else {}
for i, f in enumerate(files):
    if f.stem not in cache:
        cache[f.stem] = detect(Image.open(f).convert("RGB"))
    if (i + 1) % 1000 == 0:
        print(f"{i + 1}/{len(files)}", flush=True)
        cache_path.write_bytes(pickle.dumps(cache))
cache_path.write_bytes(pickle.dumps(cache))

out = {}
for f in files:
    w, h = Image.open(f).size
    gt = []
    lf = lbl_dir / f"{f.stem}.txt"
    if lf.exists():
        for line in lf.read_text().split():
            pass
        for line in lf.read_text().splitlines():
            c, cx, cy, bw, bh = line.split()
            cx, cy, bw, bh = float(cx) * w, float(cy) * h, float(bw) * w, float(bh) * h
            gt.append((NAMES[int(c)], (cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2)))
    dets = cache[f.stem]
    missing = [(c, s, b) for c, s, b in dets if s >= args.hi and not any(g == c and iou(b, gb) >= 0.3 for g, gb in gt)]
    weak = [(g, gb) for g, gb in gt if not any(c == g and iou(b, gb) >= 0.5 for c, s, b in dets)]
    if missing or weak:
        out[f.stem] = {"w": w, "h": h, "gt": gt, "dets": [d for d in dets if d[1] >= 0.3], "missing": missing, "weak": weak}
(review / "candidates.json").write_text(json.dumps(out, ensure_ascii=False), encoding="utf-8")

n_missing = sum(len(v["missing"]) for v in out.values())
n_weak = sum(len(v["weak"]) for v in out.values())
print(f"사진 {len(files)}장 중 검토 후보 {len(out)}장 (빠진 라벨 후보 {n_missing}개, 의심스러운 정답 {n_weak}개)")
by_cls = {}
for v in out.values():
    for c, _, _ in v["missing"]:
        by_cls.setdefault(c, [0, 0])[0] += 1
    for c, _ in v["weak"]:
        by_cls.setdefault(c, [0, 0])[1] += 1
for c in NAMES:
    if c in by_cls:
        print(f"  {c:9s} 빠진 라벨 후보 {by_cls[c][0]:5d}   의심스러운 정답 {by_cls[c][1]:5d}")
