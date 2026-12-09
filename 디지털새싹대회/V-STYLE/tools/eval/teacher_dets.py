"""DeepFashion2로 학습된 외부 YOLO26s-seg(best.onnx)를 평가 세트에 돌려, per_class_ap.py 가 읽는 캐시({id: [(클래스, 점수, 박스)]})로 저장한다.
옷 13종을 우리 4종(상의/아우터/하의/원피스)으로 합친다. 사용: python teacher_dets.py --onnx ../train/teacher_yolo26s/best.onnx --data data_fixed --out data_fixed/results/teacher_dets.pkl"""
import argparse, json, pickle, sys
from pathlib import Path
import numpy as np
import onnxruntime as ort
from PIL import Image
sys.stdout.reconfigure(encoding="utf-8")
MAP = {0: "top", 1: "top", 2: "outer", 3: "outer", 4: "top", 5: "top", 6: "bottom", 7: "bottom", 8: "bottom", 9: "dress", 10: "dress", 11: "dress", 12: "dress"}
p = argparse.ArgumentParser()
p.add_argument("--onnx", type=Path, required=True)
p.add_argument("--data", type=Path, required=True)
p.add_argument("--out", type=Path, required=True)
p.add_argument("--min-score", type=float, default=0.1)
a = p.parse_args()
s = ort.InferenceSession(str(a.onnx), providers=["CPUExecutionProvider"])
S = 416


def iou(x, y):
    ix = max(0.0, min(x[2], y[2]) - max(x[0], y[0])); iy = max(0.0, min(x[3], y[3]) - max(x[1], y[1]))
    i = ix * iy
    u = (x[2] - x[0]) * (x[3] - x[1]) + (y[2] - y[0]) * (y[3] - y[1]) - i
    return i / u if u > 0 else 0.0


def detect(img):
    w, h = img.size
    r = min(S / w, S / h)
    nw, nh = round(w * r), round(h * r)
    canvas = Image.new("RGB", (S, S), (114, 114, 114))
    px, py = (S - nw) // 2, (S - nh) // 2
    canvas.paste(img.resize((nw, nh), Image.BILINEAR), (px, py))
    x = (np.asarray(canvas, dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    o = s.run(None, {"images": x})[0][0]          # [300, 38]: x1,y1,x2,y2,score,cls,마스크계수32
    out = []
    for row in o[np.argsort(-o[:, 4])]:
        if row[4] < a.min_score:
            break
        cls = MAP.get(int(row[5]))
        if cls is None:
            continue
        box = tuple(float(v) for v in ((row[0] - px) / r, (row[1] - py) / r, (row[2] - px) / r, (row[3] - py) / r))
        box = (max(0, box[0]), max(0, box[1]), min(w, box[2]), min(h, box[3]))
        if any(c == cls and iou(box, b) > 0.7 for c, _, b in out):
            continue
        out.append((cls, float(row[4]), box))
    return out


man = json.loads((a.data / "manifest.json").read_text(encoding="utf-8"))["images"]
cache = {e["id"]: detect(Image.open(a.data / e["file"]).convert("RGB")) for e in man}
a.out.write_bytes(pickle.dumps(cache))
print(len(cache), "장 ->", a.out)
