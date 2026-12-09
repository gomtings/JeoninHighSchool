"""원피스/아우터/상의 구분을 검출기(v3)가 하는 것과 CLIP이 하는 것을 같은 정답 박스에서 비교한다.
검출기 쪽: 정답 박스와 IoU 0.5 이상으로 겹치는 옷 검출(점수 0.3 이상) 중 점수가 가장 높은 것의 클래스. CLIP 쪽: 박스를 앱처럼 오려 원피스/아우터/상의 문구와 비교."""
import json, pickle, sys
from collections import Counter
from pathlib import Path
import numpy as np, onnxruntime as ort
from PIL import Image
from tokenizers import Tokenizer
sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).parent; ROOT = HERE.parents[1]
data = HERE / "data_b"; cache = sys.argv[1] if len(sys.argv) > 1 else "data_b/results/dfine_v3_dets.pkl"
spec = json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]
oi = {o: c["name"] for c in spec for o in c["openimages"]}
CL = ["dress", "outer", "top"]
PH = {"dress": ["a dress", "a one-piece dress", "a long dress", "a mini dress"], "outer": ["a jacket", "a coat", "a blazer", "a cardigan"], "top": ["a shirt", "a t-shirt", "a sweater", "a blouse"]}
TP = ["a photo of {}", "a product photo of {} on a white background", "a photo of a person wearing {}"]
tok = Tokenizer.from_file(str(ROOT / "tools/train/data/_clip_text/tokenizer.json")); ts = ort.InferenceSession(str(ROOT / "tools/train/data/_clip_text/text_model.onnx"), providers=["CPUExecutionProvider"])
norm = lambda v: v / np.linalg.norm(v, axis=-1, keepdims=True)
def enc(t):
    ids = tok.encode(t).ids[:77]; x = np.zeros((1, 77), dtype=np.int64); x[0, :len(ids)] = ids
    return norm(ts.run(None, {"input_ids": x})[0])[0]
T = np.stack([norm(np.mean([enc(t.format(p)) for p in PH[c] for t in TP], axis=0)) for c in CL])
if "--app" in sys.argv:   # 앱에 실제로 넣는 임베딩(clip_item_embeddings.json 의 garments)으로 평가
    sys.argv.remove("--app")
    g = json.loads((ROOT / "tools/clip/out/clip_item_embeddings.json").read_text(encoding="utf-8"))["garments"]
    T = np.stack([norm(np.array(g[c], dtype=np.float32)) for c in CL])
im = ort.InferenceSession(str(ROOT / "app/src/main/assets/mobileclip_s2_image.onnx"), providers=["CPUExecutionProvider"]); nm = im.get_inputs()[0].name
def cutout(img, box):
    crop = img.crop(tuple(int(round(v)) for v in box)); s = max(crop.size)
    c = Image.new("RGB", (s, s), (255, 255, 255)); c.paste(crop, ((s - crop.width) // 2, (s - crop.height) // 2)); return c.resize((256, 256), Image.BILINEAR)
LG = []
def clip(img, box):
    arr = (np.asarray(cutout(img, box), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    lg = 100 * (T @ norm(im.run(None, {nm: arr})[0][0])); LG.append(lg); return CL[int(lg.argmax())]
def iou(x, y):
    ix = max(0, min(x[2], y[2]) - max(x[0], y[0])); iy = max(0, min(x[3], y[3]) - max(x[1], y[1])); i = ix * iy
    u = (x[2] - x[0]) * (x[3] - x[1]) + (y[2] - y[0]) * (y[3] - y[1]) - i; return i / u if u > 0 else 0
dets = pickle.loads(Path(cache).read_bytes())
man = json.loads((data / "manifest.json").read_text(encoding="utf-8"))["images"]
rows = []
for e in man:
    if e["kind"] != "clothing": continue
    w, h = e["width"], e["height"]; img = None
    cl = [(c, s, b) for c, s, b in dets[e["id"]] if s >= 0.3 and c in CL]
    for b in e["boxes"]:
        c = oi.get(b["cls"])
        if c not in CL or b["group"] != "clothing" or b["area"] < 0.10: continue
        g = (b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h)
        ov = [(s, cc) for cc, s, bb in cl if iou(g, bb) >= 0.5]   # IoU 0.5 이상 겹치는 옷 검출 중 점수가 가장 높은 것의 클래스
        if not ov: continue
        best = (1, max(ov)[1])          # 박스를 못 찾은 것은 구분 문제가 아니라 검출 문제라 뺀다
        img = img or Image.open(data / e["file"]).convert("RGB")
        rows.append((c, best[1], clip(img, g), LG[-1]))
print(f"정답 박스 {len(rows)}개 (원피스/아우터/상의, 화면의 10% 이상, 검출기가 위치는 맞게 찾은 것)")
for name, idx in (("검출기가 정한 클래스", 1), ("CLIP이 정한 클래스", 2)):
    ok = sum(r[0] == r[idx] for r in rows); print(f"\n{name}: {ok}/{len(rows)} = {100*ok/len(rows):.0f}%")
    for c in CL:
        sub = [r for r in rows if r[0] == c]
        if sub: print(f"  {c:6s} {len(sub):3d}개 정확도 {100*sum(r[idx]==c for r in sub)/len(sub):3.0f}%  틀린 예측 {dict(Counter(r[idx] for r in sub if r[idx]!=c))}")
# 합친 설계: 검출기가 원피스/아우터 중 하나로 찾으면 그 안에서 CLIP이 원피스 vs 아우터를 정한다
sub = [r for r in rows if r[0] in ("dress", "outer") and r[1] in ("dress", "outer")]
okd = sum(r[0] == r[1] for r in sub)
def pair(r):
    return r[2] if r[2] in ("dress", "outer") else r[1]
okc = sum(r[0] == pair(r) for r in sub)
print(f"\n[합친 설계] 검출기가 원피스/아우터로 찾은 {len(sub)}개 중: 검출기 클래스 그대로 {okd}개({100*okd/len(sub):.0f}%) vs CLIP이 원피스/아우터 중 결정 {okc}개({100*okc/len(sub):.0f}%)")

# 변형: 원피스 vs 아우터 두 개만 비교(상의 무시)하고, 확률이 margin 이상일 때만 검출기 판정을 뒤집는다
print("\n[변형] 두 개만 비교 + 뒤집는 최소 확률")
def sm(lg):
    e = np.exp(lg[:2] - lg[:2].max()); return e / e.sum()   # CL = dress, outer, top
for m in (0.5, 0.6, 0.7, 0.8, 0.9):
    ok = flips = good = 0
    for r in sub:
        p_dress = sm(r[3])[0]; cur = r[1]
        pred = cur
        if cur == "outer" and p_dress >= m: pred = "dress"
        elif cur == "dress" and (1 - p_dress) >= m: pred = "outer"
        flips += pred != cur; ok += pred == r[0]; good += (pred != cur and pred == r[0])
    print(f"  m={m}: 정확도 {ok}/{len(sub)} = {100*ok/len(sub):.1f}%  (뒤집은 {flips}개 중 맞게 뒤집은 {good}개)")
