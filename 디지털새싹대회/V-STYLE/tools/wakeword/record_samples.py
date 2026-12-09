"""이 PC의 마이크로 호출어/일상 대화를 녹음해 평가용 wav 묶음을 만든다. (실제 사람 목소리로 모델을 검증하기 위한 것)

사용법 (pip install sounddevice soundfile numpy):
  python record_samples.py --name 홍길동 --pos 20 --neg 20
  -> recordings/홍길동/pos/*.wav (호출어), recordings/홍길동/neg/*.wav (그 외)

여러 사람이 각각 한 번씩 녹음하면(--name을 바꿔서) 화자 차이를 볼 수 있어서 좋습니다. 한 사람당 5분이면 됩니다.
녹음은 이 PC 안에만 저장되고 어디로도 보내지 않습니다.
"""
import argparse
import random
import time
from pathlib import Path

import numpy as np
import sounddevice as sd
import soundfile as sf

SR = 16000
NEG_PROMPTS = [
    "오늘 날씨가 정말 좋네요", "내 옷장 보여줘", "코디 추천해줘", "헤이", "스타일", "배고픈데 뭐 먹을까",
    "지금 몇 시예요", "스타일 좋은 옷이네요", "헤이 친구 어디 가", "주말에 영화 볼까요", "전화 좀 받아 볼게요",
    "이 노래 좋다", "커피 한 잔 할래요", "내일 비가 온대요", "다른 코디 보여줘", "헤이 스타 라는 노래",
    "스캔", "설정 열어줘", "엄마 저 왔어요", "잠깐만 기다려 주세요",
]


def record(seconds: float) -> np.ndarray:
    data = sd.rec(int(seconds * SR), samplerate=SR, channels=1, dtype="float32")
    sd.wait()
    return data[:, 0]


def main() -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--name", required=True, help="녹음하는 사람 이름(폴더 이름)")
    ap.add_argument("--pos", type=int, default=20, help="호출어 녹음 횟수")
    ap.add_argument("--neg", type=int, default=20, help="호출어가 아닌 말 녹음 횟수")
    ap.add_argument("--phrase", default="헤이 스타일")
    ap.add_argument("--out", type=Path, default=Path(__file__).parent / "recordings")
    args = ap.parse_args()

    root = args.out / args.name
    (root / "pos").mkdir(parents=True, exist_ok=True)
    (root / "neg").mkdir(parents=True, exist_ok=True)

    print(f"\n[{args.name}] 호출어 \"{args.phrase}\"를 {args.pos}번, 다른 말을 {args.neg}번 녹음합니다.")
    print("엔터를 누르면 2초 동안 녹음합니다. 자연스럽게, 가끔은 조금 멀리서나 빠르게/느리게 말해 보세요.\n")

    for i in range(args.pos):
        input(f"  호출어 {i + 1}/{args.pos}: 엔터 후 \"{args.phrase}\"라고 말하세요 > ")
        time.sleep(0.2)
        sf.write(str(root / "pos" / f"pos_{i:03d}.wav"), record(2.0), SR, subtype="PCM_16")

    prompts = [random.choice(NEG_PROMPTS) for _ in range(args.neg)]
    for i, text in enumerate(prompts):
        input(f"  다른 말 {i + 1}/{args.neg}: 엔터 후 \"{text}\"라고 말하세요 > ")
        time.sleep(0.2)
        sf.write(str(root / "neg" / f"neg_{i:03d}.wav"), record(3.0), SR, subtype="PCM_16")

    print(f"\n저장 완료: {root}")


if __name__ == "__main__":
    main()
