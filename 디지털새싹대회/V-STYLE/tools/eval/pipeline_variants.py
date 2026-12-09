"""v3 단독에서 v3 + CLIP(앱 흐름)으로 갈 때 재현율이 떨어지는 원인을 단계별로 풀어 보는 변형 비교.
앱 흐름(app_pipeline_blind.py)과 같은 계산을 설정으로 바꿔 가며 같은 사진에 돌린다. CLIP 계산은 박스별로 한 번만 하고 변형들이 나눠 쓴다.
평가: (사진, 항목) 재현율(모든 크기, 위치 무관, 정답 라벨 기준), 항목이 없는 사진 오탐 수, 정답에 없는 주장 수.
표본 두 개: A = 블라인드 120장(원인을 찾은 표본), B = A와 겹치지 않는 별도 표본(옷 150 + 소품 150 + 빈 장면 70장)으로 고친 효과를 검증.
사용법: python pipeline_variants.py --key llm_blind/key.json"""
import argparse, json, pickle, random, sys, time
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
ap.add_argument("--dets", type=Path, default=HERE / "data_b/results/dfine_v3_dets.pkl")
ap.add_argument("--clip", type=Path, default=ROOT / "app/src/main/assets/mobileclip_s2_image.onnx")
ap.add_argument("--items", type=Path, default=ROOT / "tools/clip/out/clip_item_embeddings.json")
ap.add_argument("--holdout", type=int, default=150, help="B 표본의 옷/소품 사진 수 (각각)")
ap.add_argument("--seed", type=int, default=11)
args = ap.parse_args()

spec = json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]
NAMES = [c["name"] for c in spec]
OI = {o: c["name"] for c in spec for o in c["openimages"]}
CLOTHING = {"top", "outer", "bottom", "dress"}
LABEL_TO_CLASS = {"운동화": "shoes", "구두": "shoes", "부츠": "shoes", "샌들/슬리퍼": "shoes", "가방 (핸드백)": "bag", "가방 (백팩)": "bag", "모자": "hat", "비니": "hat",
                  "안경/선글라스": "eyewear", "시계": "watch", "벨트": "belt", "목걸이": "necklace", "목도리/스카프": "scarf", "장갑": "glove"}
man = {e["id"]: e for e in json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]}
dets_all = pickle.loads(args.dets.read_bytes())
key = json.loads(args.key.read_text(encoding="utf-8"))
sample_a = [v["id"] for v in key.values()]
used = set(sample_a)
rng = random.Random(args.seed)
pool = lambda kinds: sorted(e["id"] for e in man.values() if e["kind"] in kinds and e["id"] not in used)
sample_b = rng.sample(pool(("clothing",)), args.holdout) + rng.sample(pool(("item",)), args.holdout) + pool(("negative", "negative_hard"))

so = ort.SessionOptions(); so.intra_op_num_threads = 4
clip = ort.InferenceSession(str(args.clip), so, providers=["CPUExecutionProvider"]); clip_in = clip.get_inputs()[0].name
J = json.loads(args.items.read_text(encoding="utf-8"))
norm = lambda v: v / np.linalg.norm(v, axis=-1, keepdims=True)
E = norm(np.array([e["embedding"] for e in J["items"]], dtype=np.float32))
ITEM = J["items"]
IS_NONE = np.array([e["none"] for e in ITEM]); IS_OBJ = np.array([bool(e.get("object")) for e in ITEM]); IS_FURN = np.array([bool(e.get("furniture")) for e in ITEM])
G = {k: norm(np.array(v, dtype=np.float32)) for k, v in J["garments"].items()}
LOGIT = 100.0
cache = {}


