"""앱의 사진 분석(still) 흐름을 파이썬으로 재현해, llm_blind_eval.py 의 블라인드 120장에서 "무엇이 보이는가"를 낸다. 시간도 같이 잰다.
앱 흐름(OnDeviceAiAnalyzer, 사진 한 장):
  1. v3(D-FINE-N)가 416으로 늘린 사진을 검출한다. 점수 기준: 옷 0.5, 소품 0.5(안경 0.4). 같은 클래스 IoU>0.7, 서로 다른 옷 클래스 IoU>0.8이면 점수 높은 것만 남긴다.
     옷은 카테고리마다 점수 최고 하나, 소품은 점수 최고 하나.
  2. 옷 박스마다 CLIP이 오려 낸 박스를 본다: 일반 물체/가구 확률 0.7 이상이면 버린다. 원피스/아우터는 CLIP이 둘만 비교해 반대편이 0.7 이상이면 바꾼다.
  3. 프레임 전체를 CLIP이 본다(가운데 정사각형 + 가운데 60% 확대 두 장면): 일반 물체 확률이 0.9 이상이면 옷 검출을 전부 버린다.
  4. 옷이 하나도 안 남으면, 소품 박스가 있을 때 그 주변(1.6배)을, 없으면 프레임 전체를 CLIP이 15개 품목 중에서 고른다(확률 0.6 이상, '아무것도 아님'이 1등이면 없음).
  -> 앱은 옷이 보이면 소품을 따로 내지 않는다. 이 방식을 'app'으로 한다.
  'ext'는 앱을 확장한 변형: 소품 박스 전부를 CLIP이 확인해 '아무것도 아님'(확률 0.5 이상)이 아닌 것은 v3의 클래스로 남기고, 옷은 앱과 같다. 앱에는 없는 동작이다.
사용법: python app_pipeline_blind.py --key llm_blind/key.json --out-prefix llm_blind/v3clip"""
import argparse, json, sys, time
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).parent
ROOT = HERE.parents[1]
ap = argparse.ArgumentParser()
ap.add_argument("--key", type=Path, required=True)
ap.add_argument("--data", type=Path, default=HERE / "data_b")
ap.add_argument("--dfine", type=Path, default=ROOT / "tools/train/dfine_n_fashion_v3.onnx")
ap.add_argument("--clip", type=Path, default=ROOT / "app/src/main/assets/mobileclip_s2_image.onnx")
ap.add_argument("--items", type=Path, default=ROOT / "tools/clip/out/clip_item_embeddings.json")
ap.add_argument("--out-prefix", type=Path, required=True)
ap.add_argument("--threads", type=int, default=4)
args = ap.parse_args()

NAMES = [c["name"] for c in json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]]
CLOTHING = {"top", "outer", "bottom", "dress"}
LABEL_TO_CLASS = {"운동화": "shoes", "구두": "shoes", "부츠": "shoes", "샌들/슬리퍼": "shoes", "가방 (핸드백)": "bag", "가방 (백팩)": "bag", "모자": "hat", "비니": "hat",
                  "안경/선글라스": "eyewear", "시계": "watch", "벨트": "belt", "목걸이": "necklace", "목도리/스카프": "scarf", "장갑": "glove"}   # 귀걸이는 13개 항목에 없다
THR = {"clothing": 0.5, "accessory": 0.5, "eyewear": 0.4}
LOGIT = 100.0

so = ort.SessionOptions(); so.intra_op_num_threads = args.threads
dfine = ort.InferenceSession(str(args.dfine), so, providers=["CPUExecutionProvider"])
clip = ort.InferenceSession(str(args.clip), so, providers=["CPUExecutionProvider"])
clip_in = clip.get_inputs()[0].name
J = json.loads(args.items.read_text(encoding="utf-8"))
norm = lambda v: v / np.linalg.norm(v, axis=-1, keepdims=True)
E = norm(np.array([e["embedding"] for e in J["items"]], dtype=np.float32))
ITEM = J["items"]
IS_NONE = np.array([e["none"] for e in ITEM]); IS_OBJ = np.array([bool(e.get("object")) for e in ITEM]); IS_FURN = np.array([bool(e.get("furniture")) for e in ITEM])
G = {k: norm(np.array(v, dtype=np.float32)) for k, v in J["garments"].items()}
clip_calls = 0
EVENTS = []   # 단계별 기록(원인 분석용): (사진에서 일어난 일)


