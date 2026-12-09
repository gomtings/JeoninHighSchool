"""Open Images V7 검증 분할에서 평가용 사진을 받아 tools/eval/data 에 정리한다.

- 라벨은 Open Images의 사람 검증 박스를 그대로 쓴다. 옷/신발/액세서리 사진과, 옷이 없는 장면(오탐 평가) 두 종류를 만든다.
- CC BY 라이선스 사진만 쓰고, 작가와 원본 주소를 manifest.json에 남긴다. 이미지는 저장소에 올리지 않는다 (data/ 는 .gitignore).
- 옷 인식 모델(DeepFashion2) 학습 데이터와 겹치지 않는 출처라서 평가에 쓸 수 있다.

사용법: python fetch_openimages.py [--per-class 20] [--negatives 100] [--out data] [--seed 7]
필요 패키지: Pillow
"""
import argparse
import csv
import io
import json
import random
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from PIL import Image

BASE = "https://storage.googleapis.com/openimages"
FILES = {
    "classes.csv": f"{BASE}/v7/oidv7-class-descriptions-boxable.csv",
    "val_bbox.csv": f"{BASE}/v5/validation-annotations-bbox.csv",
    "val_labels.csv": f"{BASE}/v5/validation-annotations-human-imagelabels-boxable.csv",
    "val_images.csv": f"{BASE}/2018_04/validation/validation-images-with-rotation.csv",
    # 테스트 분할(--split test): 학습에 안 쓴 사진이 훨씬 많다. 검증 분할은 이미 평가에 많이 써서 약한 소품 후보가 거의 남지 않았다
    "test_bbox.csv": f"{BASE}/v5/test-annotations-bbox.csv",
    "test_labels.csv": f"{BASE}/v5/test-annotations-human-imagelabels-boxable.csv",
    "test_images.csv": f"{BASE}/2018_04/test/test-images-with-rotation.csv",
}
IMAGE_URL = "https://open-images-dataset.s3.amazonaws.com/{split}/{id}.jpg"
MAX_SIDE = 1024

# Open Images 클래스 -> (평가 그룹, 앱에서 기대하는 이름)
#  clothing : 옷 인식(YOLO) 평가. 이름은 앱 카테고리(상의/하의/아우터/원피스)
#  item     : 신발/가방/액세서리 분류(CLIP) 평가. 이름은 앱 품목(clip_item_embeddings.json의 label)
CLASSES = {
    "Shirt": ("clothing", "상의"),
    "Jeans": ("clothing", "하의"), "Trousers": ("clothing", "하의"), "Shorts": ("clothing", "하의"),
    "Skirt": ("clothing", "하의"), "Miniskirt": ("clothing", "하의"),
    "Jacket": ("clothing", "아우터"), "Coat": ("clothing", "아우터"),
    "Dress": ("clothing", "원피스"),
    "Boot": ("item", "부츠"), "Sandal": ("item", "샌들/슬리퍼"), "High heels": ("item", "구두"),
    "Handbag": ("item", "가방 (핸드백)"), "Backpack": ("item", "가방 (백팩)"),
    "Hat": ("item", "모자"), "Sun hat": ("item", "모자"), "Cowboy hat": ("item", "모자"),
    "Fedora": ("item", "모자"), "Sombrero": ("item", "모자"),
    "Glasses": ("item", "안경/선글라스"), "Sunglasses": ("item", "안경/선글라스"),
    "Watch": ("item", "시계"), "Belt": ("item", "벨트"), "Necklace": ("item", "목걸이"),
    "Scarf": ("item", "목도리/스카프"), "Glove": ("item", "장갑"),
}
# 사람/옷이 나온다고 라벨된 이미지는 음성(옷 없음) 후보에서 뺀다
PEOPLE_AND_CLOTHES = {
    "Person", "Man", "Woman", "Boy", "Girl", "Human face", "Human body", "Clothing", "Footwear", "Fashion accessory",
    "Human head", "Human hand", "Human arm", "Human leg", "Human foot", "Luggage and bags", "Suit", "Tie", "Sock",
}
# 책상/실내 같은 어려운 음성 장면
HARD_NEGATIVE_SCENES = {
    "Table", "Desk", "Laptop", "Computer keyboard", "Computer mouse", "Mobile phone", "Chair", "Couch", "Bed",
    "Bookcase", "Kitchen & dining room table", "Television", "Monitor", "Cabinetry", "Shelf", "Door", "Window",
}
LICENSE_OK = ("creativecommons.org/licenses/by/", "creativecommons.org/licenses/by-sa/")


def fetch_cached(cache: Path, split: str):
    cache.mkdir(parents=True, exist_ok=True)
    for name, url in FILES.items():
        if name != "classes.csv" and not name.startswith("val" if split == "val" else "test"):
            continue
        target = cache / name
        if not target.exists():
            print(f"받는 중: {name}")
            urllib.request.urlretrieve(url, target)
    return cache


