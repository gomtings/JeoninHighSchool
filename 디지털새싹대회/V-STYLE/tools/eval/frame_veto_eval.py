"""앱의 CLIP '일반 물체 거르기' 두 가지가 옷 인식에 주는 영향을 data_b(옷 사진 + 빈 장면)에서 단계별로 잰다.
  박스별: 옷 박스를 오려 CLIP이 일반 물체/가구라고 0.7 이상 확신하면 그 박스를 버린다 (ClipTagger.checkGarment, DfineDecoder.NOT_CLOTHING_THRESHOLD).
  프레임: 사진 전체(가운데 정사각형과 60% 확대 중 큰 쪽)에서 CLIP이 일반 물체라고 0.9 이상 확신하면 옷을 전부 버린다 (OnDeviceAiAnalyzer.OBJECT_VETO).
재는 것: 옷 사진에서 정답 카테고리가 검출됐나(presence 재현율, 점수 0.5, 카테고리마다 점수 최고 하나) / 빈 장면에서 옷이 하나라도 남은 사진 수.
사용법: python frame_veto_eval.py [--cache data_b/results/frame_veto_cache.pkl]  (CLIP 계산 결과는 캐시에 저장)"""
import argparse, json, pickle, sys
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).parent
ROOT = HERE.parents[1]
ap = argparse.ArgumentParser()
ap.add_argument("--data", type=Path, default=HERE / "data_b")
ap.add_argument("--dets", type=Path, default=HERE / "data_b/results/dfine_v3_dets.pkl")
ap.add_argument("--cache", type=Path, default=HERE / "data_b/results/frame_veto_cache.pkl")
ap.add_argument("--clip", type=Path, default=ROOT / "app/src/main/assets/mobileclip_s2_image.onnx")
ap.add_argument("--items", type=Path, default=ROOT / "tools/clip/out/clip_item_embeddings.json")
args = ap.parse_args()
CLOTHING = ["top", "outer", "bottom", "dress"]
spec = json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]
oi = {o: c["name"] for c in spec for o in c["openimages"]}
man = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]
dets = pickle.loads(args.dets.read_bytes())

norm = lambda v: v / np.linalg.norm(v, axis=-1, keepdims=True)
J = json.loads(args.items.read_text(encoding="utf-8"))
E = norm(np.array([e["embedding"] for e in J["items"]], dtype=np.float32))
IS_OBJ = np.array([bool(e.get("object")) for e in J["items"]]); IS_FURN = np.array([bool(e.get("furniture")) for e in J["items"]])


def iou(a, b):
    ix = max(0, min(a[2], b[2]) - max(a[0], b[0])); iy = max(0, min(a[3], b[3]) - max(a[1], b[1])); i = ix * iy
    u = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - i
    return i / u if u > 0 else 0


def clothing_after_decode(img_dets):
    """앱의 DfineDecoder.suppress + 카테고리마다 점수 최고 하나 (점수 0.5 이상, 최소 변 8픽셀)."""
    cands = sorted([(c, s, b) for c, s, b in img_dets if c in CLOTHING and s >= 0.5 and b[2] - b[0] >= 8 and b[3] - b[1] >= 8], key=lambda x: -x[1])
    kept = []
    for c, s, b in cands:
        if any((kc == c and iou(kb, b) > 0.7) or (kc != c and iou(kb, b) > 0.8) for kc, ks, kb in kept):
            continue
        kept.append((c, s, b))
    best = {}
    for c, s, b in kept:
        if c not in best: best[c] = (s, b)
    return best


if args.cache.exists():
    cache = pickle.loads(args.cache.read_bytes())
