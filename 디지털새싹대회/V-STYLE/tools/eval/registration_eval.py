"""사진 한 장을 등록할 때 앱이 저장하는 항목이 정답인지를, 수정 전(옷이 보이면 옷 전부, 없을 때만 소품)과 수정 후(점수 x 중앙으로 하나)로 비교한다.
앱 흐름은 app_pipeline_blind.py / pipeline_variants.py 와 같다(v3 검출 -> 옷 박스 CLIP 확인과 원피스/아우터 재판정 -> 프레임 일반 물체 판정 0.9 -> 소품은 박스 주변을 CLIP이 15개 품목 중 선택).
맞음의 기준: 저장한 항목의 클래스가 사진의 정답 클래스이고, 박스가 있으면 같은 클래스 정답 박스와 IoU 0.5 이상(박스 없이 프레임 전체로 정한 소품은 클래스만). Open Images 라벨은 일부만 달려 있어 정확도는 낮게 나오고, 방식끼리 비교한다.
사용법: python registration_eval.py [--limit N]"""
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
ap.add_argument("--cache", type=Path, default=HERE / "data_b/results/registration_cache.pkl")
ap.add_argument("--limit", type=int, default=0)
args = ap.parse_args()

spec = json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]
OI = {o: c["name"] for c in spec for o in c["openimages"]}
CLOTHING = {"top", "outer", "bottom", "dress"}
LABEL_TO_CLASS = {"운동화": "shoes", "구두": "shoes", "부츠": "shoes", "샌들/슬리퍼": "shoes", "가방 (핸드백)": "bag", "가방 (백팩)": "bag", "모자": "hat", "비니": "hat",
                  "안경/선글라스": "eyewear", "시계": "watch", "벨트": "belt", "목걸이": "necklace", "목도리/스카프": "scarf", "장갑": "glove"}
man = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]
dets_all = pickle.loads(args.dets.read_bytes())
norm = lambda v: v / np.linalg.norm(v, axis=-1, keepdims=True)
J = json.loads(args.items.read_text(encoding="utf-8"))
E = norm(np.array([e["embedding"] for e in J["items"]], dtype=np.float32))
ITEM = J["items"]
IS_NONE = np.array([e["none"] for e in ITEM]); IS_OBJ = np.array([bool(e.get("object")) for e in ITEM]); IS_FURN = np.array([bool(e.get("furniture")) for e in ITEM])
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


def classify_frame(img):
    w, h = img.size; sc = max(384 / w, 384 / h)
    big = img.resize((max(384, int(round(w * sc))), max(384, int(round(h * sc)))), Image.BILINEAR)
    l, t = (big.width - 384) // 2, (big.height - 384) // 2
    wide = big.crop((l, t, l + 384, t + 384)); side = int(384 * 0.6); off = (384 - side) // 2
    tight = wide.crop((off, off, off + side, off + side)).resize((384, 384), Image.BILINEAR)
    res = []
    for v in (wide, tight):
        p = softmax(LOGIT * (E @ embed(v))); k = int(p.argmax()); res.append((k, float(p[k]), float(p[IS_OBJ].sum())))
    use_tight = res[1][1] > res[0][1]
    k, p, _ = res[1] if use_tight else res[0]
    return (None if (IS_NONE[k] or p < 0.6) else ITEM[k]["label"]), max(res[0][2], res[1][2])


def iou(a, b):
    ix = max(0, min(a[2], b[2]) - max(a[0], b[0])); iy = max(0, min(a[3], b[3]) - max(a[1], b[1])); i = ix * iy
    u = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - i
    return i / u if u > 0 else 0


def decode(raw, w, h):
    cands = []
    for c, s, bx in sorted(raw, key=lambda x: -x[1]):
        lim = 0.5 if c in CLOTHING else (0.4 if c == "eyewear" else 0.5)
        if s < lim: continue
        bx = [min(max(bx[0], 0), w), min(max(bx[1], 0), h), min(max(bx[2], 0), w), min(max(bx[3], 0), h)]
        if bx[2] - bx[0] < 4 or bx[3] - bx[1] < 4: continue
        cands.append((c, s, bx))
    kept = []
    for c, s, bx in cands:
        if any((kc == c and iou(kb, bx) > 0.7) or (kc != c and kc in CLOTHING and c in CLOTHING and iou(kb, bx) > 0.8) for kc, ks, kb in kept): continue
        kept.append((c, s, bx))
    return kept


def analyze(iid, img):
    """앱의 분석 결과를 낸다: 보이는 옷 목록(점수 순), 소품 후보(박스가 있으면 박스와 점수, CLIP이 고른 클래스), 박스 없는 프레임 판정."""
    w, h = img.size
    dets = decode(dets_all.get(iid, []), w, h)
    best = {}
    for c, s, bx in dets:
        if c in CLOTHING and bx[2] - bx[0] >= 8 and bx[3] - bx[1] >= 8 and c not in best: best[c] = (s, bx)
    clothing = {}
    for c, (s, bx) in best.items():
        e = embed(square_on_white(img, bx)); p = softmax(LOGIT * (E @ e))
        if float(p[IS_OBJ | IS_FURN].sum()) >= 0.7: continue
        cat = c
        if c in ("dress", "outer"):
            q = softmax(np.array([LOGIT * float(e @ G["dress"]), LOGIT * float(e @ G["outer"])]))
            if c == "outer" and q[0] >= 0.7: cat = "dress"
            elif c == "dress" and q[1] >= 0.7: cat = "outer"
        if cat not in clothing or s > clothing[cat][0]: clothing[cat] = (s, bx)
    frame_guess, obj_p = classify_frame(img)
    visible = [] if (obj_p >= 0.9 and clothing) else sorted(((c, s, bx) for c, (s, bx) in clothing.items()), key=lambda x: -x[1])
    acc = [(c, s, bx) for c, s, bx in dets if c not in CLOTHING]
    acc_item = None
    if acc:
        c, s, bx = acc[0]
        g, _ = classify_frame(square_on_white(img, bx, ctx=1.6, min_region=64))
        if g in LABEL_TO_CLASS: acc_item = (LABEL_TO_CLASS[g], s, bx)
    frame_item = (LABEL_TO_CLASS[frame_guess], 0.0, None) if (not acc and frame_guess in LABEL_TO_CLASS) else None
    return {"clothing": visible, "accessory": acc_item, "frame": frame_item, "size": (w, h)}


