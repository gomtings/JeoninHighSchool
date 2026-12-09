"""Fashionpedia에서 **상업 이용이 허용되는 사진만** 골라 학습 데이터에 더한다 (prepare_openimages_train.py 다음에 같은 --out 으로 실행).

라이선스: 어노테이션은 CC BY 4.0이지만 **사진은 사진마다 라이선스가 다르다** (어노테이션 파일의 images[].license).
검증 분할 1,158장 기준으로 55%가 CC BY-NC-ND, 10%가 CC BY-NC 등 비상업/변형 금지라서 전체를 쓰면 안 된다.
기본은 사이트 자체 라이선스로 상업 이용이 허용되고 저작자 표시 의무가 없는 Unsplash(7), Pexels(8), Freestocks(9), Burst(10)만 쓴다.
  --licenses 로 바꿀 수 있다. CC BY(0)는 작가 이름이 어노테이션에 없고 Flickr 주소만 있어서 기본에서 뺐다. SA/NC/ND는 쓸 수 없다.
이 사이트들의 사진은 원본 주소가 사이트 첫 화면뿐이라 개별 내려받기가 안 되므로, 공식 이미지 zip(train 약 3.3GB, val 약 0.24GB)을 받아 필요한 사진만 꺼낸다.

클래스 매핑은 MAPPING 참고 (굵은 클래스 13개 중 목걸이는 Fashionpedia에 없다). 넥타이, 양말, 우산 등 우리 클래스가 아닌 것과
소매/깃 같은 옷의 부분은 라벨에서 뺀다. Fashionpedia는 사진 속 옷을 빠짐없이 라벨해서 Open Images보다 라벨이 완전하다.

사용법: python prepare_fashionpedia.py --out data            (prepare_openimages_train.py 와 같은 --out)
  빠른 시험: --val-only --max-images 30
필요 패키지: Pillow
"""
import argparse
import csv
import io
import json
import random
import urllib.request
import zipfile
from pathlib import Path

from PIL import Image

BASE = "https://s3.amazonaws.com/ifashionist-dataset/"
SETS = {   # 분할 이름 -> (어노테이션, 이미지 zip)
    "train": ("annotations/instances_attributes_train2020.json", "images/train2020.zip"),
    "val": ("annotations/instances_attributes_val2020.json", "images/val_test2020.zip"),
}
# Fashionpedia 클래스 이름 -> 우리 굵은 클래스 이름 (tools/train/classes.json)
MAPPING = {
    "shirt, blouse": "top", "top, t-shirt, sweatshirt": "top", "sweater": "top", "vest": "top",
    "jacket": "outer", "cardigan": "outer", "coat": "outer", "cape": "outer",
    "pants": "bottom", "shorts": "bottom", "skirt": "bottom",
    "dress": "dress", "jumpsuit": "dress",
    "shoe": "shoes", "bag, wallet": "bag", "hat": "hat", "glasses": "eyewear", "watch": "watch",
    "belt": "belt", "scarf": "scarf", "glove": "glove",
}
LICENSE_NAMES = {0: "CC BY 2.0", 6: "Public Domain", 7: "Unsplash License", 8: "Pexels License", 9: "Freestocks Terms", 10: "Burst Terms"}
SITE = {0: "flickr", 6: "public domain", 7: "https://unsplash.com", 8: "https://www.pexels.com", 9: "https://freestocks.org", 10: "https://burst.shopify.com"}


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