else:
    clip = ort.InferenceSession(str(args.clip), providers=["CPUExecutionProvider"]); nm = clip.get_inputs()[0].name

    def embed(img):
        x = (np.asarray(img.resize((256, 256), Image.BILINEAR), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
        return norm(clip.run(None, {nm: x})[0][0])

    def probs(e):
        l = 100.0 * (E @ e); p = np.exp(l - l.max()); return p / p.sum()

    def cutout(img, box):
        crop = img.crop(tuple(int(round(v)) for v in box)); s = max(crop.size)
        c = Image.new("RGB", (s, s), (255, 255, 255)); c.paste(crop, ((s - crop.width) // 2, (s - crop.height) // 2)); return c

    def frame_object(img):
        w, h = img.size; sc = max(384 / w, 384 / h)
        big = img.resize((max(384, int(round(w * sc))), max(384, int(round(h * sc)))), Image.BILINEAR)
        l, t = (big.width - 384) // 2, (big.height - 384) // 2
        wide = big.crop((l, t, l + 384, t + 384)); side = int(384 * 0.6); off = (384 - side) // 2
        tight = wide.crop((off, off, off + side, off + side)).resize((384, 384), Image.BILINEAR)
        pw, pt = probs(embed(wide)), probs(embed(tight))
        return float(max(pw[IS_OBJ].sum(), pt[IS_OBJ].sum()))

    cache = {}
    sel = [e for e in man if e["kind"] in ("clothing", "negative", "negative_hard")]
    for i, e in enumerate(sel, 1):
        img = Image.open(args.data / e["file"]).convert("RGB")
        best = clothing_after_decode(dets.get(e["id"], []))
        boxes = {c: float(probs(embed(cutout(img, b)))[IS_OBJ | IS_FURN].sum()) for c, (s, b) in best.items()}
        cache[e["id"]] = {"frame_obj": frame_object(img), "box_notclothing": boxes, "best": {c: s for c, (s, b) in best.items()}}
        if i % 50 == 0: print(f"계산 {i}/{len(sel)}", flush=True)
    args.cache.write_bytes(pickle.dumps(cache))

pos = [e for e in man if e["kind"] == "clothing"]
neg = [e for e in man if e["kind"] in ("negative", "negative_hard")]


def kept(e, box_thr, frame_thr):
    c = cache[e["id"]]
    if frame_thr is not None and c["frame_obj"] >= frame_thr: return set()
    return {k for k in c["best"] if box_thr is None or c["box_notclothing"][k] < box_thr}


def gt(e):
    return {oi[b["cls"]] for b in e["boxes"] if oi.get(b["cls"]) in CLOTHING and b["group"] == "clothing"}


rows = [("v3 단독", None, None), ("박스별만 (0.7)", 0.7, None), ("프레임만 (0.9, 앱 현재값)", None, 0.9), ("박스별 + 프레임 0.9 (앱 현재)", 0.7, 0.9),
        ("박스별 + 프레임 0.95", 0.7, 0.95), ("박스별 + 프레임 0.98", 0.7, 0.98), ("박스별 + 프레임 끔", 0.7, None)]
n_pairs = sum(len(gt(e)) for e in pos)
print(f"옷 사진 {len(pos)}장(정답 카테고리 {n_pairs}쌍), 빈 장면 {len(neg)}장")
print(f"{'방식':32s} {'재현율':>8s} {'잃은 쌍':>7s} {'빈 장면 오탐':>12s}")
base = None
for name, bt, ft in rows:
    hit = sum(len(gt(e) & kept(e, bt, ft)) for e in pos)
    fp = sum(bool(kept(e, bt, ft)) for e in neg)
    if base is None: base = hit
    print(f"{name:32s} {100 * hit / n_pairs:7.1f}% {base - hit:7d} {fp:8d}/{len(neg)}")
# 프레임 판정으로 정답을 버린 사진들
lost = [e["id"] for e in pos if cache[e["id"]]["frame_obj"] >= 0.9 and gt(e) & set(cache[e["id"]]["best"])]
print(f"\n프레임 판정(0.9 이상)이 옷을 전부 버린 사진 중 v3가 정답 카테고리를 찾았던 사진: {len(lost)}장 / 옷 사진 {len(pos)}장")
print("프레임 일반 물체 확률 분포(옷 사진): 0.9 이상 %d장, 0.98 이상 %d장 / (빈 장면): 0.9 이상 %d장" % (
    sum(cache[e["id"]]["frame_obj"] >= 0.9 for e in pos), sum(cache[e["id"]]["frame_obj"] >= 0.98 for e in pos), sum(cache[e["id"]]["frame_obj"] >= 0.9 for e in neg)))
