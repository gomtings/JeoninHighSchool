"""소품 정답 박스를 오려 CLIP(MobileCLIP-S2, 앱과 같은 이미지 인코더)으로 종류를 맞히게 해 정확도를 잰다. 소품 검출을 '소품' 하나로 합치고 CLIP이 종류를 정하는 설계가 가능한지 보는 실험.
사용: python accessory_clip_eval.py --data data_fixed"""
import argparse, json, sys
from collections import Counter, defaultdict
from pathlib import Path
import numpy as np
import onnxruntime as ort
from PIL import Image
from tokenizers import Tokenizer
sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).parent; ROOT = HERE.parents[1]
p = argparse.ArgumentParser()
p.add_argument("--data", type=Path, default=HERE / "data_fixed")
p.add_argument("--text", type=Path, default=ROOT / "tools/train/data/_clip_text")
p.add_argument("--clip-model", type=Path, default=ROOT / "app/src/main/assets/mobileclip_s2_image.onnx")
p.add_argument("--min-area", type=float, default=0.02)
a = p.parse_args()
spec = json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]
oi_to_coarse = {oi: c["name"] for c in spec for oi in c["openimages"]}
ITEMS = ["shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove"]
PHRASES = {"shoes": ["a pair of shoes", "sneakers", "boots"], "bag": ["a handbag", "a backpack", "a shoulder bag"], "hat": ["a hat", "a cap"], "eyewear": ["glasses", "sunglasses"],
           "watch": ["a wrist watch"], "belt": ["a belt"], "necklace": ["a necklace", "a pendant necklace"], "scarf": ["a scarf"], "glove": ["gloves", "a pair of gloves"]}
TEMPL = ["a photo of {}", "a product photo of {} on a white background", "a close-up photo of {}", "a photo of a person wearing {}", "a cutout image of {}", "{} held in a hand"]
tok = Tokenizer.from_file(str(a.text / "tokenizer.json")); ts = ort.InferenceSession(str(a.text / "text_model.onnx"), providers=["CPUExecutionProvider"])
norm = lambda v: v / np.linalg.norm(v, axis=-1, keepdims=True)
def enc(t):
    ids = tok.encode(t).ids[:77]; x = np.zeros((1, 77), dtype=np.int64); x[0, :len(ids)] = ids
    return norm(ts.run(None, {"input_ids": x})[0])[0]
T = np.stack([norm(np.mean([enc(t.format(ph)) for ph in PHRASES[c] for t in TEMPL], axis=0)) for c in ITEMS])
im = ort.InferenceSession(str(a.clip_model), providers=["CPUExecutionProvider"]); nm = im.get_inputs()[0].name
def cutout(img, box):
    crop = img.crop(tuple(int(round(v)) for v in box)); s = max(crop.size)
    c = Image.new("RGB", (s, s), (255, 255, 255)); c.paste(crop, ((s - crop.width) // 2, (s - crop.height) // 2)); return c.resize((256, 256), Image.BILINEAR)
man = json.loads((a.data / "manifest.json").read_text(encoding="utf-8"))["images"]
rows = []
for e in man:
    if e["kind"] != "item": continue
    w, h = e["width"], e["height"]; img = None
    for b in e["boxes"]:
        c = oi_to_coarse.get(b["cls"])
        if c in ITEMS and b["group"] == "item" and b["area"] >= a.min_area:
            img = img or Image.open(a.data / e["file"]).convert("RGB")
            box = [b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h]
            arr = (np.asarray(cutout(img, box), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
            v = norm(im.run(None, {nm: arr})[0][0]); lg = 100 * (T @ v); pr = np.exp(lg - lg.max()); pr /= pr.sum()
            rows.append((c, ITEMS[int(pr.argmax())], float(pr.max()), min(box[2] - box[0], box[3] - box[1])))
print(f"정답 박스 {len(rows)}개")
ok = sum(r[0] == r[1] for r in rows); print(f"전체 정확도 {ok}/{len(rows)} = {ok / len(rows):.0%}")
conf = [r for r in rows if r[2] >= 0.7]; print(f"확신(0.7+) {len(conf)}개, 그중 정답 {sum(r[0]==r[1] for r in conf)} = {sum(r[0]==r[1] for r in conf)/max(1,len(conf)):.0%}")
print(f"{'클래스':9s}{'개수':>5s}{'정확도':>8s}   (가장 많이 틀린 예측)")
for c in ITEMS:
    r = [x for x in rows if x[0] == c]
    if not r: continue
    wrong = Counter(x[1] for x in r if x[1] != c).most_common(2)
    print(f"{c:9s}{len(r):5d}{sum(x[1]==c for x in r)/len(r):8.0%}   {wrong}")
print("\n작은 박스일수록 틀리나? (짧은 변 픽셀)")
for lo, hi in ((0, 40), (40, 80), (80, 160), (160, 9999)):
    r = [x for x in rows if lo <= x[3] < hi]
    if r: print(f"  {lo}~{hi}px: {len(r)}개, 정확도 {sum(x[0]==x[1] for x in r)/len(r):.0%}")
