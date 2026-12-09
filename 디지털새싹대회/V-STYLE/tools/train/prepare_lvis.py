"""LVIS(COCO 사진 위의 세분화된 라벨)에서 우리 13개 클래스 박스를 골라 YOLO 형식으로 더한다. **연구용**: 사진 라이선스를 거르지 않는다.

주의: COCO 사진은 사진마다 라이선스가 다르다(비상업 포함). 이 데이터로 학습한 모델은 상업 배포용으로 쓰면 안 된다.
출처(Flickr 주소, 사진 라이선스 번호)는 attribution.csv 에 kind=lvis 로 남긴다.
LVIS는 연합(federated) 라벨이라 사진마다 일부 카테고리만 빠짐없이 라벨됐다 (사진에 있는데 라벨 안 된 옷이 있을 수 있다. Open Images와 같은 한계).

두 단계:
  1) select  (LVIS 전체 어노테이션 필요, PC에서 한 번): python prepare_lvis.py select --lvis data/_lvis/lvis_v1_train.json --out lvis_subset_train.json
     -> 사진 id, coco_url, 라이선스, 박스(우리 클래스 번호)만 담은 작은 JSON(수 MB). Kaggle에는 이 파일만 올리면 된다.
  1b) pack   (노트북 소스 1MB 한도 때문에) python prepare_lvis.py pack --subset lvis_subset_train.json --out lvis_subset_train.b64
      -> 줄인 JSON을 gzip+base64 한 줄로 만든다(3.2MB -> 약 0.37MB). fetch 는 .json 과 .b64 를 모두 읽는다.
  2) fetch   (인터넷, 노트북에서): python prepare_lvis.py fetch --subset lvis_subset_train.json --out <데이터 폴더> --split train
     -> 사진을 내려받아 images/<split>/lvis_<id>.jpg, labels/<split>/lvis_<id>.txt 와 attribution.csv 를 만든다.
"""
import argparse
import csv
import json
import random
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).parent
NAMES = ["top", "outer", "bottom", "dress", "shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove"]
# LVIS 카테고리 -> 우리 클래스
MAP = {
    "top": ["shirt", "polo_shirt", "sweatshirt", "sweater", "tank_top_(clothing)", "jersey", "blouse", "vest"],
    "outer": ["jacket", "coat", "blazer", "cardigan", "raincoat", "trench_coat", "lab_coat", "parka"],
    "bottom": ["jean", "trousers", "short_pants", "skirt", "legging_(clothing)", "sweat_pants", "ballet_skirt"],
    "dress": ["dress", "bridal_gown"],
    "shoes": ["shoe", "boot", "sandal_(type_of_shoe)", "flip-flop_(sandal)", "slipper_(footwear)"],
    "bag": ["handbag", "backpack", "shoulder_bag", "tote_bag"],
    "hat": ["hat", "baseball_cap", "cap_(headwear)", "cowboy_hat", "bowler_hat", "dress_hat", "sunhat", "beanie", "visor"],
    "eyewear": ["sunglasses"],
    "watch": ["watch"],
    "belt": ["belt"],
    "necklace": ["necklace"],
    "scarf": ["scarf", "headscarf"],
    "glove": ["glove", "mitten", "baseball_glove"],
}
CAT_TO_CLASS = {lv: NAMES.index(c) for c, lvs in MAP.items() for lv in lvs}
# 사진을 고를 때 클래스별 상한 (약한 클래스는 후보를 전부 쓴다)
DEFAULT_CAPS = {"top": 800, "outer": 800, "bottom": 800, "dress": 600, "shoes": 800, "bag": 600, "hat": 1200, "eyewear": 2000, "watch": 2000, "belt": 2000, "necklace": 2000, "scarf": 2000, "glove": 3000}


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


def select(args):
    d = json.loads(Path(args.lvis).read_text(encoding="utf-8"))
    cat_name = {c["id"]: c["name"] for c in d["categories"]}
    images = {i["id"]: i for i in d["images"]}
    licenses = {l["id"]: l["name"] for l in d.get("licenses", [])}
    per_image = {}
    for a in d["annotations"]:
        cls = CAT_TO_CLASS.get(cat_name[a["category_id"]])
        if cls is None:
            continue
        im = images[a["image_id"]]
        x, y, w, h = a["bbox"]
        if w * h < args.min_area * im["width"] * im["height"] or min(w, h) < 4:
            continue
        per_image.setdefault(a["image_id"], []).append([cls, x, y, x + w, y + h])
    # 같은 물체의 중복(예: shirt와 jersey 둘 다 붙은 것)은 겹침이 크면 하나만
    for iid, boxes in per_image.items():
        kept = []
        for b in boxes:
            if any(k[0] == b[0] and iou(k[1:], b[1:]) > 0.7 for k in kept) or any(iou(k[1:], b[1:]) > 0.9 for k in kept):
                continue
            kept.append(b)
        per_image[iid] = kept
    rng = random.Random(args.seed)
    caps = dict(DEFAULT_CAPS)
    for item in args.cap or []:
        k, v = item.split("=")
        caps[k] = int(v)
    by_class = {c: [] for c in range(len(NAMES))}
    for iid, boxes in per_image.items():
        for c in {b[0] for b in boxes}:
            by_class[c].append(iid)
    chosen = set()
    for c, ids in by_class.items():
        rng.shuffle(ids)
        # 이미 뽑힌 사진은 상한에 세지 않는다 (사진 하나에 여러 클래스가 있다)
        take = [i for i in ids if i in chosen][: caps[NAMES[c]]]
        for i in ids:
            if len(take) >= caps[NAMES[c]]:
                break
            if i not in chosen:
                take.append(i)
                chosen.add(i)
        print(f"  {NAMES[c]:9s} 후보 {len(ids):5d}장 -> 선택 {len(take)}장")
    out = []
    for iid in sorted(chosen):
        im = images[iid]
        out.append({"id": iid, "url": im["coco_url"], "w": im["width"], "h": im["height"], "license": licenses.get(im.get("license"), str(im.get("license"))),
                    "flickr": im.get("flickr_url", ""), "boxes": [[round(v, 1) if i else v for i, v in enumerate(b)] for b in per_image[iid]]})
    Path(args.out).write_text(json.dumps({"names": NAMES, "images": out}, ensure_ascii=False), encoding="utf-8")
    counts = [0] * len(NAMES)
    for o in out:
        for b in o["boxes"]:
            counts[b[0]] += 1
    print(f"사진 {len(out)}장, 박스 {sum(counts)}개 {dict(zip(NAMES, counts))} -> {args.out}")


