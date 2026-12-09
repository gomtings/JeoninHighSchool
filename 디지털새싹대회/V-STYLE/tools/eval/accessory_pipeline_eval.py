"""소품을 '검출기는 위치만, 종류는 CLIP'으로 나누는 설계가 지금(v3 직접 분류)보다 나은지 같은 평가 세트에서 비교한다.
검출기 박스: v3 캐시에서 소품 9종 클래스의 검출을 모두 모아 클래스를 무시(위치만 사용). 각 박스를 앱과 같은 방식으로 오려 CLIP이 소품 9종/배경으로 분류.
재는 것: (1) 소품 사진의 box 재현율(IoU 0.5, 정답 클래스와 같은 종류로 분류돼야 맞음) (2) 소품 없는 장면에서 소품으로 판정된 박스가 하나라도 있는 사진 비율.
사용: python accessory_pipeline_eval.py --cache data_fixed/results/dfine_v3_dets.pkl"""
import argparse, json, pickle, sys
from collections import defaultdict
from pathlib import Path
import numpy as np, onnxruntime as ort
from PIL import Image
from tokenizers import Tokenizer
sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).parent; ROOT = HERE.parents[1]
p = argparse.ArgumentParser()
p.add_argument("--data", type=Path, default=HERE / "data_fixed"); p.add_argument("--cache", type=Path, required=True)
p.add_argument("--text", type=Path, default=ROOT / "tools/train/data/_clip_text")
p.add_argument("--clip-model", type=Path, default=ROOT / "app/src/main/assets/mobileclip_s2_image.onnx")
a = p.parse_args()
spec = json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]
oi = {o: c["name"] for c in spec for o in c["openimages"]}
ITEMS = ["shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove"]
PH = {"shoes": ["a pair of shoes", "sneakers", "boots"], "bag": ["a handbag", "a backpack", "a shoulder bag"], "hat": ["a hat", "a cap"], "eyewear": ["glasses", "sunglasses"], "watch": ["a wrist watch"],
      "belt": ["a belt"], "necklace": ["a necklace", "a pendant necklace"], "scarf": ["a scarf"], "glove": ["gloves", "a pair of gloves"]}
TP = ["a photo of {}", "a product photo of {} on a white background", "a close-up photo of {}", "a photo of a person wearing {}", "a cutout image of {}", "{} held in a hand"]
tok = Tokenizer.from_file(str(a.text / "tokenizer.json")); ts = ort.InferenceSession(str(a.text / "text_model.onnx"), providers=["CPUExecutionProvider"])
norm = lambda v: v / np.linalg.norm(v, axis=-1, keepdims=True)
def enc(t):
    ids = tok.encode(t).ids[:77]; x = np.zeros((1, 77), dtype=np.int64); x[0, :len(ids)] = ids
    return norm(ts.run(None, {"input_ids": x})[0])[0]
