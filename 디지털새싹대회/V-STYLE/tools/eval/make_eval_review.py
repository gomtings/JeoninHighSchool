"""평가 세트 정답 검토 시트를 만든다 (학습 라벨 검토와 같은 방식, tools/train/make_review_sheets.py 참고).

공정성을 위해 후보는 두 모델(v3, v4) 검출의 **합집합**에서 뽑는다 (한 모델의 검출로만 채우면 그 모델에 유리해진다).
  빨강 r1.. = 어느 한 모델이 점수 --min-score 이상으로 찾았는데 같은 클래스 정답과 IoU 0.3 미만 (빠진 라벨 후보)
  주황 w1.. = 정답인데 두 모델 모두 점수 0.2 이상 IoU 0.5로 못 찾은 것 (잘못된 정답 후보)
  초록 = 지금 정답. 타일 왼쪽 아래 번호로 사진을 가리킨다. 음성 사진(negative*)은 정답이 없는 것이 정의라서 뺀다.
결과: data/review_eval/sheet_001.jpg ... 와 candidates.json (번호 -> 사진 id, 박스)

사용법: python make_eval_review.py --dets data/results/dfine_v3_dets.pkl data/results/dfine_v4_dets.pkl
"""
import argparse
import json
import pickle
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

sys.stdout.reconfigure(encoding="utf-8")
ROOT = Path(__file__).resolve().parents[2]
parser = argparse.ArgumentParser()
parser.add_argument("--data", type=Path, default=Path(__file__).parent / "data")
parser.add_argument("--classes", type=Path, default=ROOT / "tools/train/classes.json")
parser.add_argument("--dets", type=Path, nargs="+", required=True)
parser.add_argument("--min-score", type=float, default=0.6)
parser.add_argument("--out", type=Path, default=Path(__file__).parent / "data/review_eval")
parser.add_argument("--tile", type=int, default=520)
args = parser.parse_args()

spec = json.loads(args.classes.read_text(encoding="utf-8"))["classes"]
oi_to_coarse = {oi: c["name"] for c in spec for oi in c["openimages"]}
manifest = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]
caches = [pickle.loads(p.read_bytes()) for p in args.dets]


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


cands = []
for e in manifest:
    if e["kind"] not in ("clothing", "item"):
        continue
    w, h = e["width"], e["height"]
    gt = [(oi_to_coarse[b["cls"]], (b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h)) for b in e["boxes"] if b["cls"] in oi_to_coarse]
    red = []
    for cache in caches:
        for c, s, b in sorted(cache[e["id"]], key=lambda d: -d[1]):
            if s >= args.min_score and not any(g == c and iou(b, gb) >= 0.3 for g, gb in gt) and not any(c == rc and iou(b, rb) > 0.7 for rc, _, rb in red):
                red.append((c, s, b))
    weak = []
    for g, gb in gt:
        if not any(c == g and s >= 0.2 and iou(b, gb) >= 0.5 for cache in caches for c, s, b in cache[e["id"]]):
            weak.append((g, gb))
    if red or weak:
        cands.append({"id": e["id"], "file": e["file"], "w": w, "h": h, "gt": gt, "red": red, "weak": weak})

args.out.mkdir(parents=True, exist_ok=True)
for i, c in enumerate(cands, 1):
    c["number"] = i
(args.out / "candidates.json").write_text(json.dumps(cands, ensure_ascii=False), encoding="utf-8")
print(f"평가 세트 {len(manifest)}장 중 검토 후보 {len(cands)}장 (빨강 {sum(len(c['red']) for c in cands)}개, 주황 {sum(len(c['weak']) for c in cands)}개)")

try:
    font = ImageFont.truetype("C:/Windows/Fonts/malgunbd.ttf", 18)
    big = ImageFont.truetype("C:/Windows/Fonts/malgunbd.ttf", 28)
except OSError:
    font = big = ImageFont.load_default()


def tile(c):
    img = Image.open(args.data / c["file"]).convert("RGB")
    scale = args.tile / max(c["w"], c["h"])
    img = img.resize((max(1, int(c["w"] * scale)), max(1, int(c["h"] * scale))))
    d = ImageDraw.Draw(img)

    def box(b, color, label, dashed=False):
        x1, y1, x2, y2 = [v * scale for v in b]
        if dashed:
            for x in range(int(x1), int(x2), 12):
                d.line([(x, y1), (min(x + 6, x2), y1)], fill=color, width=3)
                d.line([(x, y2), (min(x + 6, x2), y2)], fill=color, width=3)
            for y in range(int(y1), int(y2), 12):
                d.line([(x1, y), (x1, min(y + 6, y2))], fill=color, width=3)
                d.line([(x2, y), (x2, min(y + 6, y2))], fill=color, width=3)
        else:
            d.rectangle([x1, y1, x2, y2], outline=color, width=3)
        tw = d.textlength(label, font=font)
        d.rectangle([x1, y1, x1 + tw + 6, y1 + 22], fill=color)
        d.text((x1 + 3, y1 + 1), label, fill="white", font=font)

    for g, b in c["gt"]:
        box(b, (30, 160, 60), g)
    for k, (g, b) in enumerate(c["weak"], 1):
        box(b, (240, 140, 0), f"w{k} {g}", dashed=True)
    for k, (g, s, b) in enumerate(c["red"], 1):
        box(b, (220, 30, 30), f"r{k} {g} {s:.2f}")
    d.rectangle([0, img.height - 36, 70, img.height], fill=(0, 0, 0))
    d.text((6, img.height - 34), str(c["number"]), fill="yellow", font=big)
    return img


T = args.tile
tiles = [tile(c) for c in cands]
sheets = 0
for s in range(0, len(tiles), 6):
    sheet = Image.new("RGB", (3 * T, 2 * T), (40, 40, 40))
    for j, t in enumerate(tiles[s : s + 6]):
        sheet.paste(t, ((j % 3) * T, (j // 3) * T))
    sheets += 1
    sheet.save(args.out / f"sheet_{sheets:03d}.jpg", quality=82)
print(f"묶음 그림 {sheets}장 -> {args.out}")