def read_csv(path):
    with open(path, newline="", encoding="utf-8") as f:
        yield from csv.DictReader(f)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, default=Path(__file__).parent / "data")
    parser.add_argument("--per-class", type=int, default=20)
    parser.add_argument("--negatives", type=int, default=100)
    parser.add_argument("--seed", type=int, default=7)
    parser.add_argument("--split", choices=["val", "test"], default="val", help="Open Images 분할 (기본 val)")
    parser.add_argument("--cache", type=Path, help="받아 둔 Open Images 주석 CSV 폴더 (기본 <out>/_cache)")
    parser.add_argument("--exclude", type=Path, nargs="*", default=[], help="이미 쓴 평가 세트의 manifest.json (이 사진들은 뽑지 않는다)")
    parser.add_argument("--dry-run", action="store_true", help="후보 수만 세고 사진은 받지 않는다")
    args = parser.parse_args()
    rng = random.Random(args.seed)

    cache = fetch_cached(args.cache or args.out / "_cache", args.split)
    excluded = {e["id"] for m in args.exclude for e in json.loads(m.read_text(encoding="utf-8"))["images"]}
    print(f"제외할 사진 {len(excluded)}장")
    mids = {}
    names = {}
    for row in csv.reader(open(cache / "classes.csv", encoding="utf-8")):
        mids[row[1]] = row[0]
        names[row[0]] = row[1]
    wanted = {mids[n]: n for n in CLASSES if n in mids}

    licenses = {}
    for row in read_csv(cache / f"{args.split}_images.csv"):
        if row["ImageID"] not in excluded and any(ok in row["License"] for ok in LICENSE_OK):
            licenses[row["ImageID"]] = row

    # 이미지별 박스 모으기 (가려지거나 잘리거나 무리/그림인 것은 제외)
    boxes = {}
    for row in read_csv(cache / f"{args.split}_bbox.csv"):
        mid = row["LabelName"]
        if mid not in wanted or row["ImageID"] not in licenses:
            continue
        if row["Confidence"] != "1" or "1" in (row["IsGroupOf"], row["IsDepiction"], row["IsOccluded"], row["IsTruncated"]):
            continue
        w = float(row["XMax"]) - float(row["XMin"])
        h = float(row["YMax"]) - float(row["YMin"])
        boxes.setdefault(row["ImageID"], []).append({
            "cls": wanted[mid], "group": CLASSES[wanted[mid]][0], "expect": CLASSES[wanted[mid]][1],
            "xmin": float(row["XMin"]), "xmax": float(row["XMax"]), "ymin": float(row["YMin"]), "ymax": float(row["YMax"]),
            "area": w * h,
        })

    # 클래스별로 박스가 충분히 큰 이미지를 고른다 (옷은 화면의 10% 이상, 소품은 2% 이상)
    picked = {}
    for cls, (group, _) in CLASSES.items():
        min_area = 0.10 if group == "clothing" else 0.02
        pool = sorted(i for i, bs in boxes.items() if any(b["cls"] == cls and b["area"] >= min_area for b in bs))
        rng.shuffle(pool)
        for image_id in pool[: args.per_class]:
            picked.setdefault(image_id, group)
        print(f"{cls:12s} 후보 {len(pool):4d}장 -> {min(len(pool), args.per_class)}장")

    # 음성: 사람/옷 라벨이 없는 이미지. 책상/실내 장면은 따로 표시한다
    present = {}
    for row in read_csv(cache / f"{args.split}_labels.csv"):
        if row["Confidence"] == "1":
            present.setdefault(row["ImageID"], set()).add(names.get(row["LabelName"], row["LabelName"]))
    clean = sorted(i for i in licenses if i in present and not (present[i] & PEOPLE_AND_CLOTHES) and i not in boxes)
    hard = [i for i in clean if present[i] & HARD_NEGATIVE_SCENES]
    easy = [i for i in clean if i not in set(hard)]
    rng.shuffle(hard)
    rng.shuffle(easy)
    negatives = {i: "negative_hard" for i in hard[: args.negatives // 2]}
    negatives.update({i: "negative" for i in easy[: args.negatives - len(negatives)]})
    print(f"음성: 실내/책상 {sum(v == 'negative_hard' for v in negatives.values())}장 + 일반 {sum(v == 'negative' for v in negatives.values())}장")

    if args.dry_run:
        print(f"(dry-run) 뽑을 사진 {len(picked)}장 + 음성 {len(negatives)}장")
        return
    images_dir = args.out / "images"
    images_dir.mkdir(parents=True, exist_ok=True)
    jobs = {**picked, **negatives}

    def download(item):
        image_id, kind = item
        path = images_dir / f"{image_id}.jpg"
        try:
            if not path.exists():
                data = urllib.request.urlopen(IMAGE_URL.format(split="validation" if args.split == "val" else "test", id=image_id), timeout=30).read()
                img = Image.open(io.BytesIO(data)).convert("RGB")
                img.thumbnail((MAX_SIDE, MAX_SIDE))
                img.save(path, quality=90)
            width, height = Image.open(path).size
        except Exception as e:  # 받지 못한 이미지는 건너뛴다
            print(f"건너뜀 {image_id}: {e}")
            return None
        meta = licenses[image_id]
        return {
            "id": image_id, "file": f"images/{image_id}.jpg", "kind": kind, "width": width, "height": height,
            "boxes": boxes.get(image_id, []), "scene_labels": sorted(present.get(image_id, [])) if kind.startswith("negative") else [],
            "license": meta["License"], "author": meta["Author"], "source": meta["OriginalLandingURL"],
        }

    with ThreadPoolExecutor(8) as pool:
        entries = [e for e in pool.map(download, jobs.items()) if e]
    manifest = {"source": "Open Images V7 " + ("validation" if args.split == "val" else "test"), "seed": args.seed, "images": entries}
    (args.out / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=1), encoding="utf-8")
    counts = {}
    for e in entries:
        counts[e["kind"]] = counts.get(e["kind"], 0) + 1
    print(f"저장: {args.out / 'manifest.json'} ({len(entries)}장) {counts}")


if __name__ == "__main__":
    main()
