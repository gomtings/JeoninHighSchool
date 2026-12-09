"""폰으로 찍은 사진(phone_set/photos)에서 앱이 등록할 항목이 맞는지 잰다. 사진은 이 PC 안에서만 처리하고 어디로도 보내지 않는다.
파일 이름이 정답이다: `<주된 것>__<번호>.jpg`, 다른 물건이 같이 보이면 `<주된 것>__<같이 보이는 것들(-로 연결)>__<번호>.jpg`, 아무것도 없으면 `none__<번호>.jpg`.
앱 흐름(app_pipeline_blind.py, registration_eval.py와 같음): v3 검출 -> 옷 박스를 CLIP이 확인(일반 물체 0.7, 원피스/아우터 재판정 0.7) -> 프레임 일반 물체 0.9면 옷 전부 버림
  -> 소품은 박스 주변을 CLIP이 15개 품목 중 선택. 방식 비교: 수정 전(옷이 보이면 옷 전부, 없을 때만 소품), 수정 후(옷과 소품 중 점수 x 중앙이 가장 큰 하나), 참고(v3 점수 최고 하나).
사용법: python phone_eval.py [--dir phone_set/photos] [--max-side 1280]"""
import argparse, json, math, sys, time
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image, ImageOps

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).parent
ROOT = HERE.parents[1]
ap = argparse.ArgumentParser()
ap.add_argument("--dir", type=Path, default=HERE / "phone_set/photos")
ap.add_argument("--dfine", type=Path, default=ROOT / "tools/train/dfine_n_fashion_v3.onnx")
ap.add_argument("--clip", type=Path, default=ROOT / "app/src/main/assets/mobileclip_s2_image.onnx")
ap.add_argument("--items", type=Path, default=ROOT / "tools/clip/out/clip_item_embeddings.json")
ap.add_argument("--max-side", type=int, default=1280, help="분석 전에 긴 변을 이 크기로 줄인다 (앱이 큰 사진을 줄여서 쓰는 것과 비슷하게)")
args = ap.parse_args()

NAMES = [c["name"] for c in json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]]
CLOTHING = {"top", "outer", "bottom", "dress"}
LABEL_TO_CLASS = {"운동화": "shoes", "구두": "shoes", "부츠": "shoes", "샌들/슬리퍼": "shoes", "가방 (핸드백)": "bag", "가방 (백팩)": "bag", "모자": "hat", "비니": "hat",
                  "안경/선글라스": "eyewear", "시계": "watch", "벨트": "belt", "목걸이": "necklace", "목도리/스카프": "scarf", "장갑": "glove"}
GROUPS = ["옷 하나", "소품 하나", "함께 보임", "없음"]

so = ort.SessionOptions(); so.intra_op_num_threads = 4
dfine = ort.InferenceSession(str(args.dfine), so, providers=["CPUExecutionProvider"])
clip = ort.InferenceSession(str(args.clip), so, providers=["CPUExecutionProvider"]); clip_in = clip.get_inputs()[0].name
J = json.loads(args.items.read_text(encoding="utf-8"))
norm = lambda v: v / np.linalg.norm(v, axis=-1, keepdims=True)
E = norm(np.array([e["embedding"] for e in J["items"]], dtype=np.float32))
ITEM = J["items"]
IS_NONE = np.array([e["none"] for e in ITEM]); IS_OBJ = np.array([bool(e.get("object")) for e in ITEM]); IS_FURN = np.array([bool(e.get("furniture")) for e in ITEM])
G = {k: norm(np.array(v, dtype=np.float32)) for k, v in J["garments"].items()}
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


