"""앱(OnDeviceAiAnalyzer + ClipTagger)과 같은 판정 흐름을 PC에서 돌려 정확도와 오탐률을 잰다.

fetch_openimages.py 가 만든 data/manifest.json 을 입력으로 쓴다. 세 가지를 잰다.
  1. 옷(clothing): 사진에 라벨된 카테고리(상의/하의/아우터/원피스)를 앱이 찾는가 (재현율)
  2. 소품(item): 신발/가방/액세서리를 가깝게 비춘 장면(close)과 사진 전체(wide)에서 맞게 분류하는가
  3. 음성(negative): 옷이 없는 장면에서 오탐이 나는가 (옷 오탐 / 소품 오탐)
Open Images 라벨은 모든 물체에 붙어 있지 않아서 정밀도는 못 재고, 재현율과 음성 장면의 오탐률만 믿을 수 있다.

앱과 맞춘 값은 아래 상수다 (코드를 고치면 같이 고친다).
  OnDeviceAiAnalyzer: INPUT 416, 신뢰도 0.5, 클래스별 엄격 기준, STRONG 0.85 (약한 옷은 CLIP이 소품을 확신하면 버린다)
  ClipTagger: 256 입력, 가운데 크롭 + 0.6 확대 두 장면, 0.7 확률 기준

사용법: python evaluate.py --clip-model <mobileclip_s2_image.onnx> [--yolo ...] [--items ...] [--save results.json]
필요 패키지: onnxruntime, numpy, Pillow
"""
import argparse
import json
import pickle
import sys
from collections import Counter, defaultdict
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
YOLO_INPUT = 416
CONFIDENCE = 0.5
STRICT = {2: 0.6, 4: 0.6, 5: 0.6}
STRONG = 0.85
ITEM_MIN_PROBABILITY = 0.6
LOGIT_SCALE = 100.0  # --logit-scale 로 바꿀 수 있다 (모델마다 알맞은 값이 다르다)
CROP = 384
ZOOM = 0.6
NORMALIZE = False
OBJECT_VETO = 0.0  # --object-veto 로 켠다 (0이면 끔)
ACCEPT = {"모자": {"모자", "비니"}}  # Open Images의 Hat 라벨에는 비니가 포함돼 있어 둘 다 정답으로 본다
CATEGORY = {0: "상의", 1: "상의", 2: "아우터", 3: "아우터", 4: "상의", 5: "상의", 6: "하의", 7: "하의", 8: "하의",
            9: "원피스", 10: "원피스", 11: "원피스", 12: "원피스"}


def load_items(path):
    items = json.loads(Path(path).read_text(encoding="utf-8"))["items"]
    emb = np.array([e["embedding"] for e in items], dtype=np.float32)
    emb /= np.linalg.norm(emb, axis=1, keepdims=True)
    return items, emb


