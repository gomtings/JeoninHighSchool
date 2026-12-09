"""CLIP 세부 종류 판정(상의: 반팔/긴팔, 하의: 반바지/바지/스커트)이 얼마나 맞는지 잰다.

앱(ClipTagger.checkGarment)과 같은 방식: 옷 박스를 오려 흰 정사각형 가운데에 놓고(늘리지 않음) 256x256으로 맞춘 뒤
MobileCLIP-S2 이미지 인코더로 임베딩하고, clip_item_embeddings.json 의 subtypes 임베딩과 100배 코사인 유사도 softmax를 본다.
확신 기준(SUBTYPE_MIN_PROBABILITY)은 0.7. 정답이 없어서(평가 세트는 Open Images 옷 라벨뿐) 단계가 둘이다.

  1) python subtype_eval.py crops --data data_fixed          # 정답 박스를 오려 번호 붙은 시트와 crops.json 을 만든다. 사람이 시트를 보고 labels.json 을 적는다
  2) python subtype_eval.py score --clip-model <mobileclip_s2_image.onnx>   # labels.json 과 비교해 정확도를 낸다
labels.json 형식: {"번호": "short"|"long"|"shorts"|"pants"|"skirt"|"unclear"}
"""
import argparse
import json
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).parent
ROOT = HERE.parents[1]
p = argparse.ArgumentParser()
p.add_argument("step", choices=["crops", "score"])
p.add_argument("--data", type=Path, default=HERE / "data_fixed")
p.add_argument("--out", type=Path, default=HERE / "data/subtype_eval")
p.add_argument("--min-area", type=float, default=0.10)
p.add_argument("--clip-model", type=Path, default=ROOT / "app/src/main/assets/mobileclip_s2_image.onnx")
p.add_argument("--items", type=Path, default=ROOT / "tools/clip/out/clip_item_embeddings.json")
p.add_argument("--min-prob", type=float, default=0.7)
args = p.parse_args()
spec = json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]
oi_to_coarse = {oi: c["name"] for c in spec for oi in c["openimages"]}
args.out.mkdir(parents=True, exist_ok=True)


def cutout(img, box):
    """앱의 cutBox 와 같다: 박스 안을 오려 max(w,h) 정사각형의 가운데에 놓고 흰 배경에 합성한 뒤 256x256."""
    crop = img.crop(tuple(int(round(v)) for v in box))
    side = max(crop.size)
    canvas = Image.new("RGB", (side, side), (255, 255, 255))
    canvas.paste(crop, ((side - crop.width) // 2, (side - crop.height) // 2))
    return canvas.resize((256, 256), Image.BILINEAR)


if args.step == "crops":
    manifest = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]
    items = []
    for e in manifest:
        if e["kind"] != "clothing":
            continue
        w, h = e["width"], e["height"]
        for b in e["boxes"]:
            cls = oi_to_coarse.get(b["cls"])
            if cls in ("top", "bottom") and b["group"] == "clothing" and b["area"] >= args.min_area:
                items.append({"id": e["id"], "file": e["file"], "cls": cls, "box": [b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h]})
    for i, it in enumerate(items, 1):
        it["number"] = i
        cutout(Image.open(args.data / it["file"]).convert("RGB"), it["box"]).save(args.out / f"crop_{i:03d}.png")
    (args.out / "crops.json").write_text(json.dumps(items, ensure_ascii=False), encoding="utf-8")
    font = ImageFont.truetype("C:/Windows/Fonts/malgunbd.ttf", 26)
    T, cols, rows = 256, 4, 3
    for s in range(0, len(items), cols * rows):
        sheet = Image.new("RGB", (cols * T, rows * T), (40, 40, 40))
        d = ImageDraw.Draw(sheet)
        for j, it in enumerate(items[s : s + cols * rows]):
            x, y = (j % cols) * T, (j // cols) * T
            sheet.paste(Image.open(args.out / f"crop_{it['number']:03d}.png"), (x, y))
            d.rectangle([x, y + T - 34, x + 120, y + T], fill=(0, 0, 0))
            d.text((x + 6, y + T - 34), f"{it['number']} {'T' if it['cls'] == 'top' else 'B'}", fill="yellow", font=font)
        sheet.save(args.out / f"sheet_{s // (cols * rows) + 1:02d}.jpg", quality=85)
    print(f"상의 {sum(i['cls'] == 'top' for i in items)}개, 하의 {sum(i['cls'] == 'bottom' for i in items)}개 -> {args.out}")
else:
    import onnxruntime as ort

    items = json.loads((args.out / "crops.json").read_text(encoding="utf-8"))
    labels = json.loads((args.out / "labels.json").read_text(encoding="utf-8"))
    root = json.loads(args.items.read_text(encoding="utf-8"))
    sub = {g: [(e["label"], np.array(e["embedding"], dtype=np.float32)) for e in v] for g, v in root["subtypes"].items()}
    for g in sub:
        sub[g] = [(l, v / np.linalg.norm(v)) for l, v in sub[g]]
    sess = ort.InferenceSession(str(args.clip_model), providers=["CPUExecutionProvider"])
    name = sess.get_inputs()[0].name
    # 정답 라벨 -> 앱 세부 이름 (임베딩 파일의 label 앞부분으로 맞춘다)
    key = {"short": "반팔", "long": "긴팔", "shorts": "반바지", "pants": "슬랙스", "skirt": "스커트"}
    rows = []
    seen = []
    for it in items:
        # 같은 사진의 같은 박스가 라벨 두 개(예: Shorts와 Trousers)로 중복된 것은 한 번만 센다
        dup = any(s["id"] == it["id"] and s["cls"] == it["cls"] and all(abs(a - b) < 2 for a, b in zip(s["box"], it["box"])) for s in seen)
        seen.append(it)
        if dup:
            continue
        gold = labels.get(str(it["number"]))
        if gold is None or gold == "unclear":
            continue
        arr = (np.asarray(Image.open(args.out / f"crop_{it['number']:03d}.png").convert("RGB"), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
        emb = sess.run(None, {name: arr})[0][0]
        emb = emb / np.linalg.norm(emb)
        entries = sub[it["cls"]]
        logits = np.array([100 * float(emb @ v) for _, v in entries])
        prob = np.exp(logits - logits.max())
        prob /= prob.sum()
        best = int(prob.argmax())
        rows.append((it["number"], it["cls"], gold, entries[best][0], float(prob[best]), key[gold] in entries[best][0]))
    for cls, title in (("top", "상의 (반팔/긴팔)"), ("bottom", "하의 (반바지/바지/스커트)")):
        r = [x for x in rows if x[1] == cls]
        if not r:
            continue
        conf = [x for x in r if x[4] >= args.min_prob]
        ok = sum(x[5] for x in r)
        okc = sum(x[5] for x in conf)
        print(f"\n== {title}: 정답 있는 {len(r)}개 ==")
        print(f"  전체 정확도 {ok}/{len(r)} = {ok / len(r):.0%}")
        print(f"  확신(확률 {args.min_prob} 이상)해서 이름을 붙인 것 {len(conf)}개 ({len(conf) / len(r):.0%}), 그중 맞은 것 {okc}/{len(conf)}" + (f" = {okc / len(conf):.0%}" if conf else ""))
        from collections import Counter
        conf_matrix = Counter((x[2], x[3].split(" ")[0]) for x in r)
        for (g, pred), n in sorted(conf_matrix.items()):
            print(f"    정답 {key.get(g, g)} -> 예측 {pred}: {n}")
    (args.out / "scores.json").write_text(json.dumps(rows, ensure_ascii=False), encoding="utf-8")
