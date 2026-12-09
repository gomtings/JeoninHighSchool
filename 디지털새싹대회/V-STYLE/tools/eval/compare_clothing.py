"""YOLO(DeepFashion2)와 D-FINE을 옷 4종에서 같은 기준으로 비교한다 (evaluate_detector.py 보완).

evaluate_detector.py 에서 비교가 불공평했던 두 가지를 바로잡는다.
  1. YOLO의 box 재현율: 기존 표에는 presence 만 있었다. 여기서는 YOLO 박스도 뽑아 IoU 0.5 로 잰다.
  2. 오탐: D-FINE의 오탐에는 시계/장갑 같은 소품 클래스가 섞여 있었다. 여기서는 옷 4종 클래스만 센다.

YOLO는 앱과 같은 기준을 쓴다 (신뢰도 0.5, 아우터 등 일부 클래스 0.6).
사용법: python compare_clothing.py --dfine-cache data/results/dfine_v2_dets.pkl [--dfine-cache-v1 data/results/dfine_v1_dets.pkl]
D-FINE 검출 캐시는 evaluate_detector.py --cache 가 만든 것을 그대로 쓴다.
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
YOLO_INPUT = 416
CONFIDENCE = 0.5
STRICT = {2: 0.6, 4: 0.6, 5: 0.6}
CATEGORY = {0: "상의", 1: "상의", 2: "아우터", 3: "아우터", 4: "상의", 5: "상의", 6: "하의", 7: "하의", 8: "하의",
            9: "원피스", 10: "원피스", 11: "원피스", 12: "원피스"}
CLOTHING = {"top": "상의", "outer": "아우터", "bottom": "하의", "dress": "원피스"}
THRESHOLDS = (0.4, 0.5, 0.6)

parser = argparse.ArgumentParser()
parser.add_argument("--yolo", type=Path, default=ROOT / "tools/detector/deepfashion2.onnx")
parser.add_argument("--data", type=Path, default=Path(__file__).parent / "data")
parser.add_argument("--classes", type=Path, default=ROOT / "tools/train/classes.json")
parser.add_argument("--dfine-cache", type=Path, required=True)
parser.add_argument("--dfine-cache-v1", type=Path)
parser.add_argument("--yolo-cache", type=Path, default=Path(__file__).parent / "data/results/yolo_boxes.pkl")
args = parser.parse_args()

spec = json.loads(args.classes.read_text(encoding="utf-8"))["classes"]
oi_to_coarse = {oi: c["name"] for c in spec for oi in c["openimages"]}
manifest = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]
dfine = {"v2": pickle.loads(args.dfine_cache.read_bytes())}
if args.dfine_cache_v1:
    dfine["v1"] = pickle.loads(args.dfine_cache_v1.read_bytes())


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


def yolo_detect(session, img):
    """[(앱 카테고리, 점수, 원본 좌표 박스)] 앱과 같은 letterbox 416, 신뢰도 기준. 같은 카테고리의 중복도 그대로 둔다."""
    w, h = img.size
    scale = min(YOLO_INPUT / w, YOLO_INPUT / h)
    nw, nh = round(w * scale), round(h * scale)
    px, py = int(round((YOLO_INPUT - w * scale) / 2)), int(round((YOLO_INPUT - h * scale) / 2))
    canvas = Image.new("RGB", (YOLO_INPUT, YOLO_INPUT), (114, 114, 114))
    canvas.paste(img.resize((nw, nh), Image.BILINEAR), (px, py))
    x = (np.asarray(canvas, dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    det = session.run(None, {session.get_inputs()[0].name: x})[0][0]
    out = []
    for row in det:
        score, cls = float(row[4]), int(row[5])
        if score < CONFIDENCE or score < STRICT.get(cls, CONFIDENCE) or cls not in CATEGORY:
            continue
        x1, y1, x2, y2 = (float(v) for v in row[:4])   # xyxy, letterbox 좌표
        box = ((x1 - px) / scale, (y1 - py) / scale, (x2 - px) / scale, (y2 - py) / scale)
        out.append((CATEGORY[cls], score, box))
    return out


if args.yolo_cache.exists():
    yolo = pickle.loads(args.yolo_cache.read_bytes())
else:
    session = ort.InferenceSession(str(args.yolo), providers=["CPUExecutionProvider"])
    yolo = {}
    for e in manifest:
        if e["kind"] in ("clothing", "negative", "negative_hard"):
            yolo[e["id"]] = yolo_detect(session, Image.open(args.data / e["file"]).convert("RGB"))
    args.yolo_cache.write_bytes(pickle.dumps(yolo))


def gts_of(e):
    w, h = e["width"], e["height"]
    out = []
    for b in e["boxes"]:
        coarse = oi_to_coarse.get(b["cls"])
        if coarse in CLOTHING and b["group"] == "clothing" and b["area"] >= 0.10:
            out.append((CLOTHING[coarse], (b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h)))
    return out


def dfine_dets(model, e, t):
    return [(CLOTHING[c], s, b) for c, s, b in dfine[model][e["id"]] if c in CLOTHING and s >= t]


def pct(a, b):
    return f"{100 * a / b:5.1f}%" if b else "   -  "


clothing = [e for e in manifest if e["kind"] == "clothing"]
negatives = [e for e in manifest if e["kind"] in ("negative", "negative_hard")]
cats = list(CLOTHING.values())

# 1) 옷 4종: 정답이 있는 (사진, 카테고리) 쌍마다 presence / box(IoU 0.5)
systems = [("YOLO(앱 기준)", lambda e: yolo[e["id"]])]
for model in dfine:
    for t in THRESHOLDS:
        systems.append((f"D-FINE {model} @{t}", lambda e, m=model, t=t: dfine_dets(m, e, t)))

print("== 1. 옷 4종 (정답 박스 화면의 10% 이상) ==  presence% / box(IoU0.5)%")
truth = defaultdict(int)
for e in clothing:
    for cat in {c for c, _ in gts_of(e)}:
        truth[cat] += 1
header = f"{'':20s}" + "".join(f"{c}({truth[c]:2d}장)".rjust(14) for c in cats) + "        전체"
print(header)
for name, fn in systems:
    pres, loc = defaultdict(int), defaultdict(int)
    for e in clothing:
        dets = fn(e)
        gts = gts_of(e)
        for cat in {c for c, _ in gts}:
            same = [(s, b) for c, s, b in dets if c == cat]
            pres[cat] += bool(same)
            loc[cat] += any(iou(b, g) >= 0.5 for _, b in same for c, g in gts if c == cat)
    total = sum(truth.values())
    cells = "".join(f"{pct(pres[c], truth[c])}/{pct(loc[c], truth[c])}".rjust(14) for c in cats)
    print(f"{name:20s}{cells}   {pct(sum(pres.values()), total)}/{pct(sum(loc.values()), total)}")

# 2) 옷 없는 장면: 옷 4종 클래스의 검출만 오탐으로 센다
print(f"\n== 2. 옷 없는 장면({len(negatives)}장)에서 옷 4종 클래스 오탐 (소품 클래스는 세지 않음) ==")
for name, fn in systems:
    hit = [e for e in negatives if fn(e)]
    hard = sum(e["kind"] == "negative_hard" for e in hit)
    print(f"{name:20s} {len(hit):3d}장 ({100 * len(hit) / len(negatives):4.1f}%)  책상/실내 {hard}장, 일반 {len(hit) - hard}장")

# 3) 옷 있는 사진에서 엉뚱한 카테고리를 찾은 비율 (정답에 없는 카테고리의 검출이 있는 사진)
print(f"\n== 3. 옷 있는 사진({len(clothing)}장)에서 정답에 없는 카테고리를 검출한 사진 ==")
for name, fn in systems:
    wrong = 0
    for e in clothing:
        want = {c for c, _ in gts_of(e)}
        wrong += any(c not in want for c, _, _ in fn(e)) if want else 0
    print(f"{name:20s} {wrong:3d}장")
print("\n3번은 Open Images 라벨이 부분적이라(셔츠를 입고 있어도 박스가 없을 수 있음) 실제 오류보다 높게 나온다. 비교용으로만 본다.")
