"""Open Images V6/V7 학습 분할에서 옷/신발/액세서리 검출 학습 데이터를 만든다 (상업 이용 가능성을 열어 두는 구성).

- 어노테이션: Google LLC, CC BY 4.0. 이미지: 사진별 라이선스가 메타데이터에 있다. 이 스크립트는 **CC BY(by)** 사진만 쓴다.
  (CC BY-SA는 파생물 조건이 모호하고, NC/ND는 상업 사용이 안 되므로 뺀다.) Open Images는 사진별 라이선스를 직접 확인하라고 안내한다.
- 저작자 표시(CC BY 의무)를 위해 사진마다 작가, 원본 주소, 라이선스를 attribution.csv 에 남긴다. 모델을 배포할 때 함께 공개한다.
- 평가 세트(tools/eval)는 검증 분할만 쓰므로 학습 분할과 겹치지 않는다. 이 스크립트는 검증 분할을 쓰지 않는다.
- 결과는 YOLO 형식(images/, labels/ + data.yaml)이다. 다른 프레임워크용으로는 labels 를 변환해 쓴다.

용량: 어노테이션 CSV(약 2.2GB)와 메타데이터(약 0.6GB)를 스트리밍으로 읽는다 (디스크에 저장하지 않는다).
사용법: python prepare_openimages_train.py --out data --per-class 600 --negatives 1500
  빠른 시험: --limit-rows 3000000 --per-class 5 --negatives 20
  펼쳐 둔/걸어 둔 옷 늘리기: --unworn-per-class 300  (사람 몸 박스 밖에 있는 옷만 따로 더 고른다. 아래 설명 참고)
필요 패키지: Pillow

"입지 않은 옷" 사진: Open Images의 옷 박스 중 박스 가운데가 사람(Person, Man, Woman, Boy, Girl, Human body) 박스 안에 있지 않은 것.
책상/바닥에 펼친 옷, 옷걸이에 건 옷, 마네킹, 매장 진열이 대부분이다 (검증 분할에서 상의의 21%, 아우터의 19%, 하의의 5%).
옷장 등록은 이런 사진이 주된 사용인데 무작위로 뽑으면 학습에 조금밖에 들어가지 않아서 따로 더 뽑는다.
사람이 있는데 사람 박스가 없는 사진도 섞일 수 있어서 완벽한 분류는 아니다.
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

BBOX_URL = "https://storage.googleapis.com/openimages/v6/oidv6-train-annotations-bbox.csv"
META_URL = "https://storage.googleapis.com/openimages/2018_04/train/train-images-boxable-with-rotation.csv"
CLASSES_URL = "https://storage.googleapis.com/openimages/v7/oidv7-class-descriptions-boxable.csv"
IMAGE_URL = "https://open-images-dataset.s3.amazonaws.com/train/{}.jpg"
LICENSE_OK = "creativecommons.org/licenses/by/"  # by-sa, by-nc, by-nd 는 쓰지 않는다
LABELS_URL = "https://storage.googleapis.com/openimages/v5/train-annotations-human-imagelabels-boxable.csv"

# 배경(음성) 사진: 사람/옷이 사진 단위로 확인된 적 없는 사진만 쓴다. 우리 클래스 이름과 사람/옷 관련 클래스는 모두 제외 대상이다.
EXCLUDE_NAMES = {
    "Person", "Man", "Woman", "Boy", "Girl", "Human face", "Human body", "Human head", "Human hand", "Human arm", "Human leg",
    "Human foot", "Human hair", "Human mouth", "Human nose", "Human eye", "Human ear", "Clothing", "Footwear", "Fashion accessory",
    "Luggage and bags", "Suit", "Tie", "Sock", "Helmet", "Swimwear", "Brassiere", "Sports uniform", "Uniform", "Dress", "Shorts",
}
# 우리 모델이 소품으로 잘못 보기 쉬운 모양(둥근 것=시계, 가는 줄=목걸이/벨트, 휴대폰/마우스 등)이 있는 사진
HARD_NEGATIVE_NAMES = {
    "Clock", "Wall clock", "Alarm clock", "Digital clock", "Bowl", "Plate", "Wheel", "Tire", "Bicycle wheel", "Bicycle", "Snake",
    "Pen", "Mug", "Coffee cup", "Cup", "Bottle", "Vase", "Lamp", "Candle", "Bell", "Doughnut", "Cookie", "Mobile phone",
    "Computer mouse", "Remote control", "Tablet computer", "Telephone", "Camera", "Ball",
}
GENERAL_NEGATIVE_NAMES = {
    "Table", "Desk", "Laptop", "Computer keyboard", "Computer monitor", "Chair", "Couch", "Bed", "Cat", "Dog", "Car", "Building",
    "Tree", "Flower", "Food", "Fruit", "Vegetable", "Furniture", "Bookcase", "Door", "Window", "Television", "Bird", "Boat",
    "Airplane", "Truck", "Bus", "House", "Tower", "Houseplant", "Plant", "Kitchen & dining room table", "Countertop", "Cabinetry",
}

CLASS_MAP = Path(__file__).with_name("classes.json")
PERSON_NAMES = {"Person", "Man", "Woman", "Boy", "Girl", "Human body"}   # 사람 박스. 옷 박스 가운데가 이 안이면 입은 것
# 사진 단위 라벨에 이것이 하나라도 있으면(확인됨) 사람이 보이는 사진으로 보고 입지 않은 옷에서 뺀다.
# 사람 박스만으로는 부족하다: Open Images는 사진마다 일부 클래스에만 박스를 그려서, 옷 박스는 있는데 사람 박스는 없는 사진이 많다.
PERSON_LABEL_NAMES = PERSON_NAMES | {"Human face", "Human head", "Human hair", "Human hand", "Human arm", "Human leg", "Human foot", "Human eye", "Human nose", "Human mouth", "Human ear"}


def iou(a, b):
    """두 박스 (xmin, ymin, xmax, ymax)의 겹침 비율."""
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


def stream_csv(url, limit_rows=0):
    """CSV를 디스크에 저장하지 않고 한 줄씩 읽는다."""
    with urllib.request.urlopen(url, timeout=120) as response:
        reader = csv.reader(io.TextIOWrapper(response, encoding="utf-8", newline=""))
        next(reader)  # 머리글
        for n, row in enumerate(reader):
            if limit_rows and n >= limit_rows:
                return
            yield row


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, default=Path(__file__).parent / "data")
    parser.add_argument("--per-class", type=int, default=600, help="Open Images 원래 클래스마다 이만큼의 사진을 고른다 (굵은 클래스로 합쳐지기 전 기준)")
    parser.add_argument("--min-area", type=float, default=0.005, help="박스가 화면의 이 비율 이상이어야 쓴다 (너무 작은 것은 제외)")
    parser.add_argument("--limit-rows", type=int, default=0, help="어노테이션을 앞에서 이 줄 수까지만 읽는다 (시험용)")
    parser.add_argument("--max-side", type=int, default=640, help="저장할 이미지의 긴 변 최대 길이. 학습 입력(416)보다 크면 충분하다. 작을수록 디코딩/증강이 빨라진다")
    parser.add_argument("--negatives", type=int, default=0, help="옷/소품이 없는 배경 사진 수. 박스 없는 빈 라벨로 학습에 넣어, 아무것도 없는 곳에서 오탐하는 것을 줄인다")
    parser.add_argument("--hard-ratio", type=float, default=0.5, help="배경 사진 중 오탐을 부르는 모양(시계, 그릇, 줄 등)이 있는 사진의 비율")
    parser.add_argument("--unworn-per-class", type=int, default=0, help="--per-class와 별도로, 입고 있지 않은 옷(펼침/옷걸이/마네킹) 사진을 원래 클래스마다 이만큼 더 고른다")
    parser.add_argument("--unworn-min-area", type=float, default=0.15, help="입지 않은 옷으로 고를 때 그 클래스 박스가 화면의 이 비율 이상이어야 한다. 펼치거나 건 옷은 화면을 크게 차지하고, 사람 박스가 빠진 단체 사진 속 옷은 작다")
    parser.add_argument("--val-ratio", type=float, default=0.05)
    parser.add_argument("--seed", type=int, default=7)
    args = parser.parse_args()
    rng = random.Random(args.seed)

    spec = json.loads(CLASS_MAP.read_text(encoding="utf-8"))
    classes = spec["classes"]                       # 학습 클래스 목록 (순서가 클래스 번호, 0부터)
    oi_to_idx = {name: i for i, c in enumerate(classes) for name in c["openimages"]}  # 여러 Open Images 클래스를 한 클래스로 합친다

    names = {}
    all_names = {}   # 모든 boxable 클래스 MID -> 이름 (배경 사진 고르기에 쓴다)
    for row in csv.reader(io.TextIOWrapper(urllib.request.urlopen(CLASSES_URL), encoding="utf-8")):
        all_names[row[0]] = row[1]
        if row[1] in oi_to_idx:
            names[row[0]] = row[1]
    missing = set(oi_to_idx) - set(names.values())
    assert not missing, f"Open Images에 없는 클래스: {missing}"

    # 1단계: 대상 클래스의 사람 검증 박스를 모은다 (무리/그림은 제외)
    print("1/4 어노테이션 읽는 중 (수 분 걸립니다)...")
    boxes = {}   # ImageID -> [(클래스 번호, xmin, ymin, xmax, ymax)]
    for row in stream_csv(BBOX_URL, args.limit_rows):
        image_id, source, mid, conf, xmin, xmax, ymin, ymax, occluded, truncated, group, depiction, inside = row[:13]
        if mid not in names or conf != "1" or group == "1" or depiction == "1" or inside == "1":
            continue
        xmin, xmax, ymin, ymax = float(xmin), float(xmax), float(ymin), float(ymax)
        if (xmax - xmin) * (ymax - ymin) < args.min_area:
            continue
        boxes.setdefault(image_id, []).append((oi_to_idx[names[mid]], xmin, ymin, xmax, ymax, names[mid]))
    print(f"   후보 이미지 {len(boxes)}장")

    # 1a단계: 입고 있지 않은 옷을 가려내려고, 후보 사진 속 사람 박스를 한 번 더 읽는다 (옷 박스 가운데가 사람 박스 안이면 입은 것으로 본다)
    people = {}
    person_labeled = set()
    person_absent = set()
    if args.unworn_per_class:
        print("1a/4 사람 박스 읽는 중 (수 분 걸립니다)...")
        person_mids = {m for m, n in all_names.items() if n in PERSON_NAMES}
        assert len(person_mids) >= 4, "사람 클래스 이름이 Open Images와 맞지 않는다"
        for row in stream_csv(BBOX_URL, args.limit_rows):
            if row[2] in person_mids and row[0] in boxes and row[3] == "1":
                people.setdefault(row[0], []).append((float(row[4]), float(row[6]), float(row[5]), float(row[7])))  # xmin, ymin, xmax, ymax

        label_mids = {m for m, n in all_names.items() if n in PERSON_LABEL_NAMES}
        person_mid = next(m for m, n in all_names.items() if n == "Person")
        for row in stream_csv(LABELS_URL):   # 377MB라 시험할 때도 끝까지 읽는다 (옷 박스 파일과 사진 범위를 맞추려는 목적은 아니고, 사진 단위 라벨은 사진마다 따로라서)
            if row[0] not in boxes:
                continue
            if row[2] in label_mids and row[3] == "1":
                person_labeled.add(row[0])
            elif row[2] == person_mid and row[3] == "0":
                person_absent.add(row[0])
        print(f"   사람이 보이는 것으로 확인된 사진 {len(person_labeled)}장, 사람이 없다고 확인된 사진 {len(person_absent)}장 (후보 {len(boxes)}장 중)")

    def is_worn(image_id, box):
        cx, cy = (box[1] + box[3]) / 2, (box[2] + box[4]) / 2
        return any(p[0] <= cx <= p[2] and p[1] <= cy <= p[3] for p in people.get(image_id, ()))

    # 1b단계: 배경(음성) 사진 후보. 사람/옷/우리 클래스가 사진 단위로 확인된 적 없고, 배경 장면 라벨이 있는 사진만 쓴다.
    hard_candidates, general_candidates = set(), set()
    if args.negatives:
        print("1b/4 배경 사진 후보 찾는 중...")
        exclude_names = EXCLUDE_NAMES | set(oi_to_idx)
        mids = {kind: {m for m, n in all_names.items() if n in group} for kind, group in
                (("exclude", exclude_names), ("hard", HARD_NEGATIVE_NAMES), ("general", GENERAL_NEGATIVE_NAMES))}
        print(f"   인식된 클래스: 제외 {len(mids['exclude'])}개, 어려운 배경 {len(mids['hard'])}개, 일반 배경 {len(mids['general'])}개")
        assert len(mids["exclude"]) >= 20 and len(mids["hard"]) >= 5 and len(mids["general"]) >= 5, "배경 클래스 이름이 Open Images와 맞지 않는다"
        excluded = set()
        # 사람/옷이 "없다고 확인된" 사진(신뢰도 0)만 쓴다. "있다고 확인된 적이 없다"만으로는 멀리 있는 사람이 섞인다
        verified_absent = {name: set() for name in ("Person", "Clothing")}
        absent_mids = {m: n for m, n in all_names.items() if n in verified_absent}
        for row in stream_csv(LABELS_URL, args.limit_rows):
            image_id, mid, conf = row[0], row[2], row[3]
            if conf == "0":
                if mid in absent_mids:
                    verified_absent[absent_mids[mid]].add(image_id)
                continue
            if conf != "1":
                continue
            if mid in mids["exclude"]:
                excluded.add(image_id)
            elif mid in mids["hard"]:
                hard_candidates.add(image_id)
            elif mid in mids["general"]:
                general_candidates.add(image_id)
        excluded |= set(boxes)
        clean = verified_absent["Person"] & verified_absent["Clothing"]
        print(f"   사람/옷이 모두 없다고 확인된 사진: {len(clean)}장")
        hard_candidates = (hard_candidates & clean) - excluded
        general_candidates = (general_candidates & clean) - excluded - hard_candidates
        print(f"   배경 후보: 어려운 {len(hard_candidates)}장, 일반 {len(general_candidates)}장")
        assert len(hard_candidates) + len(general_candidates) >= args.negatives, "조건을 만족하는 배경 사진이 요청한 수보다 적다. --negatives를 줄이거나 --limit-rows를 늘린다"

    # 2단계: 후보의 라이선스/작가/원본 주소. CC BY 가 아니면 버린다.
    print("2/4 라이선스 확인 중...")
    meta = {}
    wanted = set(boxes) | hard_candidates | general_candidates
    for row in stream_csv(META_URL):
        image_id = row[0]
        if image_id in wanted and LICENSE_OK in row[4]:
            meta[image_id] = {"license": row[4], "author": row[6], "source": row[3]}
    positive_ok = sum(1 for i in meta if i in boxes)
    print(f"   CC BY 사진 {positive_ok}장 (옷/소품 후보 중 {100 * positive_ok / max(1, len(boxes)):.0f}%)")

    # 3단계: Open Images 원래 클래스마다 같은 수만큼 고른다 (한 사진은 한 번만). 굵은 클래스로 합쳐도 원래 클래스가 고르게 섞인다.
    per_source = {name: [] for name in oi_to_idx}
    for image_id in meta:
        if image_id not in boxes:   # 배경 사진 후보는 여기서 제외한다 (아래에서 따로 고른다)
            continue
        for name in {b[5] for b in boxes[image_id]}:
            per_source[name].append(image_id)
    picked = {}
    unworn_picked = set()
    for name, ids in per_source.items():
        ids.sort(); rng.shuffle(ids)
        for image_id in ids[: args.per_class]:
            picked[image_id] = True
        extra = ""
        if args.unworn_per_class:
            # 이 클래스의 박스가 모두 사람 박스 밖에 있는 사진 중, 위에서 이미 고른 것을 뺀 나머지에서 더 고른다
            def area(b):
                return (b[3] - b[1]) * (b[4] - b[2])
            unworn = [i for i in ids if i not in picked and i not in person_labeled
                      and max(area(b) for b in boxes[i] if b[5] == name) >= args.unworn_min_area
                      and all(not is_worn(i, b) for b in boxes[i] if b[5] == name)]
            # "사람이 없다고 확인된" 사진을 먼저 쓴다 (가장 깨끗하다). 파이썬 정렬은 안정적이라 그 안의 순서(무작위)는 유지된다
            unworn.sort(key=lambda i: i not in person_absent)
            for image_id in unworn[: args.unworn_per_class]:
                picked[image_id] = True
                unworn_picked.add(image_id)
            extra = f" + 입지 않은 옷 {min(len(unworn), args.unworn_per_class)}장 (후보 {len(unworn)}장)"
        print(f"   {name:12s} -> {classes[oi_to_idx[name]]['name']:9s} 후보 {len(ids):6d}장 -> {min(len(ids), args.per_class)}장{extra}")

    # 배경 사진: 어려운 것과 일반 배경을 비율대로 고른다 (어려운 것이 모자라면 일반 배경으로 채운다)
    negatives = set()
    if args.negatives:
        hard = sorted(i for i in hard_candidates if i in meta)
        rng.shuffle(hard)
        general = sorted(i for i in general_candidates if i in meta)
        rng.shuffle(general)
        n_hard = min(len(hard), int(args.negatives * args.hard_ratio))
        negatives = set(hard[:n_hard]) | set(general[: args.negatives - n_hard])
        print(f"   배경 사진 {len(negatives)}장 (어려운 {n_hard}장 + 일반 {len(negatives) - n_hard}장)")
        picked.update({i: True for i in negatives})

    # 4단계: 내려받고 YOLO 라벨을 쓴다 (사진 속 대상 클래스 박스는 모두 쓴다. 배경 사진은 빈 라벨)
    print(f"4/4 이미지 {len(picked)}장 내려받는 중...")
    for sub in ("train", "val"):
        (args.out / "images" / sub).mkdir(parents=True, exist_ok=True)
        (args.out / "labels" / sub).mkdir(parents=True, exist_ok=True)
    ids = sorted(picked)
    rng.shuffle(ids)
    val_ids = set(ids[: int(len(ids) * args.val_ratio)])

    def fetch(image_id):
        split = "val" if image_id in val_ids else "train"
        image_path = args.out / "images" / split / f"{image_id}.jpg"
        try:
            if not image_path.exists():
                data = urllib.request.urlopen(IMAGE_URL.format(image_id), timeout=30).read()
                img = Image.open(io.BytesIO(data)).convert("RGB")
                img.thumbnail((args.max_side, args.max_side))
                img.save(image_path, quality=90)
        except Exception as e:
            print(f"   건너뜀 {image_id}: {e}")
            return None
        # 같은 굵은 클래스로 합쳐진 중복 박스(예: 같은 모자가 Hat과 Fedora로 모두 라벨됨)는 하나만 남긴다
        kept = []
        for cls, xmin, ymin, xmax, ymax, _ in boxes.get(image_id, []):
            if any(k[0] == cls and iou(k[1:], (xmin, ymin, xmax, ymax)) > 0.7 for k in kept):
                continue
            kept.append((cls, xmin, ymin, xmax, ymax))
        lines = [f"{c} {(x1 + x2) / 2:.6f} {(y1 + y2) / 2:.6f} {x2 - x1:.6f} {y2 - y1:.6f}" for c, x1, y1, x2, y2 in kept]
        (args.out / "labels" / split / f"{image_id}.txt").write_text(("\n".join(lines) + "\n") if lines else "", encoding="utf-8")
        return image_id, split

    with ThreadPoolExecutor(8) as pool:
        done = [r for r in pool.map(fetch, ids) if r]

    with open(args.out / "attribution.csv", "w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow(["image_id", "split", "author", "license", "source", "kind"])  # kind: positive(무작위), unworn(입지 않은 옷으로 따로 고름), background
        for image_id, split in sorted(done):
            m = meta[image_id]
            writer.writerow([image_id, split, m["author"], m["license"], m["source"], "background" if image_id in negatives else ("unworn" if image_id in unworn_picked else "positive")])
    yaml = ["path: " + str(args.out.resolve()).replace("\\", "/"), "train: images/train", "val: images/val", "names:"]
    yaml += [f"  {i}: {c['name']}" for i, c in enumerate(classes)]
    (args.out / "classes.json").write_text(json.dumps([c["name"] for c in classes], ensure_ascii=False), encoding="utf-8")
    (args.out / "data.yaml").write_text("\n".join(yaml) + "\n", encoding="utf-8")
    counts = {s: sum(1 for _, x in done if x == s) for s in ("train", "val")}
    print(f"완료: {counts} (그중 배경 사진 {sum(1 for i, _ in done if i in negatives)}장, 입지 않은 옷 {sum(1 for i, _ in done if i in unworn_picked)}장) -> {args.out}  (attribution.csv, data.yaml 포함)")


if __name__ == "__main__":
    main()
