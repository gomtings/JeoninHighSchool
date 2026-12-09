"""옷 검출 임계값을 평가 세트로 훑는다. 원본 YOLO 검출(신뢰도 0.2 이상)을 캐시해 두고 조합만 바꿔 계산한다.
일반 물체 판정(object veto)은 evaluate.py의 캐시(features.pkl)에서 가져와 최종 시스템과 같게 적용한다.

사용법: python tune_clothing.py --clip-model ... (캐시가 없으면 처음에 YOLO를 돌린다)
"""
import argparse, json, pickle, sys
from collections import Counter, defaultdict
from pathlib import Path
import numpy as np
import onnxruntime as ort
from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
ROOT = Path(__file__).resolve().parents[2]
S = 416
CATEGORY = {0: "상의", 1: "상의", 2: "아우터", 3: "아우터", 4: "상의", 5: "상의", 6: "하의", 7: "하의", 8: "하의",
            9: "원피스", 10: "원피스", 11: "원피스", 12: "원피스"}
data = Path(__file__).parent / "data"
parser = argparse.ArgumentParser()
parser.add_argument("--raw-cache", type=Path, default=data / "results/raw_detections.pkl")
parser.add_argument("--features", type=Path, default=data / "results/features.pkl")
parser.add_argument("--items", type=Path, default=ROOT / "tools/clip/out/clip_item_embeddings.json")
parser.add_argument("--object-veto", type=float, default=0.9)
args = parser.parse_args()

entries = json.loads((data / "manifest.json").read_text(encoding="utf-8"))["images"]
raw = pickle.loads(args.raw_cache.read_bytes()) if args.raw_cache.exists() else {}
if not raw:
    sess = ort.InferenceSession(str(ROOT / "app/src/main/assets/deepfashion2.onnx"), providers=["CPUExecutionProvider"])
    for e in entries:
        if e["kind"] not in ("clothing", "negative", "negative_hard"):
            continue
        img = Image.open(data / e["file"]).convert("RGB"); w, h = img.size; sc = min(S / w, S / h)
        c = Image.new("RGB", (S, S), (114, 114, 114))
        c.paste(img.resize((round(w * sc), round(h * sc)), Image.BILINEAR), (int(round((S - w * sc) / 2)), int(round((S - h * sc) / 2))))
        x = (np.asarray(c, dtype=np.float32) / 255).transpose(2, 0, 1)[None]
        det = sess.run(None, {sess.get_inputs()[0].name: x})[0][0]
        raw[e["id"]] = [(int(r[5]), float(r[4])) for r in det if r[4] >= 0.2]
    args.raw_cache.write_bytes(pickle.dumps(raw))

# 일반 물체 확률
items = json.loads(args.items.read_text(encoding="utf-8"))["items"]
emb = np.array([i["embedding"] for i in items], dtype=np.float32); emb /= np.linalg.norm(emb, axis=1, keepdims=True)
obj_idx = [k for k, i in enumerate(items) if i.get("object")]
features = pickle.loads(args.features.read_bytes())
def object_prob(key):
    _, ew, et = features[key]
    best = 0.0
    for e in (ew, et):
        l = 100 * (emb @ e); p = np.exp(l - l.max()); p /= p.sum(); best = max(best, float(p[obj_idx].sum()))
    return best
vetoed = {e["id"] for e in entries if (e["id"], "full") in features and object_prob((e["id"], "full")) >= args.object_veto}

def evaluate(base, strict):
    hit = Counter(); total = Counter(); fp = Counter(); neg = Counter()
    for e in entries:
        rows = raw.get(e["id"])
        if rows is None:
            continue
        found = set()
        if e["id"] not in vetoed:
            for cls, score in rows:
                if cls in CATEGORY and score >= strict.get(cls, base):
                    found.add(CATEGORY[cls])
        if e["kind"] == "clothing":
            for cat in {b["expect"] for b in e["boxes"] if b["group"] == "clothing" and b["area"] >= 0.10}:
                total[cat] += 1; hit[cat] += cat in found
        else:
            neg[e["kind"]] += 1; fp[e["kind"]] += bool(found)
    return hit, total, fp, neg

def line(name, base, strict):
    hit, total, fp, neg = evaluate(base, strict)
    cats = "  ".join(f"{c}{100 * hit[c] / max(1, total[c]):4.0f}%" for c in ("상의", "하의", "아우터", "원피스"))
    allr = 100 * sum(hit.values()) / max(1, sum(total.values()))
    fps = sum(fp.values()); n = sum(neg.values())
    print(f"{name:34s} 재현율 {allr:5.1f}% | {cats} | 오탐 {fps:2d}/{n} ({100 * fps / max(1, n):4.1f}%)")

print("== 기준(지금 앱): 0.5, 조끼/민소매/반팔아우터/조끼원피스/끈원피스 0.6")
line("지금 값", 0.5, {2: .6, 4: .6, 5: .6, 11: .6, 12: .6})
print("\n== 엄격 클래스 제거/조정")
line("엄격 없음 (모두 0.5)", 0.5, {})
line("조끼·민소매만 0.6", 0.5, {4: .6, 5: .6})
line("반팔아우터만 0.6", 0.5, {2: .6})
line("원피스 두 개만 0.6", 0.5, {11: .6, 12: .6})
print("\n== 기본 임계값 훑기 (엄격 없음)")
for b in (0.35, 0.4, 0.45, 0.5, 0.55, 0.6, 0.65, 0.7):
    line(f"기본 {b}", b, {})
print("\n== 기본 임계값 훑기 (지금 엄격 설정 포함)")
for b in (0.4, 0.45, 0.5, 0.55, 0.6):
    line(f"기본 {b} + 엄격(+0.1)", b, {c: b + 0.1 for c in (2, 4, 5, 11, 12)})
