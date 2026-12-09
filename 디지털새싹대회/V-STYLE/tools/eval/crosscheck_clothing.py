"""YOLO가 상의/아우터로 본 검출 상자를 잘라 CLIP으로 다시 판정하는 효과를 잰다 (긴팔 상의 vs 긴팔 아우터 혼동 보정).

상자 안 이미지가 "재킷/코트/카디건" 쪽인지 "셔츠/니트/티셔츠" 쪽인지를 CLIP 텍스트 임베딩과 비교한다.
사용법: python crosscheck_clothing.py --clip-model ... --text-model ... --tokenizer ...
"""
import argparse, json, pickle, sys
from collections import Counter
from pathlib import Path
import numpy as np
import onnxruntime as ort
from PIL import Image
from tokenizers import Tokenizer

sys.stdout.reconfigure(encoding="utf-8")
ROOT = Path(__file__).resolve().parents[2]
S = 416
CATEGORY = {0: "상의", 1: "상의", 2: "아우터", 3: "아우터", 4: "상의", 5: "상의", 6: "하의", 7: "하의", 8: "하의",
            9: "원피스", 10: "원피스", 11: "원피스", 12: "원피스"}
TEMPLATES = ["a photo of {}", "a product photo of {} on a white background", "a photo of a person wearing {}", "a cutout image of {}"]
OUTER = ["a jacket", "a coat", "a blazer", "a cardigan", "a puffer jacket", "a windbreaker", "a trench coat"]
TOP = ["a shirt", "a t-shirt", "a sweater", "a sweatshirt", "a hoodie", "a blouse", "a knit top"]
data = Path(__file__).parent / "data"
parser = argparse.ArgumentParser()
parser.add_argument("--clip-model", type=Path, required=True)
parser.add_argument("--text-model", type=Path, required=True)
parser.add_argument("--tokenizer", type=Path, required=True)
parser.add_argument("--out-embeddings", type=Path, help="앱에 넣을 옷 종류 임베딩(JSON)을 저장")
args = parser.parse_args()

yolo = ort.InferenceSession(str(ROOT / "app/src/main/assets/deepfashion2.onnx"), providers=["CPUExecutionProvider"])
clip = ort.InferenceSession(str(args.clip_model), providers=["CPUExecutionProvider"])
text = ort.InferenceSession(str(args.text_model), providers=["CPUExecutionProvider"])
tok = Tokenizer.from_file(str(args.tokenizer))

def enc(t):
    ids = tok.encode(t).ids[:77]; a = np.zeros((1, 77), dtype=np.int64); a[0, :len(ids)] = ids
    v = text.run(None, {"input_ids": a})[0]; return (v / np.linalg.norm(v, axis=-1, keepdims=True))[0]
def group(phrases):
    v = np.mean([enc(t.format(p)) for p in phrases for t in TEMPLATES], axis=0); return v / np.linalg.norm(v)
outer_emb, top_emb = group(OUTER), group(TOP)
if args.out_embeddings:
    args.out_embeddings.write_text(json.dumps({"outer": [round(float(x), 5) for x in outer_emb], "top": [round(float(x), 5) for x in top_emb]}))