def embed(img256_source):
    """PIL 이미지(투명 없는 RGB, 이미 흰 바탕 합성) -> 256으로 늘려 CLIP 임베딩 (앱의 toInput)."""
    global clip_calls
    clip_calls += 1
    x = (np.asarray(img256_source.resize((256, 256), Image.BILINEAR), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    return norm(clip.run(None, {clip_in: x})[0][0])


def softmax(l):
    p = np.exp(l - l.max()); return p / p.sum()


def square_on_white(img, box, ctx=1.0, min_region=0):
    """박스를 가운데로 한 정사각형을 흰 바탕에 그린다. ctx=1.0이면 박스 안쪽만(앱의 cutBox), 1.6이면 주변까지(앱의 cropAroundAccessory)."""
    l, t, r, b = box
    w, h = r - l, b - t
    region = max(max(w, h) * ctx, min_region)
    cx, cy = (l + r) / 2, (t + b) / 2
    side = int(max(region, 8))
    canvas = Image.new("RGB", (side, side), (255, 255, 255))
    s = side / region
    x0, y0, x1, y1 = cx - region / 2, cy - region / 2, cx + region / 2, cy + region / 2
    sx0, sy0, sx1, sy1 = max(0, x0), max(0, y0), min(img.width, x1), min(img.height, y1)
    if ctx == 1.0:     # 박스 밖은 투명(흰색)
        sx0, sy0, sx1, sy1 = max(sx0, l), max(sy0, t), min(sx1, r), min(sy1, b)
    if sx1 > sx0 and sy1 > sy0:
        crop = img.crop((int(sx0), int(sy0), int(round(sx1)), int(round(sy1))))
        crop = crop.resize((max(1, int(round(crop.width * s))), max(1, int(round(crop.height * s)))), Image.BILINEAR)
        canvas.paste(crop, (int(round((sx0 - x0) * s)), int(round((sy0 - y0) * s))))
    return canvas


def score_items(e):
    p = softmax(LOGIT * (E @ e))
    k = int(p.argmax())
    return k, float(p[k]), float(p[IS_OBJ].sum()), float(p[IS_OBJ | IS_FURN].sum())


def classify_frame(img):
    """앱의 classifyFrame: 가운데 정사각형(384)과 가운데 60% 확대 두 장면 중 확신이 큰 쪽. (추측 품목 이름 또는 None, 일반 물체 확률, 1등 후보가 '아무것도 아님'이고 그 확률)"""
    w, h = img.size
    sc = max(384 / w, 384 / h)
    big = img.resize((max(384, int(round(w * sc))), max(384, int(round(h * sc)))), Image.BILINEAR)
    l, t = (big.width - 384) // 2, (big.height - 384) // 2
    wide = big.crop((l, t, l + 384, t + 384))
    side = int(384 * 0.6); off = (384 - side) // 2
    tight = wide.crop((off, off, off + side, off + side)).resize((384, 384), Image.BILINEAR)
    kw, pw, ow, _ = score_items(embed(wide))
    kt, pt, ot, _ = score_items(embed(tight))
    use_tight = pt > pw
    k, p = (kt, pt) if use_tight else (kw, pw)
    obj = max(ow, ot)
    guess = None if (IS_NONE[k] or p < 0.6) else ITEM[k]["label"]
    return guess, obj, (bool(IS_NONE[k]), p)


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
        lim = THR["clothing"] if c in CLOTHING else (THR["eyewear"] if c == "eyewear" else THR["accessory"])
        if s < lim: continue
        bx = [float(v) for v in boxes[0][k]]
        bx = [min(max(bx[0], 0), w), min(max(bx[1], 0), h), min(max(bx[2], 0), w), min(max(bx[3], 0), h)]
        if bx[2] - bx[0] < 4 or bx[3] - bx[1] < 4: continue
        cands.append((c, s, bx))
    kept = []
    for c, s, bx in cands:     # 점수 내림차순
        dup = any((kc == c and iou(kb, bx) > 0.7) or (kc != c and kc in CLOTHING and c in CLOTHING and iou(kb, bx) > 0.8) for kc, ks, kb in kept)
        if not dup: kept.append((c, s, bx))
    return kept


def run(img, mode):
    """mode가 app이면 앱의 흐름(옷이 없을 때만 소품), ext이면 소품 박스를 전부 확인하는 확장 흐름의 결과 집합."""
    global clip_calls
    dets = detect(img)
    clothing = {}
    for c, s, bx in dets:
        if c in CLOTHING and bx[2] - bx[0] >= 8 and bx[3] - bx[1] >= 8 and c not in clothing:
            clothing[c] = (s, bx)
    acc = [(c, s, bx) for c, s, bx in dets if c not in CLOTHING]
    best_acc = acc[0] if acc else None
    # 2. 옷 박스 확인
    items = []
    for c, (s, bx) in clothing.items():
        e = embed(square_on_white(img, bx))
        p = softmax(LOGIT * (E @ e))
        if float(p[IS_OBJ | IS_FURN].sum()) >= 0.7:
            EVENTS.append(("옷 박스를 CLIP이 일반 물체로 판단해 버림", c, round(float(p[IS_OBJ | IS_FURN].sum()), 2)))
            continue
        cat = c
        if c in ("dress", "outer") and "dress" in G:
            q = softmax(np.array([LOGIT * float(e @ G["dress"]), LOGIT * float(e @ G["outer"])]))
            if c == "outer" and q[0] >= 0.7: cat = "dress"
            elif c == "dress" and q[1] >= 0.7: cat = "outer"
            if cat != c: EVENTS.append(("원피스/아우터 재판정으로 바뀜", c + "->" + cat, round(float(q.max()), 2)))
        items.append((cat, s))
    best = {}
    for cat, s in items:
        if cat not in best or s > best[cat]: best[cat] = s
    # 3. 프레임 판정 (일반 물체 거르기)
    frame_guess, obj_p, _ = classify_frame(img)
    visible = {} if obj_p >= 0.9 else best
    if obj_p >= 0.9 and best: EVENTS.append(("프레임이 일반 물체로 판단되어 옷 전부 버림", sorted(best), round(obj_p, 2)))
    out = set(visible)
    # 4. 옷이 없을 때만 소품 (앱)
    if mode == "app" and not visible:
        if best_acc:
            g, _, _ = classify_frame(square_on_white(img, best_acc[2], ctx=1.6, min_region=64))
        else:
            g = frame_guess
        EVENTS.append(("옷이 없어서 소품 판정", (best_acc[0] if best_acc else "박스없음(프레임 전체)"), g))
        if g in LABEL_TO_CLASS:
            out.add(LABEL_TO_CLASS[g])
    # ext: 옷은 앱과 같고, 소품 박스 전부를 확인해 '아무것도 아님' 확률 0.5 이상인 것만 뺀다
    if mode == "ext":
        for c, s, bx in acc:
            _, _, (none_top, p) = classify_frame(square_on_white(img, bx, ctx=1.6, min_region=64))
            if not (none_top and p >= 0.5):
                out.add(c)
    return out


key = json.loads(args.key.read_text(encoding="utf-8"))
man = {e["id"]: e for e in json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]}
lines_app, lines_ext, times = [], [], []
for i, (name, k) in enumerate(sorted(key.items()), 1):
    e = man[k["id"]]
    img = Image.open(args.data / e["file"]).convert("RGB")
    # 앱과 같이 사진 한 장을 분석하는 시간만 잰다 (디코딩 제외). app 흐름과 ext 흐름은 각각 따로 잰다.
    clip_calls = 0; t = time.perf_counter(); app = run(img, "app"); t_app = time.perf_counter() - t; calls_app = clip_calls
    t = time.perf_counter(); dets = detect(img); t_det = time.perf_counter() - t
    clip_calls = 0; t = time.perf_counter(); ext = run(img, "ext"); t_ext = time.perf_counter() - t; calls_ext = clip_calls
    stem = name[:-4]
    EVENTS.clear(); run(img, "app"); ev_app = list(EVENTS)
    lines_app.append(f"{stem} " + (" ".join(sorted(app)) if app else "none"))
    lines_ext.append(f"{stem} " + (" ".join(sorted(ext)) if ext else "none"))
    times.append({"image": name, "app_s": round(t_app, 3), "ext_s": round(t_ext, 3), "detector_s": round(t_det, 3), "clip_calls_app": calls_app, "clip_calls_ext": calls_ext, "events_app": ev_app, "v3_dets": [(c, round(s, 2)) for c, s, _ in dets]})
    if i % 20 == 0: print(f"{i}/{len(key)}", flush=True)
Path(str(args.out_prefix) + "_app.txt").write_text("\n".join(lines_app) + "\n", encoding="utf-8")
Path(str(args.out_prefix) + "_ext.txt").write_text("\n".join(lines_ext) + "\n", encoding="utf-8")
Path(str(args.out_prefix) + "_times.json").write_text(json.dumps(times, ensure_ascii=False, indent=1), encoding="utf-8")


def stats(v):
    v = sorted(v); return f"평균 {sum(v) / len(v) * 1000:.0f}ms, 중앙값 {v[len(v) // 2] * 1000:.0f}ms, 최대 {v[-1] * 1000:.0f}ms"


print("완료")
print("검출기만 (v3):", stats([t["detector_s"] for t in times]))
print("앱 흐름 전체 (v3+CLIP):", stats([t["app_s"] for t in times]), f"CLIP 호출 평균 {sum(t['clip_calls_app'] for t in times) / len(times):.1f}회")
print("확장 흐름 (모든 소품 박스 확인):", stats([t["ext_s"] for t in times]), f"CLIP 호출 평균 {sum(t['clip_calls_ext'] for t in times) / len(times):.1f}회")
