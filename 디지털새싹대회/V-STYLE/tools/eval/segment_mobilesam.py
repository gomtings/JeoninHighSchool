"""MobileSAM(박스 프롬프트)으로 옷/소품 마스크를 만들어 속도와 품질을 확인한다.

평가 세트의 정답 박스(Open Images)를 프롬프트로 준다. 실제 앱에서는 검출기의 박스가 이 자리에 들어간다.
품질은 눈으로 보는 용도(contact sheet)와 마스크가 박스를 채운 비율 같은 간단한 수치만 낸다 (정답 마스크가 없다).

사용법: python segment_mobilesam.py --encoder ... --decoder ... --sheet out.jpg [--per-class 2]
필요 패키지: onnxruntime, numpy, Pillow
"""
import argparse
import json
import statistics
import sys
import time
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image, ImageDraw

sys.stdout.reconfigure(encoding="utf-8")
sys.path.insert(0, str(Path(__file__).parent))
import evaluate as ev  # close_up

parser = argparse.ArgumentParser()
parser.add_argument("--data", type=Path, default=Path(__file__).parent / "data")
parser.add_argument("--encoder", type=Path, required=True)
parser.add_argument("--decoder", type=Path, required=True)
parser.add_argument("--sheet", type=Path, required=True)
parser.add_argument("--per-class", type=int, default=2)
parser.add_argument("--threads", type=int, default=4)
args = parser.parse_args()

options = ort.SessionOptions()
options.intra_op_num_threads = args.threads
encoder = ort.InferenceSession(str(args.encoder), options, providers=["CPUExecutionProvider"])
decoder = ort.InferenceSession(str(args.decoder), options, providers=["CPUExecutionProvider"])
CLASSES = ["Jeans", "Trousers", "Jacket", "Dress", "Shirt", "Shorts", "Watch", "Glasses", "Handbag", "Hat", "Boot", "Necklace"]


def segment(image, box):
    """image: PIL RGB, box: (x1, y1, x2, y2) 이미지 픽셀. 반환: (마스크[H, W] bool, 인코더 ms, 디코더 ms)"""
    w, h = image.size
    scale = 1024 / max(w, h)
    resized = np.asarray(image.resize((round(w * scale), round(h * scale)), Image.BILINEAR), dtype=np.float32)
    t = time.perf_counter()
    embedding = encoder.run(None, {"input_image": resized})[0]
    t_enc = (time.perf_counter() - t) * 1000
    x1, y1, x2, y2 = (v * scale for v in box)  # 1024 기준 좌표. 박스는 점 두 개(좌상=2, 우하=3)로 준다
    t = time.perf_counter()
    masks = decoder.run(None, {
        "image_embeddings": embedding,
        "point_coords": np.array([[[x1, y1], [x2, y2]]], dtype=np.float32),
        "point_labels": np.array([[2, 3]], dtype=np.float32),
        "mask_input": np.zeros((1, 1, 256, 256), dtype=np.float32),
        "has_mask_input": np.zeros(1, dtype=np.float32),
        "orig_im_size": np.array([h, w], dtype=np.float32),
    })[0]
    t_dec = (time.perf_counter() - t) * 1000
    return masks[0, 0] > 0, t_enc, t_dec


manifest = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]
picked = []
for cls in CLASSES:
    n = 0
    for e in manifest:
        for b in e["boxes"]:
            if b["cls"] == cls and b["area"] >= 0.08 and n < args.per_class:
                picked.append((e, b)); n += 1
                break

tile = 300
sheet = Image.new("RGB", (tile * 6, tile * ((len(picked) + 5) // 6)), "white")
enc_times, dec_times, fills = [], [], []
for k, (e, b) in enumerate(picked):
    img = Image.open(args.data / e["file"]).convert("RGB")
    w, h = img.size
    box = (b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h)
    if b["group"] == "item":  # 사용자가 물건을 가운데에 맞춰 비춘 장면
        frame = ev.close_up(img, b)
        side = max((b["xmax"] - b["xmin"]) * w, (b["ymax"] - b["ymin"]) * h) * 1.6
        cx, cy = (box[0] + box[2]) / 2, (box[1] + box[3]) / 2
        left, top = max(0, cx - max(side, 96) / 2), max(0, cy - max(side, 96) / 2)
        box = (box[0] - int(left), box[1] - int(top), box[2] - int(left), box[3] - int(top))
        img = frame
    mask, t_enc, t_dec = segment(img, box)
    enc_times.append(t_enc); dec_times.append(t_dec)
    inside = mask[int(box[1]):int(box[3]), int(box[0]):int(box[2])]
    fills.append(inside.mean())
    overlay = np.asarray(img).astype(np.float32)
    overlay[mask] = overlay[mask] * 0.45 + np.array([0, 255, 80], dtype=np.float32) * 0.55
    vis = Image.fromarray(overlay.astype(np.uint8))
    ImageDraw.Draw(vis).rectangle(box, outline=(255, 0, 0), width=3)
    vis.thumbnail((tile, tile))
    sheet.paste(vis, ((k % 6) * tile, (k // 6) * tile))
    print(f"{b['cls']:10s} 마스크가 박스를 채운 비율 {inside.mean():.2f}  (인코더 {t_enc:.0f} ms, 디코더 {t_dec:.0f} ms)")
sheet.save(args.sheet, quality=88)
print(f"\n인코더 중앙값 {statistics.median(enc_times):.0f} ms (최소 {min(enc_times):.0f}, 최대 {max(enc_times):.0f}), "
      f"디코더 중앙값 {statistics.median(dec_times):.0f} ms | 박스 채움 비율 평균 {np.mean(fills):.2f}")
print(f"파일: 인코더 {args.encoder.stat().st_size / 1e6:.0f} MB + 디코더 {args.decoder.stat().st_size / 1e6:.0f} MB")
