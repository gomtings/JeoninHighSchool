"""사진에서 옷과 소품을 한 후보군에 넣고 "주된 항목 하나"를 고르는 규칙을 비교한다 (등록할 때 하나만 저장하는 설계용).
후보: 옷(카테고리마다 점수 최고, CLIP 박스 확인과 원피스/아우터 재판정 적용) + 소품 검출 전부(CLIP이 '배경'이라 0.5 이상 확신하면 제외).
선택 규칙: 점수 / 가장 큰 박스 / 화면 중앙에 가까움 / 크기 x 중앙 / 점수 x 크기 x 중앙.
맞음의 기준(엄격): 고른 항목의 클래스가 사진의 정답 클래스이고 그 클래스 정답 박스와 IoU 0.5 이상. (느슨): 클래스가 정답 클래스에 있음.
Open Images는 라벨이 일부만 달려 있고 '사용자가 의도한 물건'은 모른다. 그래서 "고른 것이 라벨된 실제 항목인가"를 본다.
사용법: python main_item_select.py [--limit N]"""
import argparse, json, math, pickle, sys, time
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
ap.add_argument("--clip", type=Path, default=ROOT / "app/src/main/assets/mobileclip_s2_image.onnx")
ap.add_argument("--items", type=Path, default=ROOT / "tools/clip/out/clip_item_embeddings.json")
ap.add_argument("--cache", type=Path, default=HERE / "data_b/results/main_item_cache.pkl")
ap.add_argument("--limit", type=int, default=0)
args = ap.parse_args()

spec = json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]
NAMES = [c["name"] for c in spec]
OI = {o: c["name"] for c in spec for o in c["openimages"]}
CLOTHING = {"top", "outer", "bottom", "dress"}
man = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]
dets_all = pickle.loads(args.dets.read_bytes())
norm = lambda v: v / np.linalg.norm(v, axis=-1, keepdims=True)
J = json.loads(args.items.read_text(encoding="utf-8"))
E = norm(np.array([e["embedding"] for e in J["items"]], dtype=np.float32))
IS_NONE = np.array([e["none"] for e in J["items"]]); IS_OBJ = np.array([bool(e.get("object")) for e in J["items"]]); IS_FURN = np.array([bool(e.get("furniture")) for e in J["items"]])
G = {k: norm(np.array(v, dtype=np.float32)) for k, v in J["garments"].items()}
so = ort.SessionOptions(); so.intra_op_num_threads = 4
clip = ort.InferenceSession(str(args.clip), so, providers=["CPUExecutionProvider"]); clip_in = clip.get_inputs()[0].name
LOGIT = 100.0


