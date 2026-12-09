"""옷 사진에서 YOLO가 낸 원본 클래스(신뢰도 0.25 이상)를 정답 라벨별로 모아, 어떤 클래스로 혼동하는지 본다."""
import json, sys
sys.stdout.reconfigure(encoding="utf-8")
from collections import Counter, defaultdict
from pathlib import Path
import numpy as np
import onnxruntime as ort
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
NAMES = ["반팔상의", "긴팔상의", "반팔아우터", "긴팔아우터", "조끼", "민소매", "반바지", "긴바지", "스커트", "반팔원피스", "긴팔원피스", "조끼원피스", "끈원피스"]
S = 416
sess = ort.InferenceSession(str(ROOT / "app/src/main/assets/deepfashion2.onnx"), providers=["CPUExecutionProvider"])
data = Path(__file__).parent / "data"
entries = [e for e in json.loads((data / "manifest.json").read_text(encoding="utf-8"))["images"] if e["kind"] == "clothing"]

def run(img):
    w, h = img.size; sc = min(S / w, S / h)
    c = Image.new("RGB", (S, S), (114, 114, 114))
    c.paste(img.resize((round(w * sc), round(h * sc)), Image.BILINEAR), (int(round((S - w * sc) / 2)), int(round((S - h * sc) / 2))))
    x = (np.asarray(c, dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    return sess.run(None, {sess.get_inputs()[0].name: x})[0][0]

table = defaultdict(Counter)   # OI 클래스 -> YOLO 최고 신뢰도 클래스 (이미지당 가장 높은 것)
nothing = Counter(); total = Counter()
for e in entries:
    img = Image.open(data / e["file"]).convert("RGB")
    det = [r for r in run(img) if r[4] >= 0.25]
    top = max(det, key=lambda r: r[4]) if det else None
    for cls in {b["cls"] for b in e["boxes"] if b["group"] == "clothing" and b["area"] >= 0.10}:
        total[cls] += 1
        if top is None: nothing[cls] += 1
        else: table[cls][f"{NAMES[int(top[5])]}"] += 1
for cls in ("Shirt", "Jacket", "Coat", "Dress", "Jeans", "Trousers", "Shorts", "Skirt", "Miniskirt"):
    if total[cls]:
        print(f"{cls:10s} n={total[cls]:3d} 못찾음={nothing[cls]:2d} | " + ", ".join(f"{k}x{v}" for k, v in table[cls].most_common(5)))