class App:
    def __init__(self, yolo_path, clip_path, items_path, cache_path=None):
        self.yolo = ort.InferenceSession(str(yolo_path), providers=["CPUExecutionProvider"])
        self.clip = ort.InferenceSession(str(clip_path), providers=["CPUExecutionProvider"])
        self.items, self.item_emb = load_items(items_path)
        # (이미지 키) -> (YOLO 결과, 넓은 장면 임베딩, 확대 장면 임베딩). 모델/전처리를 바꾸면 캐시를 지운다
        self.cache_path = cache_path
        self.cache = pickle.loads(cache_path.read_bytes()) if cache_path and cache_path.exists() else {}

    def save_cache(self):
        if self.cache_path:
            self.cache_path.write_bytes(pickle.dumps(self.cache))

    # --- YOLO: letterbox 416, 신뢰도 기준, 카테고리별 최고 신뢰도 ---
    def detect(self, img):
        w, h = img.size
        scale = min(YOLO_INPUT / w, YOLO_INPUT / h)
        nw, nh = round(w * scale), round(h * scale)
        canvas = Image.new("RGB", (YOLO_INPUT, YOLO_INPUT), (114, 114, 114))
        canvas.paste(img.resize((nw, nh), Image.BILINEAR),
                     (int(round((YOLO_INPUT - w * scale) / 2)), int(round((YOLO_INPUT - h * scale) / 2))))
        x = (np.asarray(canvas, dtype=np.float32) / 255).transpose(2, 0, 1)[None]
        det = self.yolo.run(None, {self.yolo.get_inputs()[0].name: x})[0][0]
        best = {}
        for row in det:
            score, cls = float(row[4]), int(row[5])
            if score < CONFIDENCE or score < STRICT.get(cls, CONFIDENCE) or cls not in CATEGORY:
                continue
            cat = CATEGORY[cls]
            if cat not in best or score > best[cat]:
                best[cat] = score
        return best

    # --- CLIP 품목 분류 (ClipTagger.classifyFrame) ---
    @staticmethod
    def center_crop(img):
        w, h = img.size
        scale = max(CROP / w, CROP / h)
        resized = img.resize((max(CROP, round(w * scale)), max(CROP, round(h * scale))), Image.BILINEAR)
        left, top = (resized.width - CROP) // 2, (resized.height - CROP) // 2
        return resized.crop((left, top, left + CROP, top + CROP))

    def embed(self, img):
        x = np.asarray(img.resize((256, 256), Image.BILINEAR), dtype=np.float32) / 255
        if NORMALIZE:  # 앱은 정규화를 쓰지 않는다 (MobileCLIP 기본). 다른 변환본을 시험할 때만 켠다
            x = (x - np.array([0.48145466, 0.4578275, 0.40821073], dtype=np.float32)) / np.array([0.26862954, 0.26130258, 0.27577711], dtype=np.float32)
        x = x.transpose(2, 0, 1)[None].astype(np.float32)
        e = self.clip.run(None, {"pixel_values": x})[0][0]
        return e / np.linalg.norm(e)

    def score(self, emb):
        logits = LOGIT_SCALE * (self.item_emb @ emb)
        p = np.exp(logits - logits.max())
        p /= p.sum()
        i = int(p.argmax())
        return i, float(p[i])

    def image_features(self, img, key):
        if key not in self.cache:
            wide = self.center_crop(img)
            side = int(CROP * ZOOM)
            off = (CROP - side) // 2
            tight = wide.crop((off, off, off + side, off + side)).resize((CROP, CROP), Image.BILINEAR)
            self.cache[key] = (self.detect(img), self.embed(wide), self.embed(tight))
        return self.cache[key]

    def classify(self, features):
        """(품목 이름, 확률) 또는 None. 앱과 같이 넓은 장면과 확대 장면 중 더 확신하는 쪽을 쓴다."""
        _, ew, et = features
        (iw, pw), (it, pt) = self.score(ew), self.score(et)
        i, p = (it, pt) if pt > pw else (iw, pw)
        item = self.items[i]
        if item["none"] or p < ITEM_MIN_PROBABILITY:
            return None
        return item["label"], p

    def object_probability(self, features):
        """프레임이 옷이 아닌 일반 물체/자연 사진이라고 CLIP이 보는 확률 (object 후보에 몰린 확률의 합)."""
        _, ew, et = features
        best = 0.0
        for emb in (ew, et):
            logits = LOGIT_SCALE * (self.item_emb @ emb)
            p = np.exp(logits - logits.max()); p /= p.sum()
            best = max(best, float(sum(p[i] for i, it in enumerate(self.items) if it.get("object"))))
        return best

    def decide(self, img, key, veto=True):
        """앱의 최종 결과: ('clothes', {카테고리: 신뢰도}, 소품추정) | ('item', (이름, 확률), None) | ('none', None, None)"""
        features = self.image_features(img, key)
        clothes = features[0]
        if clothes and OBJECT_VETO and self.object_probability(features) >= OBJECT_VETO:
            clothes = {}  # 일반 물체 사진이 확실하면 옷 검출은 오탐으로 본다
        weak = bool(clothes) and all(v < STRONG for v in clothes.values())
        guess = self.classify(features) if (not clothes or weak) else None
        if clothes and not (veto and weak and guess):
            return "clothes", clothes, guess
        if guess:
            return "item", guess, None
        return "none", None, None