def embed_crop(img, box):
    x1, y1, x2, y2 = box
    crop = img.crop((x1, y1, x2, y2)); side = max(crop.size)
    sq = Image.new("RGB", (side, side), (255, 255, 255)); sq.paste(crop, ((side - crop.width) // 2, (side - crop.height) // 2))
    x = (np.asarray(sq.resize((256, 256), Image.BILINEAR), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    e = clip.run(None, {"pixel_values": x})[0][0]; return e / np.linalg.norm(e)
def p_outer(e):
    a, b = 100 * float(outer_emb @ e), 100 * float(top_emb @ e); m = max(a, b)
    return float(np.exp(a - m) / (np.exp(a - m) + np.exp(b - m)))

entries = [e for e in json.loads((data / "manifest.json").read_text(encoding="utf-8"))["images"] if e["kind"] in ("clothing", "negative", "negative_hard")]
cache_path = data / "results/crop_cache.pkl"
cache = pickle.loads(cache_path.read_bytes()) if cache_path.exists() else {}
for e in entries:
    if e["id"] in cache:
        continue
    img = Image.open(data / e["file"]).convert("RGB"); w, h = img.size; sc = min(S / w, S / h)
    px, py = (S - w * sc) / 2, (S - h * sc) / 2
    c = Image.new("RGB", (S, S), (114, 114, 114)); c.paste(img.resize((round(w * sc), round(h * sc)), Image.BILINEAR), (int(round(px)), int(round(py))))
    x = (np.asarray(c, dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    dets = []
    for r in yolo.run(None, {yolo.get_inputs()[0].name: x})[0][0]:
        cls, score = int(r[5]), float(r[4])
        if score < 0.5 or cls not in CATEGORY or CATEGORY[cls] not in ("상의", "아우터"):
            continue
        box = (max(0, int((r[0] - px) / sc)), max(0, int((r[1] - py) / sc)), min(w, int((r[2] - px) / sc)), min(h, int((r[3] - py) / sc)))
        if box[2] - box[0] < 16 or box[3] - box[1] < 16:
            continue
        dets.append((cls, score, p_outer(embed_crop(img, box))))
    cache[e["id"]] = dets
cache_path.write_bytes(pickle.dumps(cache))

# 평가: 검출마다 CLIP 의견으로 카테고리를 바꾼다. 상의->아우터는 p_outer >= hi, 아우터->상의는 p_outer <= lo
def found_categories(dets, hi, lo):
    found = set()
    for cls, score, p in dets:
        cat = CATEGORY[cls]
        if cat == "상의" and p >= hi: cat = "아우터"
        elif cat == "아우터" and p <= lo: cat = "상의"
        found.add(cat)
    return found

def run(hi, lo, both=False):
    hit = Counter(); total = Counter(); fp = 0; neg = 0
    for e in entries:
        dets = cache[e["id"]]
        found = found_categories(dets, hi, lo)
        if both:  # 바꾸지 않고, 애매하면 둘 다 인정
            found = {CATEGORY[c] for c, _, _ in dets} | {("아우터" if p >= hi else "상의") for c, _, p in dets if (CATEGORY[c] == "상의" and p >= hi) or (CATEGORY[c] == "아우터" and p <= lo)}
        if e["kind"] == "clothing":
            for cat in {b["expect"] for b in e["boxes"] if b["group"] == "clothing" and b["area"] >= 0.10 and b["expect"] in ("상의", "아우터")}:
                total[cat] += 1; hit[cat] += cat in found
    return hit, total

print("검출 상자 CLIP 재판정: (상의->아우터 기준 hi, 아우터->상의 기준 lo)")
h0, t0 = run(2.0, -1.0)  # 바꾸지 않음
print(f"{'바꾸지 않음':24s} 상의 {100*h0['상의']/t0['상의']:4.0f}%  아우터 {100*h0['아우터']/t0['아우터']:4.0f}%  (n={t0['상의']}/{t0['아우터']})")
for hi, lo in ((0.9, -1), (0.8, -1), (0.7, -1), (0.6, -1), (0.9, 0.1), (0.8, 0.2), (0.7, 0.3), (0.6, 0.4), (0.5, 0.5)):
    h, t = run(hi, lo)
    print(f"{'hi %.1f lo %.1f' % (hi, lo):24s} 상의 {100*h['상의']/t['상의']:4.0f}%  아우터 {100*h['아우터']/t['아우터']:4.0f}%")
print("\n애매하면 둘 다 인정(원래 판정 유지 + 추가):")
for hi, lo in ((0.8, 0.2), (0.7, 0.3), (0.6, 0.4), (0.5, 0.5)):
    h, t = run(hi, lo, both=True)
    print(f"{'hi %.1f lo %.1f' % (hi, lo):24s} 상의 {100*h['상의']/t['상의']:4.0f}%  아우터 {100*h['아우터']/t['아우터']:4.0f}%")
