"""검출/분할 모델들의 추론 시간을 같은 PC에서 비교한다. 입력이 여러 개인 모델(D-FINE 등)도 된다.

PC가 바빠지면 측정값이 흔들리므로, 모델을 번갈아 가며(라운드마다 한 번씩) 재서 같은 시점의 값끼리 비교한다.
PC 시간은 폰과 다르다. 절대값이 아니라 모델 사이의 비율을 보는 용도다.

사용법: python bench_compare.py 이름=경로:크기 [이름=경로:크기 ...] [--rounds 40] [--threads 4]
  첫 모델이 기준(1.0x)이다. 추가 입력 orig_target_sizes 가 있으면 [[크기, 크기]]로 채운다.
"""
import argparse
import platform
import statistics
import time
from pathlib import Path

import numpy as np
import onnxruntime as ort

parser = argparse.ArgumentParser()
parser.add_argument("models", nargs="+", help="이름=경로:입력크기")
parser.add_argument("--rounds", type=int, default=40)
parser.add_argument("--threads", type=int, default=4)
args = parser.parse_args()

options = ort.SessionOptions()
options.intra_op_num_threads = args.threads
entries = []
for spec in args.models:
    name, rest = spec.split("=", 1)
    path, size = rest.rsplit(":", 1)
    size = int(size)
    session = ort.InferenceSession(path, options, providers=["CPUExecutionProvider"])
    feeds = {}
    for i in session.get_inputs():
        if len(i.shape) == 4:
            feeds[i.name] = np.random.default_rng(0).random((1, 3, size, size), dtype=np.float32)
        else:  # orig_target_sizes [N, 2]
            feeds[i.name] = np.array([[size, size]], dtype=np.int64)
    entries.append((name, Path(path), session, feeds))

print(f"CPU: {platform.processor()} | onnxruntime {ort.__version__} | 스레드 {args.threads} | {args.rounds}라운드(번갈아 측정)")
for _, _, session, feeds in entries:  # 준비 운동
    for _ in range(3):
        session.run(None, feeds)
times = {name: [] for name, *_ in entries}
for _ in range(args.rounds):
    for name, _, session, feeds in entries:
        t = time.perf_counter()
        outputs = session.run(None, feeds)
        _ = [np.asarray(o) for o in outputs]
        times[name].append((time.perf_counter() - t) * 1000)

base = statistics.median(times[entries[0][0]])
print(f"{'모델':28s} {'중앙값(ms)':>11s} {'최소':>7s} {'25%':>7s} {'75%':>7s} {'파일(MB)':>9s} {'기준 대비':>9s}")
for name, path, _, _ in entries:
    t = sorted(times[name])
    q1, q3 = t[len(t) // 4], t[3 * len(t) // 4]
    med = statistics.median(t)
    print(f"{name:28s} {med:11.1f} {t[0]:7.1f} {q1:7.1f} {q3:7.1f} {path.stat().st_size / 1e6:9.1f} {med / base:8.2f}x")