def embed(img):
    x = (np.asarray(img.resize((256, 256), Image.BILINEAR), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    return norm(clip.run(None, {clip_in: x})[0][0])


def softmax(l):
    p = np.exp(l - l.max()); return p / p.sum()


def square_on_white(img, box, ctx=1.0, min_region=0):
    l, t, r, b = box
    region = max(max(r - l, b - t) * ctx, min_region)
    cx, cy = (l + r) / 2, (t + b) / 2
    side = int(max(region, 8)); canvas = Image.new("RGB", (side, side), (255, 255, 255)); s = side / region
    x0, y0, x1, y1 = cx - region / 2, cy - region / 2, cx + region / 2, cy + region / 2
    sx0, sy0, sx1, sy1 = max(0, x0), max(0, y0), min(img.width, x1), min(img.height, y1)
    if ctx == 1.0:
        sx0, sy0, sx1, sy1 = max(sx0, l), max(sy0, t), min(sx1, r), min(sy1, b)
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
    return (None if (IS_NONE[k] or p < 0.6) else ITEM[k]["label"]), max(res[0][2], res[1][2]), (bool(IS_NONE[k]), p)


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


class Img:
    """사진 하나의 CLIP 계산을 필요할 때 한 번만 한다."""
    def __init__(self, iid):
        e = man[iid]; self.id = iid
        self.img = Image.open(args.data / e["file"]).convert("RGB")
        self.dets = decode(dets_all.get(iid, []), *self.img.size)
        self.clothing = {}
        for c, s, bx in self.dets:
            if c in CLOTHING and bx[2] - bx[0] >= 8 and bx[3] - bx[1] >= 8 and c not in self.clothing: self.clothing[c] = (s, bx)
        self.acc = [(c, s, bx) for c, s, bx in self.dets if c not in CLOTHING]
        self._frame = None; self._garment = {}; self._accbox = {}

    def frame(self):
        if self._frame is None: self._frame = classify_frame(self.img)
        return self._frame

    def garment(self, c):
        if c not in self._garment:
            bx = self.clothing[c][1]; e = embed(square_on_white(self.img, bx))
            p = softmax(LOGIT * (E @ e)); notc = float(p[IS_OBJ | IS_FURN].sum()); recat = None
            if c in ("dress", "outer") and "dress" in G:
                q = softmax(np.array([LOGIT * float(e @ G["dress"]), LOGIT * float(e @ G["outer"])]))
                if c == "outer" and q[0] >= 0.7: recat = "dress"
                elif c == "dress" and q[1] >= 0.7: recat = "outer"
            self._garment[c] = (notc, recat)
        return self._garment[c]

    def accbox(self, i):
        if i not in self._accbox: self._accbox[i] = classify_frame(square_on_white(self.img, self.acc[i][2], ctx=1.6, min_region=64))
        return self._accbox[i]


def run(im, cfg):
    if cfg.get("v3only"):
        return {c for c, s, bx in im.dets}
    best = {}
    for c in im.clothing:
        notc, recat = im.garment(c)
        if notc >= 0.7: continue
        cat = recat or c
        s = im.clothing[c][0]
        if cat not in best or s > best[cat]: best[cat] = s
    fv = cfg["frame_veto"]
    visible = {} if (fv is not None and best and im.frame()[1] >= fv) else best
    out = set(visible)
    if not (cfg["acc_with_clothing"] or not visible):
        return out
    boxes = range(len(im.acc)) if cfg["acc_scope"] == "all" else range(min(1, len(im.acc)))
    if cfg["acc_mode"] == "label":
        if im.acc:
            for i in boxes:
                g = im.accbox(i)[0]
                if g in LABEL_TO_CLASS: out.add(LABEL_TO_CLASS[g])
        else:
            g = im.frame()[0]
            if g in LABEL_TO_CLASS: out.add(LABEL_TO_CLASS[g])
    else:
        for i in boxes:
            none_top, p = im.accbox(i)[2]
            if not (none_top and p >= cfg["veto_p"]): out.add(im.acc[i][0])
        if not im.acc and not visible:
            g = im.frame()[0]
            if g in LABEL_TO_CLASS: out.add(LABEL_TO_CLASS[g])
    return out


VARIANTS = [
    ("0. v3 단독", {"v3only": True}),
    ("1. 앱 흐름 (현재)", dict(frame_veto=0.9, acc_mode="label", acc_with_clothing=False, acc_scope="best", veto_p=0.5)),
    ("2. 1 + 프레임 판정 끔", dict(frame_veto=None, acc_mode="label", acc_with_clothing=False, acc_scope="best", veto_p=0.5)),
    ("2b. 2 + 옷이 보여도 소품 하나(CLIP이 종류 선택, 현재 방식 유지)", dict(frame_veto=None, acc_mode="label", acc_with_clothing=True, acc_scope="best", veto_p=0.5)),
    ("2c. 2b + 소품 박스 최대 3개 전부(CLIP이 종류 선택)", dict(frame_veto=None, acc_mode="label", acc_with_clothing=True, acc_scope="all", veto_p=0.5)),
    ("3. 2 + 소품은 v3 클래스 유지, CLIP은 '배경' 거르기만", dict(frame_veto=None, acc_mode="veto", acc_with_clothing=False, acc_scope="best", veto_p=0.5)),
    ("4. 3 + 옷이 보여도 소품 하나 냄", dict(frame_veto=None, acc_mode="veto", acc_with_clothing=True, acc_scope="best", veto_p=0.5)),
    ("5. 3 + 소품 박스 전부 확인, 옷과 함께", dict(frame_veto=None, acc_mode="veto", acc_with_clothing=True, acc_scope="all", veto_p=0.5)),
    ("6. 5, 배경 거르기 기준 0.7", dict(frame_veto=None, acc_mode="veto", acc_with_clothing=True, acc_scope="all", veto_p=0.7)),
    ("7. 5, 배경 거르기 기준 0.9", dict(frame_veto=None, acc_mode="veto", acc_with_clothing=True, acc_scope="all", veto_p=0.9)),
]


def evaluate(name, ids):
    imgs = []
    t = time.perf_counter()
    for i, iid in enumerate(ids, 1):
        imgs.append(Img(iid))
    rows = {v: [0, 0, 0, 0, 0] for v, _ in VARIANTS}   # 맞힌 쌍, 정답 쌍, 빈 장면 오탐, 빈 장면 수, 정답에 없는 주장
    for im in imgs:
        e = man[im.id]; positive = e["kind"] in ("clothing", "item"); gt = {OI[b["cls"]] for b in e["boxes"] if b["cls"] in OI}
        for v, cfg in VARIANTS:
            pr = run(im, cfg); r = rows[v]
            if positive:
                r[0] += len(gt & pr); r[1] += len(gt); r[4] += len(pr - gt)
            else:
                r[3] += 1; r[2] += bool(pr)
    print(f"\n=== 표본 {name}: 사진 {len(ids)}장 (정답 쌍 {rows[VARIANTS[0][0]][1]}, 빈 장면 {rows[VARIANTS[0][0]][3]}장), 계산 {time.perf_counter() - t:.0f}초")
    print(f"{'변형':54s}{'재현율':>8s}{'빈 장면 오탐':>12s}{'정답 외 주장':>12s}")
    for v, _ in VARIANTS:
        r = rows[v]
        print(f"{v:54s}{100 * r[0] / r[1]:7.1f}%{r[2]:8d}/{r[3]:<3d}{r[4]:8d}건", flush=True)


evaluate("A (블라인드 120장)", sample_a)
evaluate("B (별도 검증 표본)", sample_b)
