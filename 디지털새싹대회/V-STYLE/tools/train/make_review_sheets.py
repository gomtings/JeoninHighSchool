"""검토 후보 사진을 박스를 그려 넣은 묶음 그림으로 만든다 (한 장에 6장, 3x2).

초록 박스 = 지금 학습 라벨(정답), 빨강 박스 = 모델이 찾았는데 정답에 없는 것(빠진 라벨 후보, 점수 표시),
주황 점선 = 정답인데 모델이 못 찾은 것(의심스러운 정답). 타일 왼쪽 위의 번호로 사진을 가리킨다.

사용법: python make_review_sheets.py --count 300 --seed 1 --out data/review/pilot
  결과: sheet_001.jpg ... 와 index.json (번호 -> 사진 id)
"""
import argparse
import json
import random
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

sys.stdout.reconfigure(encoding="utf-8")
parser = argparse.ArgumentParser()
parser.add_argument("--data", type=Path, default=Path(__file__).parent / "data")
parser.add_argument("--count", type=int, default=300)
parser.add_argument("--seed", type=int, default=1)
parser.add_argument("--out", type=Path, default=Path(__file__).parent / "data/review/pilot")
parser.add_argument("--min-missing", type=float, default=0.6, help="빠진 라벨 후보로 칠 최소 점수 (이 이상인 것이 있는 사진만 고른다)")
parser.add_argument("--tile", type=int, default=520)
parser.add_argument("--start", type=int, default=0, help="번호 시작값 (이어서 만들 때)")
parser.add_argument("--redo", type=Path, help="이전 index.json. 이 번호/사진 그대로, --only 로 고른 번호만 다시 그린다 (박스마다 r1,w1 번호를 붙인다)")
parser.add_argument("--only", help="--redo 와 함께 쓸 번호 목록(쉼표). 예: 1,2,4")
args = parser.parse_args()

cands = json.loads((args.data / "review" / "candidates.json").read_text(encoding="utf-8"))
if args.redo:
    old = json.loads(args.redo.read_text(encoding="utf-8"))
    nums = [n.strip() for n in args.only.split(",")]
    chosen = [old[n] for n in nums]
    numbers = [int(n) for n in nums]
else:
    numbers = None
random.seed(args.seed)
strong = [k for k, v in cands.items() if any(s >= args.min_missing for _, s, _ in v["missing"])]
weak_only = [k for k, v in cands.items() if v["weak"] and k not in set(strong)]
random.shuffle(strong)
random.shuffle(weak_only)
n_weak = args.count // 4
if not args.redo:
    chosen = strong[: args.count - n_weak] + weak_only[:n_weak]
    random.shuffle(chosen)
print(f"후보 {len(cands)}장 중 강한 빠진 라벨 후보 {len(strong)}장, 의심스러운 정답만 있는 사진 {len(weak_only)}장 -> {len(chosen)}장 선택")

args.out.mkdir(parents=True, exist_ok=True)
try:
    font = ImageFont.truetype("C:/Windows/Fonts/malgunbd.ttf", 18)
    big = ImageFont.truetype("C:/Windows/Fonts/malgunbd.ttf", 28)
except OSError:
    font = big = ImageFont.load_default()


def tile(pid, number):
    v = cands[pid]
    img = Image.open(args.data / "images" / "train" / f"{pid}.jpg").convert("RGB")
    w, h = img.size
    scale = args.tile / max(w, h)
    img = img.resize((max(1, int(w * scale)), max(1, int(h * scale))))
    d = ImageDraw.Draw(img)

    def box(b, color, label, dashed=False):
        x1, y1, x2, y2 = [c * scale for c in b]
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

    for c, b in v["gt"]:
        box(b, (30, 160, 60), c)
    for k, (c, b) in enumerate(v["weak"], 1):
        box(b, (240, 140, 0), f"w{k} {c}", dashed=True)
    k = 0
    for c, s, b in v["missing"]:
        if s >= args.min_missing:
            k += 1
            box(b, (220, 30, 30), f"r{k} {c} {s:.2f}")
    d.rectangle([0, img.height - 36, 70, img.height], fill=(0, 0, 0))
    d.text((6, img.height - 34), str(number), fill="yellow", font=big)
    return img


index = {}
tiles = []
for i, pid in enumerate(chosen):
    number = numbers[i] if numbers else args.start + i + 1
    index[number] = pid
    tiles.append(tile(pid, number))
sheets = 0
T = args.tile
for s in range(0, len(tiles), 6):
    sheet = Image.new("RGB", (3 * T, 2 * T), (40, 40, 40))
    for j, t in enumerate(tiles[s : s + 6]):
        sheet.paste(t, ((j % 3) * T, (j // 3) * T))
    sheets += 1
    sheet.save(args.out / f"sheet_{sheets:03d}.jpg", quality=82)
(args.out / "index.json").write_text(json.dumps(index, ensure_ascii=False, indent=0), encoding="utf-8")
print(f"묶음 그림 {sheets}장 -> {args.out}")
