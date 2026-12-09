"""이미지 특징(CLIP, DINOv2)의 품질을 같은 사진, 같은 분류기로 비교한다 (소품 분류).

텍스트 없이 라벨로 학습하는 분류기(로지스틱 회귀, 이웃 투표)를 5-fold 교차검증으로 평가한다.
이것은 "텍스트 프롬프트로 바로 분류하는 제로샷"이 아니라 "라벨 데이터를 모아 학습했을 때"의 비교다.
CLIP 제로샷 정확도는 evaluate.py 가 따로 잰다.

사용법: python probe_features.py --clip-model ... --dino-model ... [--clip-cache features.pkl]
필요 패키지: onnxruntime, numpy, Pillow, scikit-learn
"""
import argparse
import json
import pickle
import sys
import time
import statistics
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image
from sklearn.linear_model import LogisticRegression
from sklearn.model_selection import StratifiedKFold, cross_val_predict
from sklearn.neighbors import KNeighborsClassifier

sys.stdout.reconfigure(encoding="utf-8")
sys.path.insert(0, str(Path(__file__).parent))
import evaluate as ev  # close_up, App.center_crop

parser = argparse.ArgumentParser()
parser.add_argument("--data", type=Path, default=Path(__file__).parent / "data")
parser.add_argument("--clip-model", type=Path, required=True)
parser.add_argument("--dino-model", type=Path, required=True)
parser.add_argument("--clip-cache", type=Path, help="evaluate.py가 만든 features.pkl (있으면 CLIP 임베딩을 재사용)")
args = parser.parse_args()

options = ort.SessionOptions()
options.intra_op_num_threads = 4
clip = ort.InferenceSession(str(args.clip_model), options, providers=["CPUExecutionProvider"])
dino = ort.InferenceSession(str(args.dino_model), options, providers=["CPUExecutionProvider"])
cache = pickle.loads(args.clip_cache.read_bytes()) if args.clip_cache else {}

MEAN = np.array([0.485, 0.456, 0.406], dtype=np.float32)
STD = np.array([0.229, 0.224, 0.225], dtype=np.float32)


def clip_embed(img):
    x = (np.asarray(img.resize((256, 256), Image.BILINEAR), dtype=np.float32) / 255).transpose(2, 0, 1)[None]
    e = clip.run(None, {"pixel_values": x})[0][0]
    return e / np.linalg.norm(e)


def dino_embed(img):
    x = ((np.asarray(img.resize((224, 224), Image.BICUBIC), dtype=np.float32) / 255 - MEAN) / STD).transpose(2, 0, 1)[None].astype(np.float32)
    tokens = dino.run(None, {"pixel_values": x})[0][0]          # [1 + 256, 384]
    feature = np.concatenate([tokens[0], tokens[1:].mean(axis=0)])  # CLS + 패치 평균 (선형 분류의 표준 특징)
    return feature / np.linalg.norm(feature)


entries = [e for e in json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"] if e["kind"] == "item"]
X_clip, X_dino, y = [], [], []
for e in entries:
    boxes = [b for b in e["boxes"] if b["group"] == "item" and b["area"] >= 0.02]
    if not boxes:
        continue
    target = max(boxes, key=lambda b: b["area"])
    frame = ev.App.center_crop(ev.close_up(Image.open(args.data / e["file"]).convert("RGB"), target))  # 앱과 같은 384 가운데 크롭
    key = (e["id"], "close")
    X_clip.append(cache[key][1] if key in cache else clip_embed(frame))
    X_dino.append(dino_embed(frame))
    # Open Images의 Hat에는 비니가 섞여 있어 모자로 합친다 (evaluate.py의 ACCEPT와 같은 취급)
    y.append(target["expect"])
X_clip, X_dino, y = np.array(X_clip), np.array(X_dino), np.array(y)
print(f"사진 {len(y)}장, 클래스 {len(set(y))}개 (가장 적은 클래스 {min(np.unique(y, return_counts=True)[1])}장)")

folds = StratifiedKFold(5, shuffle=True, random_state=0)


def cv(X, model):
    return 100 * (cross_val_predict(model, X, y, cv=folds) == y).mean()


print(f"\n{'특징':28s} {'차원':>5s} {'로지스틱 회귀':>12s} {'이웃 투표(k=5)':>14s}")
for name, X in (("MobileCLIP S2 (현재)", X_clip), ("DINOv2-small", X_dino), ("CLIP + DINOv2 합침", np.hstack([X_clip, X_dino]))):
    lr = cv(X, LogisticRegression(C=20, max_iter=3000))
    knn = cv(X, KNeighborsClassifier(5, metric="cosine", weights="distance"))
    print(f"{name:28s} {X.shape[1]:5d} {lr:11.1f}% {knn:13.1f}%")

# 속도: 같은 PC에서 한 번 추론하는 시간 (스레드 4)
def timing(session, size, name):
    x = np.random.default_rng(0).random((1, 3, size, size), dtype=np.float32)
    for _ in range(3):
        session.run(None, {name: x})
    t = []
    for _ in range(20):
        a = time.perf_counter(); session.run(None, {name: x}); t.append((time.perf_counter() - a) * 1000)
    return statistics.median(t)


print(f"\n추론 시간(PC, 스레드 4): MobileCLIP S2 256px {timing(clip, 256, 'pixel_values'):.0f} ms | DINOv2-small 224px {timing(dino, 224, 'pixel_values'):.0f} ms")
print(f"파일 크기: MobileCLIP S2 {args.clip_model.stat().st_size / 1e6:.0f} MB | DINOv2-small {args.dino_model.stat().st_size / 1e6:.0f} MB")
