"""라벨 검토 결과를 학습 라벨에 넣을 수 있는 패치(label_patch.json)로 만든다.

규칙
  - 눈으로 검토한 사진(pilot, 300장): apply_review.py 가 만든 라벨(pilot/fixed/labels)을 그대로 쓴다.
  - 나머지 학습 사진: 모델이 점수 --min-score 이상으로 찾았는데 정답에 없는 박스 중, 검토에서 채택률이 높았던
    클래스(top, outer, bottom, shoes, bag)만 정답에 추가한다. 다른 클래스(dress, hat, eyewear, glove 등)는 오탐이 많아 추가하지 않는다.
  - 추가할 박스끼리, 또는 기존 정답과 클래스에 상관없이 IoU 0.8 이상 겹치면 같은 물체의 이중 라벨이라 점수 높은 것만 둔다.
  - 정답 삭제는 하지 않는다 (의심스러운 정답 중 실제 오라벨은 12%뿐이었다).
  - 검증 분할(val)은 건드리지 않는다. v3와 같은 기준으로 비교하기 위해서다.
결과: label_patch.json = {"min_score":..., "classes":[...], "images": {사진 id: [YOLO 라벨 줄, ...]}}  (바뀐 사진의 라벨 파일 전체)
사용법: python build_label_patch.py && python apply_label_patch.py --data data  (후자는 로컬 확인용)
"""
import argparse
import json
import sys
from collections import Counter
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
NAMES = ["top", "outer", "bottom", "dress", "shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove"]
SAFE = ("top", "outer", "bottom", "shoes", "bag")
parser = argparse.ArgumentParser()
parser.add_argument("--data", type=Path, default=Path(__file__).parent / "data")
parser.add_argument("--min-score", type=float, default=0.6)
parser.add_argument("--out", type=Path, default=Path(__file__).parent / "label_patch.json")
args = parser.parse_args()


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


def line(c, b, w, h):
    x1, y1, x2, y2 = max(0, b[0]), max(0, b[1]), min(w, b[2]), min(h, b[3])
    return f"{NAMES.index(c)} {(x1 + x2) / 2 / w:.6f} {(y1 + y2) / 2 / h:.6f} {(x2 - x1) / w:.6f} {(y2 - y1) / h:.6f}"


cands = json.loads((args.data / "review/candidates.json").read_text(encoding="utf-8"))
pilot_dir = args.data / "review/pilot/fixed/labels"
pilot_ids = set(json.loads((args.data / "review/pilot/index.json").read_text(encoding="utf-8")).values())
patch = {}
added = Counter()
for pid, v in cands.items():
    w, h = v["w"], v["h"]
    if pid in pilot_ids:
        text = (pilot_dir / f"{pid}.txt").read_text(encoding="utf-8").strip()
        patch[pid] = [t for t in text.splitlines() if t]
        continue
    keep = []
    for c, s, b in sorted(v["missing"], key=lambda m: -m[1]):
        if s < args.min_score or c not in SAFE:
            continue
        if (b[2] - b[0]) * (b[3] - b[1]) < 0.005 * w * h or min(b[2] - b[0], b[3] - b[1]) < 4:
            continue
        if any(iou(b, g) >= 0.8 for _, g in v["gt"]) or any(iou(b, k[2]) >= 0.8 for k in keep):
            continue
        keep.append((c, s, b))
    if not keep:
        continue
    lines = [line(c, b, w, h) for c, b in v["gt"]] + [line(c, b, w, h) for c, _, b in keep]
    patch[pid] = lines
    for c, _, _ in keep:
        added[c] += 1

args.out.write_text(json.dumps({"min_score": args.min_score, "classes": NAMES, "images": patch}, ensure_ascii=False), encoding="utf-8")
print(f"패치 사진 {len(patch)}장 (눈으로 검토한 {len(pilot_ids)}장 포함) -> {args.out} ({args.out.stat().st_size / 1e6:.1f}MB)")
print("자동으로 추가한 박스 (검토 사진 제외):", dict(added), f"합계 {sum(added.values())}개")