def detect(img):
    w, h = img.size
    x = (np.asarray(img.resize((416, 416), Image.BILINEAR), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    labels, boxes, scores = dfine.run(None, {"images": x, "orig_target_sizes": np.array([[w, h]], dtype=np.int64)})
    cands = []
    for k in np.argsort(-scores[0]):
        c = NAMES[int(labels[0][k])]; s = float(scores[0][k])
        if s < (0.5 if c in CLOTHING else (0.4 if c == "eyewear" else 0.5)): continue
        bx = [float(v) for v in boxes[0][k]]
        bx = [min(max(bx[0], 0), w), min(max(bx[1], 0), h), min(max(bx[2], 0), w), min(max(bx[3], 0), h)]
        if bx[2] - bx[0] < 4 or bx[3] - bx[1] < 4: continue
        cands.append((c, s, bx))
    kept = []
    for c, s, bx in cands:
        if any((kc == c and iou(kb, bx) > 0.7) or (kc != c and kc in CLOTHING and c in CLOTHING and iou(kb, bx) > 0.8) for kc, ks, kb in kept): continue
        kept.append((c, s, bx))
    return kept


def analyze(img):
    w, h = img.size
    dets = detect(img)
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
    top_score = max(dets, key=lambda d: d[1]) if dets else None
    return {"clothing": visible, "accessory": acc_item, "frame": frame_item, "size": (w, h), "top_score": top_score[0] if top_score else None}


def central(bx, w, h):
    d = math.hypot((bx[0] + bx[2]) / 2 / w - 0.5, (bx[1] + bx[3]) / 2 / h - 0.5)
    return max(0.0, 1 - d / 0.7071)


def saved_old(a):
    if a["clothing"]: return [c for c, s, bx in a["clothing"]]
    it = a["accessory"] or a["frame"]
    return [it[0]] if it else []


def saved_new(a):
    w, h = a["size"]
    if not a["clothing"]:
        it = a["accessory"] or a["frame"]
        return [it[0]] if it else []
    cands = list(a["clothing"]) + ([a["accessory"]] if a["accessory"] else [])
    pick = max(cands, key=lambda c: (c[1] * central(c[2], w, h), c[1]))
    return [pick[0]]


def parse(name):
    parts = Path(name).stem.split("__")
    main = parts[0]
    others = parts[1].split("-") if len(parts) >= 3 and parts[1] else []
    return main, others


files = sorted(p for p in args.dir.glob("*") if p.suffix.lower() in (".jpg", ".jpeg", ".png", ".webp", ".heic"))
if not files:
    print(f"{args.dir} 에 사진이 없습니다. phone_set/README.md 의 촬영 가이드를 참고해 사진을 넣어 주세요.")
    sys.exit(0)
rows = []
times = []
for f in files:
    main, others = parse(f.name)
    if main not in NAMES and main != "none":
        print(f"건너뜀(이름 규칙에 맞지 않음): {f.name}"); continue
    img = ImageOps.exif_transpose(Image.open(f)).convert("RGB")
    if max(img.size) > args.max_side:
        sc = args.max_side / max(img.size); img = img.resize((int(img.width * sc), int(img.height * sc)), Image.BILINEAR)
    t = time.perf_counter(); a = analyze(img); times.append(time.perf_counter() - t)
    group = "없음" if main == "none" else ("함께 보임" if others else ("옷 하나" if main in CLOTHING else "소품 하나"))
    rows.append({"file": f.name, "main": main, "others": others, "group": group, "old": saved_old(a), "new": saved_new(a), "ref": [a["top_score"]] if a["top_score"] else []})

print(f"사진 {len(rows)}장 (사진당 평균 {1000 * sum(times) / len(times):.0f}ms, 최대 {1000 * max(times):.0f}ms, PC CPU)\n")
METHODS = [("수정 전 (옷이 보이면 옷 전부)", "old"), ("수정 후 (점수 x 중앙, 하나)", "new"), ("참고: v3 점수 최고 하나", "ref")]


def ok(r, key):
    """주된 물건이 정답이면 맞음. 옷/소품 하나뿐인 사진은 등록된 것에 정답이 들어 있으면 맞음(수정 전 방식은 여러 개 등록)."""
    if r["main"] == "none": return not r[key]
    return r["main"] in r[key] if key == "old" else (r[key][:1] == [r["main"]])


print(f"{'':16s}" + "".join(f"{g:>12s}" for g in GROUPS[:3]) + f"{'전체(없음 제외)':>16s}{'없음에서 등록':>14s}")
for label, key in METHODS:
    cells = []; tot = [0, 0]
    for g in GROUPS[:3]:
        sub = [r for r in rows if r["group"] == g]
        n_ok = sum(ok(r, key) for r in sub); cells.append(f"{n_ok}/{len(sub)}" if sub else "-")
        tot[0] += n_ok; tot[1] += len(sub)
    neg = [r for r in rows if r["group"] == "없음"]
    fp = sum(bool(r[key]) for r in neg)
    print(f"{label:30s}" + "".join(f"{c:>12s}" for c in cells) + f"{100 * tot[0] / tot[1]:>14.1f}%" if tot[1] else f"{label:30s}", f"{fp:>8d}/{len(neg)}")
print("\n틀린 사진 (수정 후 방식):")
bad = [r for r in rows if not ok(r, "new")]
for r in bad:
    print(f"  {r['file']:36s} 정답={r['main']:9s} 등록={r['new'] or '없음'}  (수정 전: {r['old'] or '없음'})")
if not bad:
    print("  없음")