def embed(img):
    x = (np.asarray(img.resize((256, 256), Image.BILINEAR), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    return norm(clip.run(None, {clip_in: x})[0][0])


def softmax(l):
    p = np.exp(l - l.max()); return p / p.sum()


def square_on_white(img, box, ctx=1.0, min_region=0):
    l, t, r, b = box
    region = max(max(r - l, b - t) * ctx, min_region); cx, cy = (l + r) / 2, (t + b) / 2
    side = int(max(region, 8)); canvas = Image.new("RGB", (side, side), (255, 255, 255)); s = side / region
    x0, y0, x1, y1 = cx - region / 2, cy - region / 2, cx + region / 2, cy + region / 2
    sx0, sy0, sx1, sy1 = max(0, x0), max(0, y0), min(img.width, x1), min(img.height, y1)
    if ctx == 1.0: sx0, sy0, sx1, sy1 = max(sx0, l), max(sy0, t), min(sx1, r), min(sy1, b)
    if sx1 > sx0 and sy1 > sy0:
        crop = img.crop((int(sx0), int(sy0), int(round(sx1)), int(round(sy1))))
        crop = crop.resize((max(1, int(round(crop.width * s))), max(1, int(round(crop.height * s)))), Image.BILINEAR)
        canvas.paste(crop, (int(round((sx0 - x0) * s)), int(round((sy0 - y0) * s))))
    return canvas


def bg_veto_prob(img, box):
    """소품 박스 주변을 CLIP이 본 결과, '아무것도 아님' 후보가 1등이면 그 확률, 아니면 0 (앱의 classifyFrame 판정)."""
    w, h = img.size; crop = square_on_white(img, box, ctx=1.6, min_region=64)
    sc = max(384 / crop.width, 384 / crop.height)
    big = crop.resize((max(384, int(round(crop.width * sc))), max(384, int(round(crop.height * sc)))), Image.BILINEAR)
    l, t = (big.width - 384) // 2, (big.height - 384) // 2
    wide = big.crop((l, t, l + 384, t + 384)); side = int(384 * 0.6); off = (384 - side) // 2
    tight = wide.crop((off, off, off + side, off + side)).resize((384, 384), Image.BILINEAR)
    best = None
    for v in (wide, tight):
        p = softmax(LOGIT * (E @ embed(v))); k = int(p.argmax())
        if best is None or p[k] > best[1]: best = (k, float(p[k]))
    return best[1] if IS_NONE[best[0]] else 0.0


def iou(a, b):
    ix = max(0, min(a[2], b[2]) - max(a[0], b[0])); iy = max(0, min(a[3], b[3]) - max(a[1], b[1])); i = ix * iy
    u = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - i
    return i / u if u > 0 else 0


def candidates(iid, img):
    w, h = img.size
    cands = []
    raw = sorted(dets_all.get(iid, []), key=lambda x: -x[1]); kept = []
    for c, s, bx in raw:
        lim = 0.5 if c in CLOTHING else (0.4 if c == "eyewear" else 0.5)
        if s < lim: continue
        bx = [min(max(bx[0], 0), w), min(max(bx[1], 0), h), min(max(bx[2], 0), w), min(max(bx[3], 0), h)]
        if bx[2] - bx[0] < 4 or bx[3] - bx[1] < 4: continue
        if any((kc == c and iou(kb, bx) > 0.7) or (kc != c and kc in CLOTHING and c in CLOTHING and iou(kb, bx) > 0.8) for kc, ks, kb in kept): continue
        kept.append((c, s, bx))
    best = {}
    for c, s, bx in kept:
        if c in CLOTHING and bx[2] - bx[0] >= 8 and bx[3] - bx[1] >= 8 and c not in best: best[c] = (s, bx)
    for c, (s, bx) in best.items():
        e = embed(square_on_white(img, bx)); p = softmax(LOGIT * (E @ e))
        if float(p[IS_OBJ | IS_FURN].sum()) >= 0.7: continue
        cat = c
        if c in ("dress", "outer"):
            q = softmax(np.array([LOGIT * float(e @ G["dress"]), LOGIT * float(e @ G["outer"])]))
            if c == "outer" and q[0] >= 0.7: cat = "dress"
            elif c == "dress" and q[1] >= 0.7: cat = "outer"
        cands.append((cat, s, bx))
    for c, s, bx in kept:
        if c in CLOTHING: continue
        if bg_veto_prob(img, bx) >= 0.5: continue
        cands.append((c, s, bx))
    return cands


if args.cache.exists():
    cache = pickle.loads(args.cache.read_bytes())
else:
    cache = {}
sel = [e for e in man if e["kind"] in ("clothing", "item")]
if args.limit: sel = sel[: args.limit]
t0 = time.perf_counter()
for i, e in enumerate(sel, 1):
    if e["id"] in cache: continue
    cache[e["id"]] = candidates(e["id"], Image.open(args.data / e["file"]).convert("RGB"))
    if i % 100 == 0:
        print(f"계산 {i}/{len(sel)} ({time.perf_counter() - t0:.0f}초)", flush=True)
        args.cache.write_bytes(pickle.dumps(cache))
args.cache.write_bytes(pickle.dumps(cache))


def central(bx, w, h):
    d = math.hypot((bx[0] + bx[2]) / 2 / w - 0.5, (bx[1] + bx[3]) / 2 / h - 0.5)
    return max(0.0, 1 - d / 0.7071)


def area(bx, w, h):
    return (bx[2] - bx[0]) * (bx[3] - bx[1]) / (w * h)


RULES = {
    "점수 최고": lambda c, w, h: c[1],
    "가장 큰 박스": lambda c, w, h: area(c[2], w, h),
    "화면 중앙에 가까움": lambda c, w, h: central(c[2], w, h),
    "크기 x 중앙": lambda c, w, h: area(c[2], w, h) * central(c[2], w, h),
    "점수 x 크기 x 중앙": lambda c, w, h: c[1] * area(c[2], w, h) * central(c[2], w, h),
    "점수 x 중앙": lambda c, w, h: c[1] * central(c[2], w, h),
}
rows = {r: {"strict": [0, 0], "lenient": [0, 0], "multi_strict": [0, 0], "multi_lenient": [0, 0]} for r in RULES}
n_img = n_cand = n_multi = 0
for e in sel:
    gts = [(OI[b["cls"]], (b["xmin"] * e["width"], b["ymin"] * e["height"], b["xmax"] * e["width"], b["ymax"] * e["height"])) for b in e["boxes"] if b["cls"] in OI]
    if not gts: continue
    n_img += 1
    cs = cache[e["id"]]
    if not cs: continue
    n_cand += 1; multi = len(cs) >= 2; n_multi += multi
    w, h = e["width"], e["height"]
    gcls = {c for c, _ in gts}
    for r, f in RULES.items():
        pick = max(cs, key=lambda c: f(c, w, h))
        strict = any(pick[0] == g and iou(pick[2], gb) >= 0.5 for g, gb in gts)
        lenient = pick[0] in gcls
        for k, v in (("strict", strict), ("lenient", lenient)):
            rows[r][k][1] += 1; rows[r][k][0] += v
            if multi: rows[r]["multi_" + k][1] += 1; rows[r]["multi_" + k][0] += v
print(f"정답이 있는 옷/소품 사진 {n_img}장 중 후보가 있는 사진 {n_cand}장, 후보가 2개 이상인 사진 {n_multi}장")
print(f"{'선택 규칙':18s}{'엄격(전체)':>14s}{'느슨(전체)':>14s}{'엄격(후보 2개+)':>18s}{'느슨(후보 2개+)':>18s}")
for r in RULES:
    d = rows[r]
    print(f"{r:18s}" + "".join(f"{100 * d[k][0] / d[k][1]:>12.1f}% " if d[k][1] else f"{'-':>13s}" for k in ("strict", "lenient")) +
          "".join(f"{100 * d[k][0] / d[k][1]:>16.1f}% " if d[k][1] else f"{'-':>17s}" for k in ("multi_strict", "multi_lenient")))