if args.cache.exists():
    cache = pickle.loads(args.cache.read_bytes())
else:
    cache = {}
sel = [e for e in man if e["kind"] in ("clothing", "item", "negative", "negative_hard")]
if args.limit: sel = sel[: args.limit]
t0 = time.perf_counter()
for i, e in enumerate(sel, 1):
    if e["id"] in cache: continue
    cache[e["id"]] = analyze(e["id"], Image.open(args.data / e["file"]).convert("RGB"))
    if i % 100 == 0:
        print(f"계산 {i}/{len(sel)} ({time.perf_counter() - t0:.0f}초)", flush=True)
        args.cache.write_bytes(pickle.dumps(cache))
args.cache.write_bytes(pickle.dumps(cache))


def centrality(bx, w, h):
    d = math.hypot((bx[0] + bx[2]) / 2 / w - 0.5, (bx[1] + bx[3]) / 2 / h - 0.5)
    return max(0.0, 1 - d / 0.7071)


def saved_old(a):
    """수정 전: 옷이 보이면 옷 전부(점수 순), 없을 때만 소품 하나."""
    if a["clothing"]: return [(c, bx) for c, s, bx in a["clothing"]]
    it = a["accessory"] or a["frame"]
    return [(it[0], it[2])] if it else []


def saved_new(a, use_center=True):
    """수정 후: 옷과 소품을 한 후보군에 넣고 점수 x 중앙이 가장 큰 하나. 옷이 없으면 소품 판정 그대로."""
    w, h = a["size"]
    if not a["clothing"]:
        it = a["accessory"] or a["frame"]
        return [(it[0], it[2])] if it else []
    cands = [(c, s, bx) for c, s, bx in a["clothing"]]
    if a["accessory"]: cands.append(a["accessory"])
    f = (lambda c: c[1] * centrality(c[2], w, h)) if use_center else (lambda c: c[1])
    pick = max(cands, key=lambda c: (f(c), c[1]))
    return [(pick[0], pick[2])]


def correct(item, e):
    cls, bx = item
    w, h = e["width"], e["height"]
    gts = [(OI[b["cls"]], (b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h)) for b in e["boxes"] if b["cls"] in OI]
    if bx is None: return any(cls == g for g, _ in gts)
    return any(cls == g and iou(bx, gb) >= 0.5 for g, gb in gts)


METHODS = {"수정 전 (옷이 보이면 옷 전부)": saved_old, "수정 후 (점수 x 중앙, 하나)": saved_new, "참고: 점수만으로 하나": lambda a: saved_new(a, use_center=False)}
pos = [e for e in sel if e["kind"] in ("clothing", "item") and any(b["cls"] in OI for b in e["boxes"])]
neg = [e for e in sel if e["kind"] in ("negative", "negative_hard")]
print(f"\n정답이 있는 사진 {len(pos)}장, 빈 장면 {len(neg)}장")
print(f"{'방식':32s}{'등록 항목':>9s}{'정확도':>8s}{'사진당 등록':>11s}{'사진당 오등록':>13s}{'대표 1개 정답':>14s}{'등록 못 함':>10s}{'빈 장면 등록':>12s}")
for name, f in METHODS.items():
    n_saved = n_ok = n_first_ok = n_first = n_none = 0
    for e in pos:
        items = f(cache[e["id"]])
        if not items: n_none += 1; continue
        oks = [correct(it, e) for it in items]
        n_saved += len(items); n_ok += sum(oks); n_first += 1; n_first_ok += oks[0]
    fp = sum(bool(f(cache[e["id"]])) for e in neg)
    print(f"{name:32s}{n_saved:9d}{100 * n_ok / n_saved:7.1f}%{n_saved / len(pos):11.2f}{(n_saved - n_ok) / len(pos):13.2f}{100 * n_first_ok / n_first:13.1f}%{100 * n_none / len(pos):9.1f}%{fp:8d}/{len(neg)}")
# 후보가 여럿(옷+소품 또는 옷 둘 이상)인 사진만
multi = [e for e in pos if len(cache[e["id"]]["clothing"]) + (1 if cache[e["id"]]["accessory"] else 0) >= 2]
print(f"\n후보가 둘 이상인 사진 {len(multi)}장만:")
for name, f in METHODS.items():
    n_saved = n_ok = n_first_ok = n_first = 0
    for e in multi:
        items = f(cache[e["id"]])
        if not items: continue
        oks = [correct(it, e) for it in items]
        n_saved += len(items); n_ok += sum(oks); n_first += 1; n_first_ok += oks[0]
    print(f"{name:32s} 등록 {n_saved:5d}개, 정확도 {100 * n_ok / n_saved:5.1f}%, 사진당 오등록 {(n_saved - n_ok) / len(multi):.2f}, 대표 1개 정답 {100 * n_first_ok / n_first:5.1f}%")
