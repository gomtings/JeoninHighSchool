"""옷 박스 하나하나를 CLIP이 다시 보고 "일반 물체"라고 확신하면 버리는 방법(박스별 물체 거르기)을 평가한다.

폰에서 주황 의자를 하의로 잘못 찾은 사례(점수 0.51)가 있었다. 지금의 물체 거르기는 프레임 전체를 보므로
책상 위 검은 옷과 함께 있는 의자를 가려내지 못한다. 박스를 잘라서 보면 의자만 보이므로 물체로 판정될 것으로 기대한다.

재는 것: 옷 박스를 (맞게 찾은 것 / 사진에 없는 곳을 찾은 것 / 옷 없는 장면에서 찾은 것)으로 나눠서 각 CLIP 물체 확률 분포,
그리고 기준(τ)별로 거르면 맞게 찾은 것을 얼마나 잃고 오탐을 얼마나 줄이는지.
사용법: python crop_veto.py --clip-model <mobileclip_s2_image.onnx> --dfine-cache data/results/dfine_v2_dets.pkl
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
ROOT = Path(__file__).resolve().parents[2]
CLOTHING = {"top", "outer", "bottom", "dress"}
THRESHOLD = 0.4

parser = argparse.ArgumentParser()
parser.add_argument("--clip-model", type=Path, required=True)
parser.add_argument("--dfine-cache", type=Path, required=True)
parser.add_argument("--data", type=Path, default=Path(__file__).parent / "data")
parser.add_argument("--items", type=Path, default=ROOT / "tools/clip/out/clip_item_embeddings.json")
parser.add_argument("--classes", type=Path, default=ROOT / "tools/train/classes.json")
parser.add_argument("--cache", type=Path, default=Path(__file__).parent / "data/results/crop_veto_probs2.pkl")
args = parser.parse_args()

clip = ort.InferenceSession(str(args.clip_model), providers=["CPUExecutionProvider"])
items = json.loads(args.items.read_text(encoding="utf-8"))["items"]
emb = np.array([e["embedding"] for e in items], dtype=np.float32)
emb /= np.linalg.norm(emb, axis=1, keepdims=True)
is_object = np.array([bool(e.get("object", False)) for e in items])
spec = json.loads(args.classes.read_text(encoding="utf-8"))["classes"]
oi_to_coarse = {oi: c["name"] for c in spec for oi in c["openimages"]}
dets_all = pickle.loads(args.dfine_cache.read_bytes())
manifest = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]


# 옷이 아닌 것으로 보는 후보의 번호(tools/clip/generate_tag_embeddings.py 의 NOT_ITEMS 순서). 번호는 임베딩 파일을 다시 만들면 바뀔 수 있다.
# 15 빈 방, 16 바닥, 17 벽/천장, 19 가구(의자/탁자), 21 풍경/건물, 22 손, 27~42 일반 물체. 옷으로 보는 후보(18 얼굴, 20 셔츠/바지/재킷, 23~26 입은 사람)는 뺀다.
NOT_CLOTHING = np.zeros(len(items), dtype=bool)
for i in (15, 16, 17, 19, 21, 22):
    NOT_CLOTHING[i] = True
NOT_CLOTHING |= is_object


def probabilities(img):
    """앱의 ClipTagger와 같은 계산: 256으로 줄여 임베딩하고 후보 전체의 softmax. (물체 확률, 옷 아님 확률)을 돌려준다."""
    x = (np.asarray(img.resize((256, 256), Image.BILINEAR), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    e = clip.run(None, {"pixel_values": x})[0][0]
    e = e / np.linalg.norm(e)
    logits = 100.0 * (emb @ e)
    p = np.exp(logits - logits.max())
    p /= p.sum()
    return float(p[is_object].sum()), float(p[NOT_CLOTHING].sum())


def square_on_white(img, box):
    """앱의 박스 오리기와 같이: 박스 영역을 정사각형 흰 바탕 가운데에 놓는다."""
    l, t, r, b = (int(v) for v in box)
    crop = img.crop((max(0, l), max(0, t), min(img.width, r), min(img.height, b)))
    side = max(crop.size)
    canvas = Image.new("RGB", (side, side), (255, 255, 255))
    canvas.paste(crop, ((side - crop.width) // 2, (side - crop.height) // 2))
    return canvas


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


cache = pickle.loads(args.cache.read_bytes()) if args.cache.exists() else {}
rows = []  # (구분, 점수, 물체 확률, 사진 id)
for e in manifest:
    if e["kind"] not in ("clothing", "negative", "negative_hard"):
        continue
    w, h = e["width"], e["height"]
    gts = [(oi_to_coarse[b["cls"]], (b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h))
           for b in e["boxes"] if oi_to_coarse.get(b["cls"]) in CLOTHING and b["group"] == "clothing"]
    # 앱처럼 카테고리마다 점수가 가장 높은 것 하나만 본다
    best = {}
    for cls, score, box in dets_all[e["id"]]:
        if cls in CLOTHING and score >= THRESHOLD and (cls not in best or score > best[cls][0]):
            best[cls] = (score, box)
    img = None
    for cls, (score, box) in best.items():
        key = (e["id"], cls)
        if key not in cache:
            img = img or Image.open(args.data / e["file"]).convert("RGB")
            cache[key] = probabilities(square_on_white(img, box))
        if e["kind"] != "clothing":
            kind = "음성 사진의 옷 오탐"
        elif any(c == cls and iou(box, g) >= 0.5 for c, g in gts):
            kind = "맞게 찾음"
        else:
            kind = "정답 라벨과 안 맞음(라벨이 빠졌을 수 있음)"
        rows.append((kind, score, cache[key], e["id"]))  # cache[key] = (물체 확률, 옷 아님 확률)
args.cache.write_bytes(pickle.dumps(cache))

kinds = ["맞게 찾음", "정답 라벨과 안 맞음(라벨이 빠졌을 수 있음)", "음성 사진의 옷 오탐"]
for m, title in ((0, "물체 확률(지금 프레임 거르기가 쓰는 것)"), (1, "옷 아님 확률(가구, 바닥, 벽, 손, 물체)")):
    print(f"\n########## {title} ##########")
    print("== 박스 하나의 분포 ==")
    for kind in kinds:
        p = np.array([r[2][m] for r in rows if r[0] == kind])
        if len(p):
            print(f"{kind:34s} {len(p):4d}개  중앙값 {np.median(p):.2f}  90% {np.quantile(p, 0.9):.2f}  최대 {p.max():.2f}")
    print("== 기준(τ) 이상이면 박스를 버릴 때 ==")
    print(f"{'τ':>5s} | 맞게 찾은 것 잃음 | 음성 오탐 남음 | 정답 안 맞는 것 남음")
    tp = [r for r in rows if r[0] == kinds[0]]
    unm = [r for r in rows if r[0] == kinds[1]]
    neg = [r for r in rows if r[0] == kinds[2]]
    for tau in (1.01, 0.9, 0.8, 0.7, 0.6, 0.5, 0.4, 0.3):
        lost = sum(r[2][m] >= tau for r in tp)
        print(f"{tau:5.2f} | {lost:3d}/{len(tp)} ({100 * lost / max(1, len(tp)):4.1f}%)    | "
              f"{sum(r[2][m] < tau for r in neg):3d}/{len(neg)}        | {sum(r[2][m] < tau for r in unm):3d}/{len(unm)}")