def load_subset(path):
    """.json(전체) 또는 .b64(pack 한 것)를 읽어 같은 구조로 돌려준다."""
    path = Path(path)
    if path.suffix != ".b64":
        return json.loads(path.read_text(encoding="utf-8"))
    import base64
    import gzip
    small = json.loads(gzip.decompress(base64.b64decode(path.read_text().strip())).decode("utf-8"))
    images = []
    for iid, w, h, lic, split, boxes in small["images"]:
        images.append({"id": iid, "w": w, "h": h, "license": small["licenses"][lic], "flickr": "",
                       "url": "http://images.cocodataset.org/%s/%012d.jpg" % ("val2017" if split else "train2017", iid), "boxes": boxes})
    return {"names": small["names"], "images": images}


def pack(args):
    import base64
    import gzip
    d = json.loads(Path(args.subset).read_text(encoding="utf-8"))
    lic = sorted({i["license"] for i in d["images"]})
    idx = {l: k for k, l in enumerate(lic)}
    images = []
    for i in d["images"]:
        split = 1 if "/val2017/" in i["url"] else 0
        images.append([i["id"], i["w"], i["h"], idx[i["license"]], split, [[b[0], round(b[1]), round(b[2]), round(b[3]), round(b[4])] for b in i["boxes"]]])
    raw = json.dumps({"names": d["names"], "licenses": lic, "images": images}, separators=(",", ":")).encode("utf-8")
    Path(args.out).write_text(base64.b64encode(gzip.compress(raw, 9)).decode("ascii"))
    print(f"{args.subset} ({Path(args.subset).stat().st_size} 바이트) -> {args.out} ({Path(args.out).stat().st_size} 바이트)")


def fetch(args):
    import urllib.request

    from PIL import Image

    sub = load_subset(args.subset)
    assert sub["names"] == NAMES
    out = Path(args.out)
    img_dir, lbl_dir = out / "images" / args.split, out / "labels" / args.split
    img_dir.mkdir(parents=True, exist_ok=True)
    lbl_dir.mkdir(parents=True, exist_ok=True)
    items = sub["images"][: args.limit] if args.limit else sub["images"]

    def work(it):
        name = f"lvis_{it['id']}"
        path = img_dir / f"{name}.jpg"
        try:
            if not path.exists():
                data = urllib.request.urlopen(it["url"], timeout=30).read()
                path.write_bytes(data)
            w, h = Image.open(path).size
        except Exception as e:  # 한 장 실패는 건너뛴다
            return name, None
        lines = []
        for c, x1, y1, x2, y2 in it["boxes"]:
            lines.append(f"{int(c)} {(x1 + x2) / 2 / w:.6f} {(y1 + y2) / 2 / h:.6f} {(x2 - x1) / w:.6f} {(y2 - y1) / h:.6f}")
        (lbl_dir / f"{name}.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
        return name, it

    ok = 0
    rows = []
    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        for i, (name, it) in enumerate(pool.map(work, items), 1):
            if it is not None:
                ok += 1
                rows.append([name, args.split, "", it["license"], it["flickr"] or it["url"], "lvis"])
            if i % 1000 == 0:
                print(f"{i}/{len(items)}", flush=True)
    attribution = out / "attribution.csv"
    new_file = not attribution.exists()
    with open(attribution, "a", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        if new_file:
            w.writerow(["image_id", "split", "author", "license", "source", "kind"])
        w.writerows(rows)
    print(f"LVIS {args.split}: {ok}/{len(items)}장 받음 -> {out}")


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    sub = p.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("select")
    s.add_argument("--lvis", required=True)
    s.add_argument("--out", required=True)
    s.add_argument("--min-area", type=float, default=0.003)
    s.add_argument("--seed", type=int, default=7)
    s.add_argument("--cap", action="append", help="클래스=장수 (예: scarf=2000). 여러 번 줄 수 있다")
    k = sub.add_parser("pack")
    k.add_argument("--subset", required=True)
    k.add_argument("--out", required=True)
    f = sub.add_parser("fetch")
    f.add_argument("--subset", required=True)
    f.add_argument("--out", required=True)
    f.add_argument("--split", default="train", choices=["train", "val"])
    f.add_argument("--limit", type=int, default=0)
    f.add_argument("--workers", type=int, default=16)
    args = p.parse_args()
    {"select": select, "pack": pack, "fetch": fetch}[args.cmd](args)
