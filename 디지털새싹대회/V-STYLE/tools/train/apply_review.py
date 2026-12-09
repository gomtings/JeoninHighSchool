"""검토 결정(decisions.json)을 학습 라벨에 적용하고, 검토 결과 통계를 낸다.

기본 규칙 (decisions.json에 없는 것):
  - 빨강(모델이 찾았는데 정답에 없는 박스, 점수 --min-missing 이상): 정답에 추가한다
  - 주황(정답인데 모델이 못 찾은 박스): 유지한다
결정이 있는 사진만 바꾼다: reject(버릴 빨강 박스 번호, 예 ["r2"]), relabel(빨강 박스 번호 -> 새 클래스), delete_weak(삭제할 주황 박스 번호, 예 ["w1"]). 번호는 시트에 그려진 r1, w1.
결과: --out/labels/ (YOLO 형식, 바뀐 사진만) 와 통계 출력. 원본 data/labels는 건드리지 않는다.

사용법: python apply_review.py --pilot data/review/pilot --out data/review/pilot/fixed
"""
import argparse
import json
import sys
from collections import Counter, defaultdict
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
NAMES = ["top", "outer", "bottom", "dress", "shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove"]
parser = argparse.ArgumentParser()
parser.add_argument("--data", type=Path, default=Path(__file__).parent / "data")
parser.add_argument("--pilot", type=Path, default=Path(__file__).parent / "data/review/pilot")
parser.add_argument("--out", type=Path, default=Path(__file__).parent / "data/review/pilot/fixed")
parser.add_argument("--min-missing", type=float, default=0.6)
args = parser.parse_args()

cands = json.loads((args.data / "review/candidates.json").read_text(encoding="utf-8"))
index = json.loads((args.pilot / "index.json").read_text(encoding="utf-8"))
decisions = json.loads((args.pilot / "decisions.json").read_text(encoding="utf-8"))
decisions.pop("_note", None)
(args.out / "labels").mkdir(parents=True, exist_ok=True)

shown = Counter()       # 클래스별 빨강 박스 수
accepted = Counter()    # 클래스별 추가된 박스 수
relabeled = Counter()
rejected = Counter()
band = defaultdict(lambda: [0, 0])  # 점수 구간 -> [본 것, 추가된 것]
weak_shown = Counter()
weak_deleted = Counter()
changed = 0
for number, pid in index.items():
    v = cands[pid]
    dec = decisions.get(number, {})
    w, h = v["w"], v["h"]
    boxes = [(c, b) for c, b in v["gt"]]
    for c, b in v["weak"]:
        weak_shown[c] += 1
    delete = set(dec.get("delete_weak", []))
    delete_boxes = [(wc, wb) for k, (wc, wb) in enumerate(v["weak"], 1) if f"w{k}" in delete]
    kept_gt = []
    for c, b in boxes:
        if any(c == wc and all(abs(x - y) < 1e-3 for x, y in zip(b, wb)) for wc, wb in delete_boxes):
            weak_deleted[c] += 1
            continue
        kept_gt.append((c, b))
    added = []
    k = 0
    for c, s, b in v["missing"]:
        if s < args.min_missing:
            continue
        k += 1
        rid = f"r{k}"
        shown[c] += 1
        key = f"{int(s * 10) / 10:.1f}"
        band[key][0] += 1
        if rid in dec.get("reject", []):
            rejected[c] += 1
            continue
        new = dec.get("relabel", {}).get(rid, c)
        if new != c:
            relabeled[c] += 1
        accepted[new] += 1
        band[key][1] += 1
        added.append((new, b))
    lines = []
    for c, (x1, y1, x2, y2) in kept_gt + added:
        x1, y1, x2, y2 = max(0, x1), max(0, y1), min(w, x2), min(h, y2)
        if x2 - x1 < 2 or y2 - y1 < 2:
            continue
        lines.append(f"{NAMES.index(c)} {(x1 + x2) / 2 / w:.6f} {(y1 + y2) / 2 / h:.6f} {(x2 - x1) / w:.6f} {(y2 - y1) / h:.6f}")
    (args.out / "labels" / f"{pid}.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
    if dec or added:
        changed += 1

total_shown = sum(shown.values())
total_added = sum(accepted.values())
print(f"검토 {len(index)}장: 빨강(빠진 라벨 후보, 점수 {args.min_missing} 이상) {total_shown}개 중")
print(f"  추가 {total_added}개 (그중 클래스 바꿔서 추가 {sum(relabeled.values())}개), 버림 {sum(rejected.values())}개 -> 채택률 {total_added / total_shown:.0%}")
print("\n클래스별 채택률 (본 개수 / 버림 / 채택률)")
for c in NAMES:
    if shown[c]:
        print(f"  {c:9s} {shown[c]:4d} / {rejected[c]:3d} / {1 - rejected[c] / shown[c]:.0%}")
print("\n점수 구간별 채택률")
for k in sorted(band):
    n, a = band[k]
    print(f"  {k} 이상: {n:4d}개 중 {a:4d}개 채택 ({a / n:.0%})")
print(f"\n주황(의심스러운 정답) {sum(weak_shown.values())}개 중 {sum(weak_deleted.values())}개 삭제 ({sum(weak_deleted.values()) / max(1, sum(weak_shown.values())):.0%})")
print(f"라벨이 바뀐 사진 {changed}장 -> {args.out}/labels")