T = [norm(np.mean([enc(t.format(ph)) for ph in PH[c] for t in TP], axis=0)) for c in ITEMS]
bg = [np.array(e["embedding"], dtype=np.float32) for e in json.loads((ROOT / "tools/clip/out/clip_item_embeddings.json").read_text(encoding="utf-8"))["items"] if e["none"]]
T = np.stack(T + [norm(v) for v in bg]); NAMES = ITEMS + ["bg"] * len(bg)   # 배경 후보(앱의 '아무것도 아님'/'일반 물체' 문구)
im = ort.InferenceSession(str(a.clip_model), providers=["CPUExecutionProvider"]); nm = im.get_inputs()[0].name
def cutout(img, box):
    crop = img.crop(tuple(int(round(v)) for v in box)); s = max(crop.size)
    c = Image.new("RGB", (s, s), (255, 255, 255)); c.paste(crop, ((s - crop.width) // 2, (s - crop.height) // 2)); return c.resize((256, 256), Image.BILINEAR)
def classify(img, box):
    arr = (np.asarray(cutout(img, box), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    lg = 100 * (T @ norm(im.run(None, {nm: arr})[0][0])); pr = np.exp(lg - lg.max()); pr /= pr.sum(); k = int(pr.argmax())
    return NAMES[k], float(pr[k])
def iou(x, y):
    ix = max(0.0, min(x[2], y[2]) - max(x[0], y[0])); iy = max(0.0, min(x[3], y[3]) - max(x[1], y[1])); i = ix * iy
    u = (x[2] - x[0]) * (x[3] - x[1]) + (y[2] - y[0]) * (y[3] - y[1]) - i; return i / u if u > 0 else 0.0
dets = pickle.loads(a.cache.read_bytes())
man = json.loads((a.data / "manifest.json").read_text(encoding="utf-8"))["images"]
LOW = 0.2; cl = {}
for e in man:
    if e["kind"] not in ("item", "negative", "negative_hard"): continue
    cand = [(c, s, b) for c, s, b in dets[e["id"]] if c in ITEMS and s >= LOW]
    if not cand: cl[e["id"]] = []; continue
    img = Image.open(a.data / e["file"]).convert("RGB"); out = []
    for c, s, b in cand:
        k, pr = classify(img, b); out.append((c, s, b, k, pr))
    cl[e["id"]] = out
TH = (0.2, 0.3, 0.4, 0.5)
print("== 1. 소품 사진의 box 재현율 (IoU 0.5, 정답 면적 2% 이상) ==")
hdr = "검출기 점수기준".ljust(12) + "".join(f"{t:>6.1f}" for t in TH)
print(f"{'':10s}{'v3 직접':>34s}   |   {'위치만 + CLIP (CLIP 확률 0.5 이상)':s}")
tot = defaultdict(int); direct = defaultdict(lambda: defaultdict(int)); viaclip = defaultdict(lambda: defaultdict(int)); veto = defaultdict(lambda: defaultdict(int))
for e in man:
    if e["kind"] != "item": continue
    w, h = e["width"], e["height"]
    gts = [(oi[b["cls"]], (b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h)) for b in e["boxes"] if b["cls"] in oi and oi[b["cls"]] in ITEMS and b["group"] == "item" and b["area"] >= 0.02]
    for g in {c for c, _ in gts}:
        tot[g] += 1
        for t in TH:
            direct[t][g] += any(c == g and s >= t and iou(b, gb) >= 0.5 for c, s, b, k, pr in cl[e["id"]] for cc, gb in gts if cc == g)
            veto[t][g] += any(c == g and not (k == "bg" and pr >= 0.5) and s >= t and iou(b, gb) >= 0.5 for c, s, b, k, pr in cl[e["id"]] for cc, gb in gts if cc == g)
            viaclip[t][g] += any(k == g and pr >= 0.5 and s >= t and iou(b, gb) >= 0.5 for c, s, b, k, pr in cl[e["id"]] for cc, gb in gts if cc == g)
n = sum(tot.values())
print(f"{'클래스':9s}{'장수':>4s} | " + " ".join(f"{t:>5.1f}" for t in TH) + "  |  " + " ".join(f"{t:>5.1f}" for t in TH))
for g in ITEMS:
    print(f"{g:9s}{tot[g]:4d} | " + " ".join(f"{100*direct[t][g]/tot[g]:5.1f}" for t in TH) + "  |  " + " ".join(f"{100*viaclip[t][g]/tot[g]:5.1f}" for t in TH))
print("  [v3 클래스 유지 + CLIP이 '배경'(p>=0.5)이라 한 박스만 제거]"); print(f"{'전체':9s}{n:4d} | " + " ".join(f"{100*sum(veto[t].values())/n:5.1f}" for t in TH))
print(f"{'전체':9s}{n:4d} | " + " ".join(f"{100*sum(direct[t].values())/n:5.1f}" for t in TH) + "  |  " + " ".join(f"{100*sum(viaclip[t].values())/n:5.1f}" for t in TH))
print("\n== 2. 소품 없는 장면(책상/실내 50 + 일반 50)에서 소품 검출이 하나라도 있는 사진 ==")
neg = [e for e in man if e["kind"] in ("negative", "negative_hard")]
print(f"{'':16s}" + " ".join(f"{t:>5.1f}" for t in TH) + "   (v3 직접 | 위치만+CLIP 0.5 | CLIP 0.7)")
for lab, f in (("v3 직접", lambda s, k, pr: True), ("v3+배경 제거 p>=0.5", lambda s, k, pr: not (k == "bg" and pr >= 0.5)), ("CLIP 소품 판정 p>=0.5", lambda s, k, pr: k != "bg" and pr >= 0.5), ("CLIP 소품 판정 p>=0.7", lambda s, k, pr: k != "bg" and pr >= 0.7)):
    print(f"{lab:16s}" + " ".join(f"{100*sum(any(s >= t and f(s, k, pr) for c, s, b, k, pr in cl[e['id']]) for e in neg)/len(neg):5.1f}" for t in TH))
