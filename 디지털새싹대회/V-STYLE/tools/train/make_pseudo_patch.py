"""LVIS/Objects365 학습 사진에는 사람이 입은 옷이 라벨 없이 남아 있다(소품 위주로 골랐기 때문). v3 검출기로 옷 4종을 찾아 '빠진 옷 라벨'만 채운 패치를 만든다.
기존 라벨과 겹치는(IoU>0.4) 옷 박스는 건드리지 않는다. 결과 JSON: {"lvis_123": [[클래스번호, cx, cy, w, h], ...], ...} (정규화 좌표). 연구용: v3(자체 학습 모델)의 예측이므로 틀릴 수 있다.
사용: python make_pseudo_patch.py --onnx dfine_n_fashion_v3.onnx --dirs data/_lvis_local data/o365_subset --out pseudo_clothing_patch.json --score 0.6"""
import argparse, json, sys
from pathlib import Path
import numpy as np, onnxruntime as ort
from PIL import Image
sys.stdout.reconfigure(encoding="utf-8")
p = argparse.ArgumentParser()
p.add_argument("--onnx", type=Path, required=True); p.add_argument("--dirs", type=Path, nargs="+", required=True)
p.add_argument("--out", type=Path, required=True); p.add_argument("--score", type=float, default=0.6); p.add_argument("--dress-score", type=float, default=0.8); p.add_argument("--target", choices=["clothing", "items"], default="clothing", help="items: 소품 9종을 채운다 (K-Fashion처럼 옷만 라벨된 사진용)"); p.add_argument("--apply", action="store_true", help="패치 JSON 대신 라벨 파일에 바로 덧붙인다"); p.add_argument("--splits", nargs="+", default=["train"]); p.add_argument("--limit", type=int, default=0)
a = p.parse_args()
CLOTH = {0: "top", 1: "outer", 2: "bottom", 3: "dress"}
ITEMN = ["shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove"]
if a.target == "items": CLOTH = {4 + i: n for i, n in enumerate(ITEMN)}
s = ort.InferenceSession(str(a.onnx), providers=["CPUExecutionProvider"])
def iou(x, y):
    ix = max(0.0, min(x[2], y[2]) - max(x[0], y[0])); iy = max(0.0, min(x[3], y[3]) - max(x[1], y[1])); i = ix * iy
    u = (x[2] - x[0]) * (x[3] - x[1]) + (y[2] - y[0]) * (y[3] - y[1]) - i; return i / u if u > 0 else 0.0
patch, n_img, added = {}, 0, {v: 0 for v in CLOTH.values()}
files = [f for d in a.dirs for sp in a.splits for f in sorted((d / "images" / sp).glob("*.jpg"))]
if a.limit: files = files[: a.limit]
for k, f in enumerate(files, 1):
    img = Image.open(f).convert("RGB"); w, h = img.size
    lbl = f.parent.parent.parent / "labels" / f.parent.name / (f.stem + ".txt")
    gt = []
    if lbl.exists():
        for ln in lbl.read_text().split("\n"):
            q = ln.split()
            if len(q) == 5:
                c, cx, cy, bw, bh = int(q[0]), *map(float, q[1:])
                gt.append((c, ((cx - bw / 2) * w, (cy - bh / 2) * h, (cx + bw / 2) * w, (cy + bh / 2) * h)))
    x = (np.asarray(img.resize((416, 416), Image.BILINEAR), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    lab, box, sc = s.run(None, {"images": x, "orig_target_sizes": np.array([[w, h]], dtype=np.int64)})
    new = []
    for j in np.argsort(-sc[0]):
        if sc[0][j] < a.score: break
        c = int(lab[0][j])
        if c not in CLOTH or (a.target == "clothing" and c == 3 and sc[0][j] < a.dress_score): continue
        b = tuple(float(v) for v in box[0][j])
        if (b[2] - b[0]) * (b[3] - b[1]) < (0.01 if a.target == "clothing" else 0.002) * w * h: continue
        if any(g[0] == c and iou(b, g[1]) > 0.4 for g in gt) or (a.target == "clothing" and any(g[0] in CLOTH and iou(b, g[1]) > 0.6 for g in gt)): continue
        if any(n[0] == c and iou(b, n[1]) > 0.5 for n in new): continue
        new.append((c, b))
    if new:
        patch[f.stem] = [[c, round((b[0] + b[2]) / 2 / w, 6), round((b[1] + b[3]) / 2 / h, 6), round((b[2] - b[0]) / w, 6), round((b[3] - b[1]) / h, 6)] for c, b in new]
        for c, _ in new: added[CLOTH[c]] += 1
        if a.apply:
            with open(lbl, "a", encoding="utf-8") as fh:
                fh.write("".join(f"{r[0]} {r[1]} {r[2]} {r[3]} {r[4]}" + chr(10) for r in patch[f.stem]))
    if k % 1000 == 0: print(f"{k}/{len(files)} 사진, 패치 {len(patch)}장", flush=True)
if not a.apply: a.out.write_text(json.dumps(patch), encoding="utf-8")
print(f"사진 {len(files)}장 중 {len(patch)}장에 옷 라벨 추가: {added} -> {a.out}")
