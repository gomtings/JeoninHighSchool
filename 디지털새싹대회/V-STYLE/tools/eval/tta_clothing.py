"""정지 사진에서 좌우반전 TTA(원본과 반전을 함께 추론해 카테고리별 최고 신뢰도를 쓴다)의 효과를 잰다."""
import json, pickle, sys
from pathlib import Path
import numpy as np
import onnxruntime as ort
from PIL import Image, ImageOps
sys.stdout.reconfigure(encoding="utf-8")
ROOT = Path(__file__).resolve().parents[2]
S = 416
CATEGORY = {0: "상의", 1: "상의", 2: "아우터", 3: "아우터", 4: "상의", 5: "상의", 6: "하의", 7: "하의", 8: "하의", 9: "원피스", 10: "원피스", 11: "원피스", 12: "원피스"}
STRICT = {2: .6, 4: .6, 5: .6}
data = Path(__file__).parent / "data"
sess = ort.InferenceSession(str(ROOT / "app/src/main/assets/deepfashion2.onnx"), providers=["CPUExecutionProvider"])
entries = [e for e in json.loads((data / "manifest.json").read_text(encoding="utf-8"))["images"] if e["kind"] in ("clothing", "negative", "negative_hard")]

def scores(img):
    w, h = img.size; sc = min(S / w, S / h)
    c = Image.new("RGB", (S, S), (114, 114, 114)); c.paste(img.resize((round(w * sc), round(h * sc)), Image.BILINEAR), (int(round((S - w * sc) / 2)), int(round((S - h * sc) / 2))))
    x = (np.asarray(c, dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    best = {}
    for r in sess.run(None, {sess.get_inputs()[0].name: x})[0][0]:
        cls, s = int(r[5]), float(r[4])
        if cls in CATEGORY and s >= max(0.3, 0.0):
            cat = CATEGORY[cls]
            if s >= STRICT.get(cls, 0.5) or True:
                best.setdefault(cat, []).append((cls, s))
    return best

def found(best, thr):
    out = set()
    for cat, lst in best.items():
        if any(s >= STRICT.get(cls, thr) for cls, s in lst): out.add(cat)
    return out

cache = {}
for e in entries:
    img = Image.open(data / e["file"]).convert("RGB")
    cache[e["id"]] = (scores(img), scores(ImageOps.mirror(img)))

def metrics(mode, thr=0.5):
    hit = total = fp = neg = 0
    for e in entries:
        a, b = cache[e["id"]]
        f = found(a, thr)
        if mode == "tta":
            # 원본과 반전 중 하나라도 인정되면 인정 (최고 신뢰도를 쓰는 것과 같다)
            f = f | found(b, thr)
        elif mode == "tta_avg":
            # 두 장면 모두에서 카테고리가 나오고 평균 신뢰도가 기준 이상일 때
            f = set()
            for cat in set(a) | set(b):
                sa = max([s for _, s in a.get(cat, [])] or [0]); sb = max([s for _, s in b.get(cat, [])] or [0])
                if (sa + sb) / 2 >= thr: f.add(cat)
        if e["kind"] == "clothing":
            truth = {x["expect"] for x in e["boxes"] if x["group"] == "clothing" and x["area"] >= 0.10}
            total += len(truth); hit += len(truth & f)
        else:
            neg += 1; fp += bool(f)
    return 100 * hit / total, fp, neg

print("(일반 물체 판정은 적용하지 않은 YOLO 단독 비교)")
for mode in ("single", "tta", "tta_avg"):
    for thr in (0.5, 0.55, 0.6):
        r, fp, neg = metrics(mode, thr)
        print(f"{mode:8s} 기준 {thr:.2f}  재현율 {r:5.1f}%  오탐 {fp}/{neg}")
