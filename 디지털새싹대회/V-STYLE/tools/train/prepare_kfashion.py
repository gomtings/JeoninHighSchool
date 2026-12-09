"""AI Hub K-Fashion 이미지에서 상의/아우터/하의/원피스 박스를 골라 YOLO 형식 부분집합을 만든다. **연구용**: AI Hub 이용 약관(국외 서버 반출 등)을 직접 확인해야 한다.
입력은 다운로드한 zip 그대로다 (압축을 풀지 않고 읽는다): 라벨링데이터.zip(JSON) + 원천데이터.zip(사진). 사진당 클래스마다 박스 하나, 소품 라벨은 없다.
- 렉트좌표가 {}(빈 값)인데 라벨링(속성)에는 있는 옷은 박스가 빠진 것이므로 그런 사진은 건너뛴다.
- 아우터/원피스가 적어서 우선 뽑는다. 결과: <out>/images/<split>/kf_<id>.jpg (긴 변 640), labels/<split>/kf_<id>.txt, attribution.csv (kind=kfashion).
사용: python prepare_kfashion.py --labels "<...>/Validation/라벨링데이터.zip" --images "<...>/Validation/원천데이터.zip" --out data/kf_subset --n 12000 --val 400
"""
import argparse, csv, io, json, random, sys, zipfile
from pathlib import Path
from PIL import Image
sys.stdout.reconfigure(encoding="utf-8")
NAMES = ["top", "outer", "bottom", "dress", "shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove"]
KO = {"상의": 0, "아우터": 1, "하의": 2, "원피스": 3}
p = argparse.ArgumentParser()
p.add_argument("--labels", type=Path, required=True); p.add_argument("--images", type=Path, required=True); p.add_argument("--out", type=Path, required=True)
p.add_argument("--n", type=int, default=12000); p.add_argument("--val", type=int, default=400); p.add_argument("--max-side", type=int, default=640)
p.add_argument("--min-area", type=float, default=0.01); p.add_argument("--seed", type=int, default=7)
a = p.parse_args()
zl, zi = zipfile.ZipFile(a.labels), zipfile.ZipFile(a.images)
jpgs = set(zi.namelist())
cands = []   # (json 경로, 박스 {클래스번호: (x1,y1,x2,y2)}, 크기)
for n in zl.namelist():
    if not n.endswith(".json"): continue
    d = json.loads(zl.read(n).decode("utf-8"))
    info, det = d["이미지 정보"], d["데이터셋 정보"]["데이터셋 상세설명"]
    W, H = info["이미지 너비"], info["이미지 높이"]
    boxes, broken = {}, False
    for ko, c in KO.items():
        bs = [b for b in det["렉트좌표"].get(ko, []) if b]
        has_attr = any(x for x in det["라벨링"].get(ko, []))
        if has_attr and not bs: broken = True
        if bs:
            b = bs[0]; x1, y1, x2, y2 = max(0, b["X좌표"]), max(0, b["Y좌표"]), min(W, b["X좌표"] + b["가로"]), min(H, b["Y좌표"] + b["세로"])
            if (x2 - x1) * (y2 - y1) >= a.min_area * W * H and x2 - x1 > 4 and y2 - y1 > 4: boxes[c] = (x1, y1, x2, y2)
            else: broken = True
    if broken or not boxes or n[:-5] + ".jpg" not in jpgs: continue
    cands.append((n, boxes, (W, H), info["이미지 식별자"]))
print(f"쓸 수 있는 후보 {len(cands)}장")
rng = random.Random(a.seed); rng.shuffle(cands)
chosen, ids = [], set()
for cls, cap in ((1, int(a.n * 0.33)), (3, int(a.n * 0.2))):   # 적은 클래스를 먼저 채운다
    for c in cands:
        if cls in c[1] and c[3] not in ids and sum(cls in x[1] for x in chosen) < cap: chosen.append(c); ids.add(c[3])
for c in cands:
    if len(chosen) >= a.n: break
    if c[3] not in ids: chosen.append(c); ids.add(c[3])
rng.shuffle(chosen)
rows, counts = [], [0] * 13
for k, (n, boxes, (W, H), iid) in enumerate(chosen):
    split = "val" if k < a.val else "train"
    img = Image.open(io.BytesIO(zi.read(n[:-5] + ".jpg"))).convert("RGB")
    if img.size != (W, H): W, H = img.size   # 라벨 좌표는 원본 크기 기준이라 크기가 다르면 건너뛴다
    if img.size != (W, H): continue
    img.thumbnail((a.max_side, a.max_side))
    (a.out / "images" / split).mkdir(parents=True, exist_ok=True); (a.out / "labels" / split).mkdir(parents=True, exist_ok=True)
    stem = f"kf_{iid}"
    img.save(a.out / "images" / split / f"{stem}.jpg", quality=90)
    (a.out / "labels" / split / f"{stem}.txt").write_text("\n".join(f"{c} {(x1 + x2) / 2 / W:.6f} {(y1 + y2) / 2 / H:.6f} {(x2 - x1) / W:.6f} {(y2 - y1) / H:.6f}" for c, (x1, y1, x2, y2) in boxes.items()) + "\n", encoding="utf-8")
    for c in boxes: counts[c] += 1
    rows.append([stem, split, "", "AI Hub K-Fashion (research use)", "https://aihub.or.kr", "kfashion"])
    if (k + 1) % 2000 == 0: print(f"{k + 1}/{len(chosen)}", flush=True)
with open(a.out / "attribution.csv", "w", newline="", encoding="utf-8") as f:
    w = csv.writer(f); w.writerow(["image_id", "split", "author", "license", "source", "kind"]); w.writerows(rows)
print(f"완료: 사진 {len(rows)}장, 박스 {dict(zip(NAMES, counts))} -> {a.out}")
