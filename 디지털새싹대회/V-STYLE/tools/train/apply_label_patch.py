"""label_patch.json 의 라벨을 학습 라벨(YOLO 형식)에 덮어쓴다. to_coco.py 보다 먼저 실행한다.

패치에는 바뀐 사진의 라벨 파일 전체가 들어 있다 (build_label_patch.py). 학습 분할(train)에서 사진 id가 같은 파일만 덮어쓰고,
데이터에 없는 사진(다른 표본이 뽑힌 경우)은 건너뛴다. 검증 분할은 건드리지 않는다.
사용법: python apply_label_patch.py --data <데이터 폴더> --patch label_patch.json [--dry-run]
"""
import argparse
import json
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
parser = argparse.ArgumentParser()
parser.add_argument("--data", type=Path, required=True)
parser.add_argument("--patch", type=Path, default=Path(__file__).parent / "label_patch.json")
parser.add_argument("--dry-run", action="store_true")
args = parser.parse_args()

patch = json.loads(args.patch.read_text(encoding="utf-8"))
classes = json.loads((args.data / "classes.json").read_text(encoding="utf-8"))
names = [c["name"] for c in classes["classes"]] if isinstance(classes, dict) else classes
assert names == patch["classes"], f"클래스 순서가 다르다: {names} != {patch['classes']}"
label_dir = args.data / "labels" / "train"
done = missing = 0
boxes_before = boxes_after = 0
for pid, lines in patch["images"].items():
    f = label_dir / f"{pid}.txt"
    if not f.exists():
        missing += 1
        continue
    before = [t for t in f.read_text(encoding="utf-8").splitlines() if t.strip()]
    boxes_before += len(before)
    boxes_after += len(lines)
    if not args.dry_run:
        f.write_text("\n".join(lines) + "\n", encoding="utf-8")
    done += 1
print(f"패치 {len(patch['images'])}장 중 적용 {done}장, 데이터에 없어 건너뜀 {missing}장 | 박스 {boxes_before} -> {boxes_after}" + (" (dry-run, 파일은 안 바꿈)" if args.dry_run else ""))
if done < 0.9 * len(patch["images"]):
    print("경고: 90% 미만만 적용됐다. 데이터 표본이 로컬과 다르다 (--per-class/--negatives/--unworn-per-class 확인)")
