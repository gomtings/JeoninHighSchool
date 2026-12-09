"""prepare_openimages_train.py 가 만든 YOLO 형식 라벨을 COCO JSON 으로 바꾼다 (D-FINE, YOLOX 등이 읽는 형식).

- 카테고리 번호는 0부터 시작한다. D-FINE은 category_id 를 그대로 클래스 번호로 쓰므로 num_classes 와 맞아야 한다.
- 결과: <data>/annotations/instances_train.json, instances_val.json

사용법: python to_coco.py --data data
필요 패키지: Pillow
"""
import argparse
import json
from collections import Counter
from pathlib import Path

from PIL import Image

parser = argparse.ArgumentParser()
parser.add_argument("--data", type=Path, required=True)
args = parser.parse_args()

names = json.loads((args.data / "classes.json").read_text(encoding="utf-8"))
categories = [{"id": i, "name": n} for i, n in enumerate(names)]
(args.data / "annotations").mkdir(exist_ok=True)

for split in ("train", "val"):
    images, annotations = [], []
    per_class = Counter()
    background = 0
    for label_path in sorted((args.data / "labels" / split).glob("*.txt")):
        image_path = args.data / "images" / split / f"{label_path.stem}.jpg"
        if not image_path.exists():
            continue
        width, height = Image.open(image_path).size
        rows = [r.split() for r in label_path.read_text(encoding="utf-8").splitlines() if r.strip()]
        is_background = not rows   # 라벨 파일이 비어 있으면 일부러 넣은 배경 사진이다 (박스 없이 학습에 쓴다)
        boxes = []
        for cls, cx, cy, w, h in rows:
            x1 = max(0.0, (float(cx) - float(w) / 2) * width)
            y1 = max(0.0, (float(cy) - float(h) / 2) * height)
            x2 = min(float(width), (float(cx) + float(w) / 2) * width)
            y2 = min(float(height), (float(cy) + float(h) / 2) * height)
            if x2 - x1 >= 2 and y2 - y1 >= 2:
                boxes.append((int(cls), x1, y1, x2 - x1, y2 - y1))
        if not boxes and not is_background:   # 박스가 있었는데 모두 너무 작아 버려진 사진은 배경으로 오인하지 않게 뺀다
            continue
        background += is_background
        image_id = len(images)
        images.append({"id": image_id, "file_name": image_path.name, "width": width, "height": height})
        for cls, x, y, w, h in boxes:
            annotations.append({
                "id": len(annotations), "image_id": image_id, "category_id": cls,
                "bbox": [round(x, 2), round(y, 2), round(w, 2), round(h, 2)], "area": round(w * h, 2), "iscrowd": 0,
            })
            per_class[cls] += 1
    out = args.data / "annotations" / f"instances_{split}.json"
    out.write_text(json.dumps({"images": images, "annotations": annotations, "categories": categories}), encoding="utf-8")
    print(f"{split}: 이미지 {len(images)}장 (배경 사진 {background}장), 박스 {len(annotations)}개 -> {out}")
    print("   " + ", ".join(f"{names[c]} {per_class[c]}" for c in range(len(names))))
