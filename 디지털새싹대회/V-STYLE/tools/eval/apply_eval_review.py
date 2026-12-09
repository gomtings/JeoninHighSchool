"""평가 세트 정답 검토 결정(data/review_eval/decisions.json)을 적용해 보정한 평가 세트(data_fixed)를 만든다.

data_fixed/manifest.json 이 보정본이고, 사진(images)은 원본 data/images 를 가리키는 링크(Windows는 junction)다.
쓰는 법: 평가 스크립트에 --data data_fixed 를 붙인다 (검출 캐시는 사진 id 기준이라 그대로 쓴다).
  예) python evaluate_detector.py --dfine <onnx> --cache data/results/dfine_v4_dets.pkl --data data_fixed
규칙: 목록에 없는 타일은 빨강(두 모델 중 하나가 찾았는데 정답에 없던 박스) 전부 정답에 추가, 주황(두 모델 모두 못 찾은 정답)은 유지.
  추가할 박스가 기존 정답이나 먼저 추가한 박스와 IoU 0.8 이상 겹치면 같은 물체의 이중 라벨이라 뺀다.
"""
import json
import os
import subprocess
import sys
from collections import Counter
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).parent
ROOT = HERE.parents[1]
data = HERE / "data"
fixed = HERE / "data_fixed"
spec = json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]
oi_to_coarse = {oi: c["name"] for c in spec for oi in c["openimages"]}
canon = {c["name"]: c["openimages"][0] for c in spec}
EXPECT = {"top": "상의", "outer": "아우터", "bottom": "하의", "dress": "원피스"}
CLOTHING = set(EXPECT)

decisions = json.loads((data / "review_eval/decisions.json").read_text(encoding="utf-8"))
decisions.pop("_note", None)
cands = json.loads((data / "review_eval/candidates.json").read_text(encoding="utf-8"))
manifest = json.loads((data / "manifest.json").read_text(encoding="utf-8"))
by_id = {e["id"]: e for e in manifest["images"]}


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


added = Counter()
deleted = Counter()
dropped_dup = 0
for c in cands:
    e = by_id[c["id"]]
    dec = decisions.get(str(c["number"]), {})
    w, h = c["w"], c["h"]
    gone = {f"w{k}" for k in range(1, len(c["weak"]) + 1)} & set(dec.get("delete_weak", []))
    for k, (cls, box) in enumerate(c["weak"], 1):
        if f"w{k}" not in gone:
            continue
        for b in list(e["boxes"]):
            if oi_to_coarse.get(b["cls"]) == cls and all(abs(x - y) < 1.0 for x, y in zip((b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h), box)):
                e["boxes"].remove(b)
                deleted[cls] += 1
                break
    existing = [(oi_to_coarse[b["cls"]], (b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h)) for b in e["boxes"] if b["cls"] in oi_to_coarse]
    new_boxes = []
    for k, (cls, score, box) in enumerate(c["red"], 1):
        rid = f"r{k}"
        if rid in dec.get("reject", []):
            continue
        cls = dec.get("relabel", {}).get(rid, cls)
        if any(iou(box, g) >= 0.8 for _, g in existing) or any(iou(box, g) >= 0.8 for _, g in new_boxes):
            dropped_dup += 1
            continue
        x1, y1, x2, y2 = max(0, box[0]), max(0, box[1]), min(w, box[2]), min(h, box[3])
        new_boxes.append((cls, (x1, y1, x2, y2)))
        e["boxes"].append({"cls": canon[cls], "group": "clothing" if cls in CLOTHING else "item", "expect": EXPECT.get(cls, ""),
                           "xmin": x1 / w, "xmax": x2 / w, "ymin": y1 / h, "ymax": y2 / h, "area": (x2 - x1) * (y2 - y1) / (w * h), "added": True})
        added[cls] += 1

fixed.mkdir(exist_ok=True)
(fixed / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=1), encoding="utf-8")
for name in ("images", "results"):
    link = fixed / name
    if not link.exists():
        if os.name == "nt":
            subprocess.run(["cmd", "/c", "mklink", "/J", str(link), str(data / name)], check=True, capture_output=True)
        else:
            link.symlink_to(data / name)
print(f"추가한 박스 {sum(added.values())}개 {dict(added)}, 삭제한 정답 {sum(deleted.values())}개 {dict(deleted)}, 이중 라벨로 뺀 것 {dropped_dup}개 -> {fixed / 'manifest.json'}")
