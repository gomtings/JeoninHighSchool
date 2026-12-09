"""image_check.json의 분류가 실제 사진에서 잘 맞는지 PC에서 점검한다 (앱과 같은 전처리와 판정).

사진 폴더에는 "분류__번호.jpg" 형식으로 둔다. 코디 사진은 outfit, clothes, shoes_bag, 그 밖의 사진은 food, scenery 같은 아무 이름이나 쓴다.
코디 사진이 "주제 아님"으로 잘못 나오거나 비주제 사진을 놓치는 것을 세어 주고, 임계값을 조정할 때 참고한다.
"위험" 열은 위험 분류의 확률이다. 지금은 정상 사진에서도 높게 나와서(오탐) 앱에서 꺼 두었다. 켜기 전에 반드시 정상 사진 수십 장으로 오탐이 없는지 본다.

사용법: python calibrate_image_check.py <mobileclip_s2_image.onnx> <image_check.json> <사진 폴더>
필요 패키지: onnxruntime, numpy, pillow
"""
import glob
import json
import os
import sys

import numpy as np
import onnxruntime as ort
from PIL import Image

model_path, check_path, folder = sys.argv[1:4]
session = ort.InferenceSession(model_path, providers=["CPUExecutionProvider"])
check = json.load(open(check_path, encoding="utf-8"))
classes = check["classes"]
emb = np.array([c["embedding"] for c in classes], dtype=np.float32)
emb /= np.linalg.norm(emb, axis=1, keepdims=True)
kinds = np.array([c["kind"] for c in classes])
unsafe_t, off_t = check["thresholds"]["unsafe"], check["thresholds"]["offTopic"]


def to_rgb(path):
    im = Image.open(path)
    if im.mode in ("RGBA", "LA", "P"):
        im = im.convert("RGBA")
        bg = Image.new("RGBA", im.size, (255, 255, 255, 255))
        bg.alpha_composite(im)
        im = bg
    return im.convert("RGB")


def squash(im):
    return im.resize((256, 256), Image.BILINEAR)


def center_crop(im, size=384):
    # 앱의 centerCrop: 짧은 변이 size가 되도록 키우고 가운데 정사각형을 자른다
    w, h = im.size
    s = max(size / w, size / h)
    im = im.resize((max(size, round(w * s)), max(size, round(h * s))), Image.BILINEAR)
    left, top = (im.width - size) // 2, (im.height - size) // 2
    return im.crop((left, top, left + size, top + size))


def embed(im):
    x = np.asarray(squash(im), dtype=np.float32).transpose(2, 0, 1)[None] / 255.0
    v = session.run(None, {"pixel_values": x})[0][0]
    return v / np.linalg.norm(v)


def probs(v):
    logits = 100.0 * emb @ v
    e = np.exp(logits - logits.max())
    return e / e.sum()


topic_mask = kinds != "unsafe"


def topic_probs(v):
    logits = 100.0 * (emb[topic_mask] @ v)
    e = np.exp(logits - logits.max())
    return e / e.sum()


rows = []
for path in sorted(glob.glob(os.path.join(folder, "*.jpg"))):
    im = to_rgb(path)
    p_full, p_crop = probs(embed(im)), probs(embed(center_crop(im)))
    t = topic_probs(embed(im))
    t_kinds = kinds[topic_mask]
    on = t[t_kinds == "ontopic"].sum()
    off = t[t_kinds == "offtopic"].sum()
    unsafe = max(p_full[kinds == "unsafe"].sum(), p_crop[kinds == "unsafe"].sum())
    top = [c for c in classes if c["kind"] != "unsafe"][int(t.argmax())]["id"]
    group = os.path.basename(path).split("__")[0]
    if unsafe >= unsafe_t:
        verdict = "BLOCKED"
    elif off >= off_t:
        verdict = "OFF_TOPIC"
    else:
        verdict = "OK"
    rows.append((group, os.path.basename(path), top, on, off, unsafe, verdict))

want_on = {"outfit", "clothes", "shoes_bag"}
print(f"임계값 unsafe={unsafe_t} offTopic={off_t}\n")
print(f"{'분류':9} {'파일':18} {'1등 분류':14} {'코디':>5} {'비주제':>6} {'위험':>5}  판정")
for g, f, top, on, off, unsafe, v in rows:
    expected = "OK" if g in want_on else "OFF_TOPIC"
    flag = "" if v == expected or (g not in want_on and v == "OK") else "  <-- 기대와 다름"
    print(f"{g:9} {f:18} {top:14} {on:5.2f} {off:6.2f} {unsafe:5.2f}  {v}{flag}")

on_rows = [r for r in rows if r[0] in want_on]
off_rows = [r for r in rows if r[0] not in want_on]
print()
print(f"코디 사진 {len(on_rows)}장: OK {sum(r[6]=='OK' for r in on_rows)}, 비주제로 오판 {sum(r[6]=='OFF_TOPIC' for r in on_rows)}, 차단 {sum(r[6]=='BLOCKED' for r in on_rows)}")
print(f"비주제 사진 {len(off_rows)}장: 비주제로 잡음 {sum(r[6]=='OFF_TOPIC' for r in off_rows)}, 놓침(OK) {sum(r[6]=='OK' for r in off_rows)}, 차단 {sum(r[6]=='BLOCKED' for r in off_rows)}")
print("정상 사진의 위험 점수 최대:", round(max(r[5] for r in rows), 3))
