"""분할 모델들의 추론 시간을 같은 PC, 같은 조건(앱과 같은 스레드 4개)에서 비교한다.
PC 시간은 폰과 다르다. 절대값이 아니라 모델 사이의 비율을 보는 용도다.

사용법: python bench_seg.py --yolo deepfashion2.onnx --rfdetr nano.onnx small.onnx [--runs 30]
"""
import argparse
import platform
import statistics
import time
from pathlib import Path

import numpy as np
import onnxruntime as ort

parser = argparse.ArgumentParser()
parser.add_argument("--yolo", type=Path, required=True)
parser.add_argument("--rfdetr", "--others", dest="rfdetr", type=Path, nargs="*", default=[])
parser.add_argument("--runs", type=int, default=30)
parser.add_argument("--threads", type=int, default=4)
args = parser.parse_args()


def bench(path, size):
    options = ort.SessionOptions()
    options.intra_op_num_threads = args.threads
    session = ort.InferenceSession(str(path), options, providers=["CPUExecutionProvider"])
    name = session.get_inputs()[0].name
    x = np.random.default_rng(0).random((1, 3, size, size), dtype=np.float32)
    for _ in range(3):
        session.run(None, {name: x})
    times = []
    for _ in range(args.runs):
        t = time.perf_counter()
        outputs = session.run(None, {name: x})
        _ = [np.asarray(o) for o in outputs]
        times.append((time.perf_counter() - t) * 1000)
    return statistics.median(times), min(times), max(times)


print(f"CPU: {platform.processor()} | onnxruntime {ort.__version__} | 스레드 {args.threads} | {args.runs}회 중앙값")
rows = [("YOLO26n-seg (현재)", args.yolo, 416)]
for p in args.rfdetr:
    size = int(ort.InferenceSession(str(p), providers=["CPUExecutionProvider"]).get_inputs()[0].shape[2])
    rows.append((f"비교 모델 ({p.stem})", p, size))
base = None
print(f"{'모델':32s} {'입력':>5s} {'중앙값(ms)':>11s} {'최소':>7s} {'최대':>7s} {'파일(MB)':>9s} {'현재 대비':>9s}")
for name, path, size in rows:
    med, lo, hi = bench(path, size)
    base = base or med
    print(f"{name:32s} {size:5d} {med:11.1f} {lo:7.1f} {hi:7.1f} {path.stat().st_size / 1e6:9.1f} {med / base:8.1f}x")