def close_up(img, box, context=1.6):
    """사용자가 물건을 가운데에 맞춰 비춘 장면을 흉내 낸다: 박스 중심에서 변 길이 max(w,h)*context 의 정사각형."""
    w, h = img.size
    cx, cy = (box["xmin"] + box["xmax"]) / 2 * w, (box["ymin"] + box["ymax"]) / 2 * h
    side = max((box["xmax"] - box["xmin"]) * w, (box["ymax"] - box["ymin"]) * h) * context
    side = max(side, 96)
    left, top = max(0, cx - side / 2), max(0, cy - side / 2)
    right, bottom = min(w, left + side), min(h, top + side)
    return img.crop((int(left), int(top), int(right), int(bottom)))


def pct(a, b):
    return f"{100 * a / b:5.1f}%" if b else "  -  "


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--data", type=Path, default=Path(__file__).parent / "data")
    parser.add_argument("--yolo", type=Path, default=ROOT / "app/src/main/assets/deepfashion2.onnx")
    parser.add_argument("--clip-model", type=Path, required=True)
    parser.add_argument("--items", type=Path, default=ROOT / "tools/clip/out/clip_item_embeddings.json")
    parser.add_argument("--save", type=Path)
    parser.add_argument("--cache", type=Path, help="이미지 특징 캐시 파일 (텍스트 임베딩만 바꿔 반복 평가할 때)")
    parser.add_argument("--object-veto", type=float, default=0.0, help="일반 물체 확률이 이 값 이상이면 옷 검출을 버린다")
    parser.add_argument("--item-min", type=float, default=0.6, help="소품 판정 최소 확률 (앱: 0.6)")
    parser.add_argument("--logit-scale", type=float, default=100.0, help="확률 온도 (앱: 100)")
    parser.add_argument("--clip-normalize", action="store_true", help="CLIP 표준 평균/표준편차로 정규화 (시험용)")
    parser.add_argument("--limit", type=int, default=0, help="그룹마다 이 장수까지만 (빠른 시험용)")
    args = parser.parse_args()
    sys.stdout.reconfigure(encoding="utf-8")

    global OBJECT_VETO, ITEM_MIN_PROBABILITY, LOGIT_SCALE, NORMALIZE
    NORMALIZE = args.clip_normalize
    LOGIT_SCALE = args.logit_scale
    OBJECT_VETO = args.object_veto
    ITEM_MIN_PROBABILITY = args.item_min
    app = App(args.yolo, args.clip_model, args.items, args.cache)
    entries = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]
    by_kind = defaultdict(list)
    for e in entries:
        by_kind[e["kind"]].append(e)
    if args.limit:
        by_kind = {k: v[: args.limit] for k, v in by_kind.items()}

    def load(e):
        return Image.open(args.data / e["file"]).convert("RGB")

    results = {}

    # 1. 옷 재현율 (화면의 10% 이상인 박스가 있는 카테고리가 정답)
    print("\n== 1. 옷 인식 (사진 전체를 프레임으로) ==")
    hit = Counter(); hit_noveto = Counter(); total = Counter(); vetoed = 0; missed = defaultdict(Counter)
    for e in by_kind.get("clothing", []):
        truth = {b["expect"] for b in e["boxes"] if b["group"] == "clothing" and b["area"] >= 0.10}
        img = load(e)
        kind, found, _ = app.decide(img, (e['id'], 'full'))
        found_noveto = app.image_features(img, (e['id'], 'full'))[0]
        got = set(found) if kind == "clothes" else set()
        if kind != "clothes" and found_noveto:
            vetoed += 1
        for cat in truth:
            if cat not in found_noveto:
                missed[cat][",".join(sorted(found_noveto)) or "아무것도 못 찾음"] += 1
            total[cat] += 1
            hit[cat] += cat in got
            hit_noveto[cat] += cat in found_noveto
    print(f"{'카테고리':8s} {'재현율':>8s} {'(CLIP 확인 없이)':>16s}  정답 수")
    for cat in ("상의", "하의", "아우터", "원피스"):
        print(f"{cat:8s} {pct(hit[cat], total[cat]):>8s} {pct(hit_noveto[cat], total[cat]):>16s}  {total[cat]}")
    print(f"전체     {pct(sum(hit.values()), sum(total.values())):>8s} {pct(sum(hit_noveto.values()), sum(total.values())):>16s}  {sum(total.values())}"
          f"   (CLIP 확인으로 옷이 버려진 사진 {vetoed}장)")
    for cat, c in missed.items():
        print(f"  {cat} 놓친 경우 -> 대신 찾은 것: " + ", ".join(f"{k} x{v}" for k, v in c.most_common(4)))
    results["clothing"] = {"recall": sum(hit.values()) / max(1, sum(total.values())), "per_category": {c: [hit[c], total[c]] for c in total}}

    # 2. 소품 분류
    print("\n== 2. 신발/가방/액세서리 분류 ==")
    expected_all = sorted({b["expect"] for e in by_kind.get("item", []) for b in e["boxes"] if b["group"] == "item"})
    for framing in ("close", "wide"):
        stats = defaultdict(Counter)
        confusion = defaultdict(Counter)
        for e in by_kind.get("item", []):
            img = load(e)
            boxes = [b for b in e["boxes"] if b["group"] == "item" and b["area"] >= 0.02]
            if not boxes:
                continue
            target = max(boxes, key=lambda b: b["area"])
            frame = close_up(img, target) if framing == "close" else img
            kind, found, guess = app.decide(frame, (e['id'], framing))
            exp = target["expect"]
            stats[exp]["n"] += 1
            if kind == "item" and found[0] in ACCEPT.get(exp, {exp}):
                stats[exp]["ok"] += 1
            elif kind == "item":
                stats[exp]["wrong"] += 1
                confusion[exp][found[0]] += 1
            elif kind == "clothes":
                stats[exp]["clothes"] += 1
            else:
                stats[exp]["none"] += 1
        label = "가깝게 비춘 장면(close)" if framing == "close" else "사진 전체(wide, 물건이 작게 보임)"
        print(f"\n[{label}]")
        print(f"{'품목':14s} {'정답':>7s} {'오답':>7s} {'못 찾음':>7s} {'옷으로 오인':>9s}  장수")
        tn = to = 0
        for exp in expected_all:
            s = stats[exp]
            if not s["n"]:
                continue
            tn += s["n"]; to += s["ok"]
            top_wrong = ", ".join(f"{k}x{v}" for k, v in confusion[exp].most_common(2))
            print(f"{exp:14s} {pct(s['ok'], s['n']):>7s} {pct(s['wrong'], s['n']):>7s} {pct(s['none'], s['n']):>7s} {pct(s['clothes'], s['n']):>9s}  {s['n']:3d}"
                  + (f"   혼동: {top_wrong}" if top_wrong else ""))
        print(f"{'전체':14s} {pct(to, tn):>7s}")
        results[f"item_{framing}"] = {"accuracy": to / max(1, tn), "n": tn}

    # 3. 음성(옷 없는 장면)
    print("\n== 3. 옷이 없는 장면의 오탐 ==")
    for kind_name, title in (("negative_hard", "책상/실내 장면"), ("negative", "일반 장면")):
        group = by_kind.get(kind_name, [])
        fp_clothes = fp_item = 0
        examples = []
        for e in group:
            kind, found, guess = app.decide(load(e), (e['id'], 'full'))
            if kind == "clothes":
                fp_clothes += 1; examples.append((e["id"], "옷", dict(found)))
            elif kind == "item":
                fp_item += 1; examples.append((e["id"], "소품", found))
        n = len(group)
        print(f"{title:12s} 옷 오탐 {pct(fp_clothes, n)} ({fp_clothes}/{n})   소품 오탐 {pct(fp_item, n)} ({fp_item}/{n})")
        for ex in examples[:5]:
            print(f"    {ex}")
        results[kind_name] = {"clothes_fp": fp_clothes, "item_fp": fp_item, "n": n}

    app.save_cache()
    if args.save:
        args.save.write_text(json.dumps(results, ensure_ascii=False, indent=1), encoding="utf-8")
        print(f"\n저장: {args.save}")


if __name__ == "__main__":
    main()