def download(url, path):
    if path.exists():
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    print(f"   받는 중: {url}")
    tmp = path.with_suffix(path.suffix + ".part")
    with urllib.request.urlopen(url, timeout=120) as response, open(tmp, "wb") as f:
        while chunk := response.read(1 << 20):
            f.write(chunk)
    tmp.rename(path)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, default=Path(__file__).parent / "data")
    parser.add_argument("--cache", type=Path, help="어노테이션/zip을 받아 둘 폴더 (기본: <out>/../_fashionpedia_cache)")
    parser.add_argument("--licenses", default="7,8,9,10", help="쓸 사진의 license 번호 (쉼표). 7 Unsplash, 8 Pexels, 9 Freestocks, 10 Burst, 0 CC BY(Flickr), 6 Public Domain")
    parser.add_argument("--all-licenses", action="store_true", help="연구용: 사진 라이선스를 거르지 않고 전부 쓴다 (비상업 SA/NC/ND 포함). 이 데이터로 학습한 모델은 상업 배포용으로 쓰면 안 된다")
    parser.add_argument("--min-area", type=float, default=0.005, help="박스가 화면의 이 비율 이상이어야 쓴다")
    parser.add_argument("--max-side", type=int, default=640)
    parser.add_argument("--val-ratio", type=float, default=0.05, help="가져온 사진 중 검증용으로 돌릴 비율")
    parser.add_argument("--val-only", action="store_true", help="검증 분할(작음)만 쓴다 (시험용)")
    parser.add_argument("--max-images", type=int, default=0, help="이 장수까지만 (시험용)")
    parser.add_argument("--seed", type=int, default=7)
    args = parser.parse_args()
    rng = random.Random(args.seed)
    allowed = {int(x) for x in args.licenses.split(",")}
    assert args.all_licenses or allowed <= set(LICENSE_NAMES), f"쓸 수 없는 라이선스 번호: {allowed - set(LICENSE_NAMES)} (SA/NC/ND는 쓰지 않는다. 연구용이면 --all-licenses)"
    lic_names = {}   # 어노테이션 파일의 라이선스 이름 (--all-licenses 때 출처 기록용)
    cache = args.cache or args.out.parent / "_fashionpedia_cache"

    names = json.loads((args.out / "classes.json").read_text(encoding="utf-8"))   # prepare_openimages_train.py 가 만든 것
    index = {n: i for i, n in enumerate(names)}
    assert set(MAPPING.values()) <= set(index), "classes.json 의 클래스와 MAPPING 이 맞지 않는다"

    for sub in ("train", "val"):
        (args.out / "images" / sub).mkdir(parents=True, exist_ok=True)
        (args.out / "labels" / sub).mkdir(parents=True, exist_ok=True)

    written = []   # (image_id, split, license 번호)
    per_class = {n: 0 for n in names}
    for set_name, (ann_path, zip_path) in SETS.items():
        if args.val_only and set_name != "val":
            continue
        print(f"== Fashionpedia {set_name} ==")
        download(BASE + ann_path, cache / Path(ann_path).name)
        data = json.loads((cache / Path(ann_path).name).read_text(encoding="utf-8"))
        cat_to_class = {c["id"]: MAPPING[c["name"]] for c in data["categories"] if c["name"] in MAPPING}
        lic_names.update({l["id"]: l["name"] for l in data.get("licenses", [])})
        images = {i["id"]: i for i in data["images"] if args.all_licenses or i["license"] in allowed}
        print(f"   사진 {len(data['images'])}장 중 허용 라이선스 {len(images)}장")
        boxes = {}
        for a in data["annotations"]:
            if a["image_id"] not in images or a["category_id"] not in cat_to_class or a.get("iscrowd"):
                continue
            im = images[a["image_id"]]
            x, y, w, h = a["bbox"]
            if w * h < args.min_area * im["width"] * im["height"]:
                continue
            boxes.setdefault(a["image_id"], []).append((cat_to_class[a["category_id"]], x, y, x + w, y + h))
        del data
        ids = sorted(i for i in images if i in boxes)   # 우리 클래스가 하나도 없는 사진은 뺀다
        rng.shuffle(ids)
        if args.max_images:
            ids = ids[: args.max_images]
        print(f"   옷/소품 박스가 있는 사진 {len(ids)}장")

        download(BASE + zip_path, cache / Path(zip_path).name)
        with zipfile.ZipFile(cache / Path(zip_path).name) as z:
            members = {Path(n).name: n for n in z.namelist() if n.lower().endswith((".jpg", ".jpeg", ".png"))}
            for image_id in ids:
                im = images[image_id]
                member = members.get(im["file_name"])
                if member is None:
                    continue
                try:
                    img = Image.open(io.BytesIO(z.read(member))).convert("RGB")
                except Exception as e:
                    print(f"   건너뜀 {im['file_name']}: {e}")
                    continue
                W, H = img.size   # 어노테이션의 크기와 같아야 한다
                if (W, H) != (im["width"], im["height"]):
                    continue
                kept = []
                for cls, x1, y1, x2, y2 in boxes[image_id]:
                    box = (max(0.0, x1), max(0.0, y1), min(float(W), x2), min(float(H), y2))
                    if box[2] - box[0] < 2 or box[3] - box[1] < 2:
                        continue
                    if any(k[0] == cls and iou(k[1:], box) > 0.7 for k in kept):
                        continue
                    kept.append((cls,) + box)
                if not kept:
                    continue
                split = "val" if rng.random() < args.val_ratio else "train"
                stem = f"fp_{Path(im['file_name']).stem}"
                img.thumbnail((args.max_side, args.max_side))
                img.save(args.out / "images" / split / f"{stem}.jpg", quality=90)
                lines = [f"{index[c]} {(a + c2) / 2 / W:.6f} {(b + d) / 2 / H:.6f} {(c2 - a) / W:.6f} {(d - b) / H:.6f}"
                         for c, a, b, c2, d in kept]
                (args.out / "labels" / split / f"{stem}.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
                written.append((stem, split, im["license"]))
                for c, *_ in kept:
                    per_class[c] += 1

    # 저작자/출처 목록: prepare_openimages_train.py 가 만든 attribution.csv 에 이어 붙인다 (없으면 새로 만든다)
    attribution = args.out / "attribution.csv"
    new_file = not attribution.exists()
    with open(attribution, "a", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        if new_file:
            writer.writerow(["image_id", "split", "author", "license", "source", "kind"])
        for stem, split, lic in sorted(written):
            writer.writerow([stem, split, "", LICENSE_NAMES.get(lic) or lic_names.get(lic, str(lic)), SITE.get(lic, "flickr"), "fashionpedia"])
    counts = {s: sum(1 for _, x, _ in written if x == s) for s in ("train", "val")}
    print(f"완료: {counts} -> {args.out}")
    print("   " + ", ".join(f"{n} {per_class[n]}" for n in names))


if __name__ == "__main__":
    main()
