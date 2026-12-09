"""Objects365 검증 분할(8만 장, 박스가 빠짐없이 달린 사진)에서 약한 소품 클래스 사진을 골라 YOLO 형식으로 만든다. **연구용**: 라이선스를 거르지 않는다.

Objects365에는 옷(셔츠, 재킷 등)과 스카프 라벨이 없다. 그래서 이 데이터는 소품(장갑, 목걸이, 벨트, 시계, 안경 등)을 보강하는 용도이고,
사람이 나온 사진은 입은 옷이 라벨 없이 남는다 (학습에서 옷의 빠진 라벨이 늘어난다). 그래서 약한 클래스만, 상한을 두고 쓴다.
사진은 8만 장이 51개 tar 묶음(patch)으로 나뉘어 있고 묶음째로만 받을 수 있다. 기본은 작은 v1 묶음(약 133MB x 16)만 받는다.

사용법 (PC에서 한 번): python prepare_objects365.py --ann data/_o365/zhiyuan_objv2_val.json --out data/o365_subset
  결과: <out>/images/train/o365_<id>.jpg (긴 변 640), labels/train/o365_<id>.txt, attribution.csv (kind=objects365).
  Kaggle에는 이 폴더를 zip으로 묶어 데이터셋으로 올린다.
"""
import argparse
import csv
import io
import json
import random
import sys
import tarfile
import urllib.request
from collections import defaultdict
from pathlib import Path

