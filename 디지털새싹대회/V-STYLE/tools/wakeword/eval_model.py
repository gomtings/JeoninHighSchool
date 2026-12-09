"""학습한 openWakeWord 모델(.onnx)을 PC에서 평가한다. Vosk 시험과 같은 방식으로 "호출어 인식률"과 "오작동"을 센다.

각 wav 파일을 80ms 단위로 모델에 흘려 보내면서 가장 높았던 점수를 기록한다. 점수가 임계값 이상이면 "반응"으로 본다.
  - 호출어 폴더(--pos)의 파일에서 반응하면 인식 성공, 반응하지 않으면 놓침
  - 그 외 폴더(--neg)의 파일에서 반응하면 오작동
임계값을 0.3~0.9로 바꿔 가며 표로 보여 주므로, 앱에 쓸 값을 고르는 데 쓴다.

사용 예:
  python eval_model.py --model models/ko_wakeword.onnx --pos wavs/pos --neg wavs/neg
  python eval_model.py --model hey_jarvis --pos english_pos --neg english_neg     (사전학습 모델 이름도 가능)
필요 패키지: numpy soundfile onnxruntime openwakeword (pip install --no-deps openwakeword)
"""
import argparse
import sys
from pathlib import Path

import numpy as np
import soundfile as sf

FRAME = 1280          # 80ms @ 16kHz. openWakeWord가 한 번에 받는 크기
THRESHOLDS = [0.05, 0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9]


def load_model(model_arg: str):
    import openwakeword
    from openwakeword.model import Model

    path = Path(model_arg)
    if path.suffix == ".onnx" and path.exists():
        return Model(wakeword_models=[str(path)], inference_framework="onnx")
    # 사전학습 모델 이름(예: hey_jarvis)이면 내려받아 쓴다
    openwakeword.utils.download_models([model_arg])
    return Model(wakeword_models=[model_arg], inference_framework="onnx")


def max_score(model, wav_path: Path, pad_seconds: float = 1.0) -> float:
    """파일 하나를 흘려 보내고, 가장 높았던 점수를 돌려준다. 끝에 무음을 붙여 마지막 소리까지 처리되게 한다."""
    y, sr = sf.read(str(wav_path), dtype="float32")
    if y.ndim > 1:
        y = y.mean(axis=1)
    if sr != 16000:
        from scipy.signal import resample_poly
        from math import gcd
        g = gcd(16000, sr)
        y = resample_poly(y, 16000 // g, sr // g).astype("float32")
    pcm = (np.clip(y, -1, 1) * 32767).astype(np.int16)
    pcm = np.concatenate([np.zeros(16000 // 2, np.int16), pcm, np.zeros(int(16000 * pad_seconds), np.int16)])

    model.reset()
    best = 0.0
    for i in range(0, len(pcm) - FRAME + 1, FRAME):
        scores = model.predict(pcm[i:i + FRAME])
        best = max(best, max(scores.values()))
    return float(best)


def collect(folder: str | None) -> list[Path]:
    if not folder:
        return []
    return sorted(Path(folder).rglob("*.wav"))


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--model", required=True, help=".onnx 경로 또는 사전학습 모델 이름")
    ap.add_argument("--pos", help="호출어가 들어 있는 wav 폴더")
    ap.add_argument("--neg", help="호출어가 없는 wav 폴더(일상 대화, 비슷한 말, 소음 등)")
    ap.add_argument("--show", type=int, default=0, help="점수가 높은 오작동 파일을 이만큼 보여 줌")
    args = ap.parse_args()

    model = load_model(args.model)
    pos_files, neg_files = collect(args.pos), collect(args.neg)
    if not pos_files and not neg_files:
        sys.exit("--pos 또는 --neg 폴더에 wav가 없어요.")

    pos = [max_score(model, p) for p in pos_files]
    neg = [max_score(model, p) for p in neg_files]

    print(f"\n호출어 {len(pos)}개, 호출어 아님 {len(neg)}개")
    print(f"{'임계값':>6}  {'인식(호출어)':>14}  {'오작동(그 외)':>16}")
    for t in THRESHOLDS:
        ph = sum(s >= t for s in pos)
        nh = sum(s >= t for s in neg)
        pos_txt = f"{ph}/{len(pos)} ({ph / len(pos) * 100:.0f}%)" if pos else "-"
        neg_txt = f"{nh}/{len(neg)} ({nh / len(neg) * 100:.1f}%)" if neg else "-"
        print(f"{t:>6.1f}  {pos_txt:>14}  {neg_txt:>16}")

    if pos:
        print(f"\n호출어 점수: 중앙값 {np.median(pos):.2f}, 최소 {min(pos):.2f}, 최대 {max(pos):.2f}")
    if neg:
        print(f"그 외 점수: 중앙값 {np.median(neg):.2f}, 최대 {max(neg):.2f}")
    if args.show and neg:
        worst = sorted(zip(neg, neg_files), reverse=True)[: args.show]
        print("\n점수가 높았던 호출어 아님 파일:")
        for score, path in worst:
            print(f"  {score:.2f}  {path}")


if __name__ == "__main__":
    main()
