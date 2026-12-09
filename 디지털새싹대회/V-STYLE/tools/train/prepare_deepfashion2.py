"""DeepFashion2에서 우리 클래스(상의/아우터/하의/원피스)의 박스를 골라 YOLO 형식으로 만든다. **연구용**: DeepFashion2는 연구용(비상업) 약관의 데이터다.

DeepFashion2는 구글 드라이브의 비밀번호 압축 파일이고, 비밀번호는 연구용 약관 신청 양식(https://github.com/switchablenorms/DeepFashion2)을 내야 받는다.
직접 받아서 풀면 이런 구조가 된다:  <src>/train/image/000001.jpg, <src>/train/annos/000001.json, <src>/validation/image, <src>/validation/annos
각 annos 파일: {"source": "shop"|"user", "pair_id": N, "item1": {"category_id": 1~13, "bounding_box": [x1,y1,x2,y2], ...}, "item2": ...}
사진 속 옷은 모두 라벨돼 있다 (Open Images/LVIS와 달리 빠진 라벨이 거의 없다). shop은 상점 제품 사진(펼친 옷, 마네킹), user는 입은 사진.
소품 라벨은 없다. 소매 길이는 category_id(반팔/긴팔)에서 알 수 있지만 우리 클래스는 굵게 합친다.

사용법 (PC에서 한 번): python prepare_deepfashion2.py --src D:/DeepFashion2 --out data/df2_subset --max-images 15000
  결과: <out>/images/<split>/df2_<id>.jpg (긴 변 640), labels/<split>/df2_<id>.txt, attribution.csv (kind=deepfashion2). Kaggle에는 이 폴더를 zip으로 묶어 데이터셋으로 올린다.
  검증용: --split validation --max-images 600 (같은 --out 에 val 폴더로 쓴다)
"""
import argparse
import csv
import json
import random
import sys
from pathlib import Path

from PIL import Image

sys.stdout.reconfigure(encoding="utf-8")
NAMES = ["top", "outer", "bottom", "dress", "shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove"]
# DeepFashion2 category_id -> 우리 클래스
MAP = {1: "top", 2: "top", 3: "outer", 4: "outer", 5: "top", 6: "top", 7: "bottom", 8: "bottom", 9: "bottom", 10: "dress", 11: "dress", 12: "dress", 13: "dress"}


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--src", type=Path, required=True)
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--split", default="train", choices=["train", "validation"])
    p.add_argument("--max-images", type=int, default=15000)
    p.add_argument("--shop-ratio", type=float, default=0.4, help="뽑는 사진 중 상점 제품 사진(shop) 비율")
    p.add_argument("--min-area", type=float, default=0.005)
    p.add_argument("--max-side", type=int, default=640)
    p.add_argument("--seed", type=int, default=7)
    args = p.parse_args()
    out_split = "val" if args.split == "validation" else "train"
    annos = sorted((args.src / args.split / "annos").glob("*.json"))
    print(f"어노테이션 {len(annos)}개")
    rng = random.Random(args.seed)
    shop, user = [], []
    for f in annos:
        try:
            src = json.loads(f.read_text(encoding="utf-8")).get("source", "user")
        except Exception:
            continue
        (shop if src == "shop" else user).append(f)
    rng.shuffle(shop)
    rng.shuffle(user)
    n_shop = min(len(shop), int(args.max_images * args.shop_ratio))
    chosen = shop[:n_shop] + user[: args.max_images - n_shop]
    rng.shuffle(chosen)
    img_dir, lbl_dir = args.out / "images" / out_split, args.out / "labels" / out_split
    img_dir.mkdir(parents=True, exist_ok=True)
    lbl_dir.mkdir(parents=True, exist_ok=True)
    rows, counts = [], [0] * len(NAMES)
    for k, f in enumerate(chosen, 1):
        a = json.loads(f.read_text(encoding="utf-8"))
        img_path = args.src / args.split / "image" / f"{f.stem}.jpg"
        if not img_path.exists():
            continue
        img = Image.open(img_path).convert("RGB")
        W, H = img.size
        kept = []
        for key, item in a.items():
            if not key.startswith("item") or item.get("category_id") not in MAP:
                continue
            x1, y1, x2, y2 = item["bounding_box"]
            box = (max(0.0, x1), max(0.0, y1), min(float(W), x2), min(float(H), y2))
            if (box[2] - box[0]) * (box[3] - box[1]) < args.min_area * W * H or box[2] - box[0] < 4 or box[3] - box[1] < 4:
                continue
            c = NAMES.index(MAP[item["category_id"]])
            if any(kk[0] == c and iou(kk[1:], box) > 0.7 for kk in kept):
                continue
            kept.append((c,) + box)
        if not kept:
            continue
        stem = f"df2_{f.stem}"
        img.thumbnail((args.max_side, args.max_side))
        img.save(img_dir / f"{stem}.jpg", quality=90)
        (lbl_dir / f"{stem}.txt").write_text("\n".join(
            f"{c} {(x1 + x2) / 2 / W:.6f} {(y1 + y2) / 2 / H:.6f} {(x2 - x1) / W:.6f} {(y2 - y1) / H:.6f}" for c, x1, y1, x2, y2 in kept) + "\n", encoding="utf-8")
        for c, *_ in kept:
            counts[c] += 1
        rows.append([stem, out_split, "", "DeepFashion2 (research use only)", a.get("source", ""), "deepfashion2"])
        if k % 2000 == 0:
            print(f"{k}/{len(chosen)}", flush=True)
    attribution = args.out / "attribution.csv"
    new = not attribution.exists()
    with open(attribution, "a", newline="", encoding="utf-8") as fh:
        w = csv.writer(fh)
        if new:
            w.writerow(["image_id", "split", "author", "license", "source", "kind"])
        w.writerows(rows)
    print(f"완료: {out_split} 사진 {len(rows)}장, 박스 {dict(zip(NAMES, counts))} -> {args.out}")


if __name__ == "__main__":
    main()