from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
NAMES = ["top", "outer", "bottom", "dress", "shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove"]
MAP = {  # Objects365 카테고리 -> 우리 클래스
    "Sneakers": "shoes", "Other Shoes": "shoes", "Leather Shoes": "shoes", "Boots": "shoes", "Sandals": "shoes", "High Heels": "shoes", "Slippers": "shoes",
    "Handbag/Satchel": "bag", "Backpack": "bag", "Hat": "hat", "Glasses": "eyewear", "Gloves": "glove", "Baseball Glove": "glove",
    "Necklace": "necklace", "Belt": "belt", "Watch": "watch",
}
# 사진을 고르는 기준이 되는 클래스와 상한 (약한 클래스만. 신발/모자/가방은 다른 데이터가 충분해서 기준으로 쓰지 않는다)
CAPS = {"glove": 1100, "necklace": 1300, "belt": 1000, "watch": 1500, "eyewear": 900}
BASE = "https://dorc.ks3-cn-beijing.ksyun.com/data-set/2020Objects365%E6%95%B0%E6%8D%AE%E9%9B%86/val/images"


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--ann", type=Path, required=True)
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--cache", type=Path, help="tar 묶음을 받아 둘 폴더 (기본 <out>/../_o365)")
    p.add_argument("--include-v2", action="store_true", help="큰 v2 묶음(약 566MB x 28)도 쓴다")
    p.add_argument("--min-area", type=float, default=0.003)
    p.add_argument("--max-side", type=int, default=640)
    p.add_argument("--seed", type=int, default=7)
    args = p.parse_args()
    cache = args.cache or args.out.parent / "_o365"
    cache.mkdir(parents=True, exist_ok=True)
    d = json.loads(args.ann.read_text(encoding="utf-8"))
    cat_name = {c["id"]: c["name"] for c in d["categories"]}
    images = {i["id"]: i for i in d["images"]}
    boxes = defaultdict(list)
    for a in d["annotations"]:
        n = cat_name[a["category_id"]]
        if n in MAP and not a.get("iscrowd") and a["image_id"] in images:
            im = images[a["image_id"]]
            x, y, w, h = a["bbox"]
            if w * h >= args.min_area * im["width"] * im["height"] and min(w, h) >= 4:
                boxes[a["image_id"]].append((NAMES.index(MAP[n]), x, y, x + w, y + h))
    rng = random.Random(args.seed)
    chosen = set()
    for cls, cap in CAPS.items():
        ids = [i for i, bs in boxes.items() if any(b[0] == NAMES.index(cls) for b in bs) and (args.include_v2 or "/v1/" in images[i]["file_name"])]
        rng.shuffle(ids)
        take = [i for i in ids if i in chosen][:cap]
        for i in ids:
            if len(take) >= cap:
                break
            if i not in chosen:
                take.append(i)
                chosen.add(i)
        print(f"  {cls:9s} 후보 {len(ids):5d}장 -> {len(take)}장")
    by_patch = defaultdict(list)
    for i in chosen:
        fn = images[i]["file_name"]            # images/v1/patch0/objects365_v1_00000016.jpg
        by_patch[fn.rsplit("/", 1)[0]].append(i)
    print(f"선택 {len(chosen)}장, 받을 묶음 {len(by_patch)}개")
    img_dir, lbl_dir = args.out / "images" / "train", args.out / "labels" / "train"
    img_dir.mkdir(parents=True, exist_ok=True)
    lbl_dir.mkdir(parents=True, exist_ok=True)
    rows, counts = [], [0] * len(NAMES)
    for patch_dir, ids in sorted(by_patch.items()):
        ver, patch = patch_dir.split("/")[1], patch_dir.split("/")[2]    # v1, patch0
        tar_path = cache / f"{ver}_{patch}.tar.gz"
        want = {images[i]["file_name"].rsplit("/", 1)[1]: i for i in ids}
        for attempt in range(5):   # 미러가 끊기거나 받다 만 파일이 있으면 다시 받는다
            try:
                if not tar_path.exists():
                    print(f"  받는 중: {ver}/{patch}.tar.gz", flush=True)
                    part = tar_path.with_suffix(".part")
                    urllib.request.urlretrieve(f"{BASE}/{ver}/{patch}.tar.gz", part)
                    part.replace(tar_path)
                members = []
                with tarfile.open(tar_path, "r:gz") as tar:
                    for m in tar:
                        if m.name.rsplit("/", 1)[-1] in want:
                            members.append((m.name, tar.extractfile(m).read()))
                break
            except Exception as e:
                print(f"  {ver}/{patch} 실패({attempt + 1}/5): {type(e).__name__}", flush=True)
                tar_path.unlink(missing_ok=True)
        else:
            print(f"  {ver}/{patch} 건너뜀")
            continue
        if True:
            for name_, data_ in members:
                name = name_.rsplit("/", 1)[-1]
                i = want[name]
                img = Image.open(io.BytesIO(data_)).convert("RGB")
                W, H = img.size
                kept = []
                for c, x1, y1, x2, y2 in boxes[i]:
                    box = (max(0.0, x1), max(0.0, y1), min(float(W), x2), min(float(H), y2))
                    if box[2] - box[0] < 2 or box[3] - box[1] < 2:
                        continue
                    if any(k[0] == c and iou(k[1:], box) > 0.7 for k in kept):
                        continue
                    kept.append((c,) + box)
                if not kept:
                    continue
                stem = f"o365_{i}"
                img.thumbnail((args.max_side, args.max_side))
                img.save(img_dir / f"{stem}.jpg", quality=90)
                (lbl_dir / f"{stem}.txt").write_text("\n".join(
                    f"{c} {(a + c2) / 2 / W:.6f} {(b + e) / 2 / H:.6f} {(c2 - a) / W:.6f} {(e - b) / H:.6f}" for c, a, b, c2, e in kept) + "\n", encoding="utf-8")
                for c, *_ in kept:
                    counts[c] += 1
                rows.append([stem, "train", "", "Objects365 (research use)", "https://www.objects365.org", "objects365"])
    with open(args.out / "attribution.csv", "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["image_id", "split", "author", "license", "source", "kind"])
        w.writerows(rows)
    print(f"완료: 사진 {len(rows)}장, 박스 {dict(zip(NAMES, counts))} -> {args.out}")


if __name__ == "__main__":
    main()
