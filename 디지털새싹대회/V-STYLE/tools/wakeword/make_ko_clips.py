"""openWakeWord 학습용 한국어 음성 묶음(zip)을 만든다. 이 PC의 Windows 내장 한국어 음성(SAPI)으로 합성한다.

만드는 것 (openWakeWord 학습 코드가 읽는 폴더 구조 그대로):
  positive_train/ positive_test/   "헤이 스타일"을 말하는 음성
  negative_train/ negative_test/   호출어가 아닌 음성 (비슷하게 들리는 말 + 앱 명령 + 일상 대화)

합성한 기본 음성을 피치(음높이)와 속도, 음량, 앞뒤 여백을 바꿔 여러 개로 늘린다. 화자가 몇 명뿐이라 실제 사람 목소리의
다양함을 다 담지는 못한다. 그래서 학습 뒤에는 꼭 실제 사람 녹음으로 평가해야 한다 (record_samples.py, eval_model.py).

사용법 (처음 한 번 pip install numpy scipy soundfile librosa):
  python make_ko_clips.py --out out/v3/ko_clips --base-clips out/v2/ko_clips/ko_wakeword --server-uploads server_uploads
  python make_ko_clips.py --out out/ko_clips --real recordings      (record_samples.py 녹음 추가)
결과: out/ko_clips/ 폴더와 out/ko_wakeword_clips.zip (Colab에 올리는 파일)
"""
import argparse
import csv
import hashlib
import json
import random
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

import numpy as np
import soundfile as sf
from scipy.signal import resample_poly

import ko_phrases

SR = 16000
HERE = Path(__file__).resolve().parent
RATES_ALL = [-3, -2, -1, 0, 1, 2, 3]
RATES_POS_TEST = [-2, 2]            # 시험용 호출어는 이 속도의 합성음에서만 만든다 (학습용과 겹치지 않게)
NEG_RATES = [-2, 0, 2]

# PowerShell 7(pwsh)은 한국어 음성이 2종(Desktop, OneCore) 보이고, 기본 powershell은 1종만 보인다
PS = shutil.which("pwsh") or "powershell"


def ps_voices() -> list[str]:
    out = subprocess.run(
        [PS, "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(HERE / "synthesize_sapi.ps1"),
         "-JobsFile", "x", "-ListVoices"],
        capture_output=True, text=True, encoding="utf-8", errors="replace", check=True).stdout
    return [line.strip() for line in out.splitlines() if line.strip()]


def synthesize(jobs: list[dict], work: Path) -> None:
    jobs_file = work / "jobs.json"
    jobs_file.write_text(json.dumps(jobs, ensure_ascii=False), encoding="utf-8")
    subprocess.run(
        [PS, "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(HERE / "synthesize_sapi.ps1"),
         "-JobsFile", str(jobs_file)], check=True)


def trim(y: np.ndarray, threshold: float = 0.002, margin: float = 0.08) -> np.ndarray:
    """앞뒤의 무음을 잘라 낸다. "ㅎ" 같은 약한 첫소리가 잘리지 않도록 기준을 아주 낮게 잡고 앞뒤에 여유를 둔다."""
    idx = np.where(np.abs(y) > threshold * max(1e-6, np.max(np.abs(y))))[0]
    if len(idx) == 0:
        return y
    pad = int(SR * margin)
    return y[max(0, idx[0] - pad): idx[-1] + 1 + pad]


def vary(base: np.ndarray, rng: random.Random, shift_pitch: bool = True) -> np.ndarray:
    """기본 음성 하나를 피치, 속도, 음량, 여백을 바꿔 새 음성으로 만든다."""
    y = base.astype(np.float32)
    # 속도 (0.90~1.10배). 리샘플링으로 속도와 음높이가 함께 자연스럽게 바뀜
    speed = rng.uniform(0.90, 1.10)
    up, down = 1000, int(round(1000 * speed))
    y = resample_poly(y, up, down).astype(np.float32)
    # 음높이 (-2 ~ +2 반음, 단일 TTS 합성음 증강 시 사용)
    if shift_pitch and rng.random() < 0.5:
        import librosa
        y = librosa.effects.pitch_shift(y, sr=SR, n_steps=rng.uniform(-2.0, 2.0))
    y = trim(y, margin=0.0)
    # 음량
    peak = max(1e-6, float(np.max(np.abs(y))))
    y = y / peak * rng.uniform(0.35, 0.95)
    # [v4.5 최적화] 원거리/생활 소음 내구성 강화를 위한 미세 노이즈 주입
    if rng.random() < 0.25:
        noise = np.random.normal(0, 0.005, len(y)).astype(np.float32)
        y = np.clip(y + noise, -1.0, 1.0)
    # 앞뒤 여백(30~180ms)
    lead = np.zeros(int(SR * rng.uniform(0.03, 0.18)), dtype=np.float32)
    tail = np.zeros(int(SR * rng.uniform(0.03, 0.18)), dtype=np.float32)
    return np.concatenate([lead, y, tail])


def build(bases: list[Path], count: int, out_dir: Path, rng: random.Random, prefix: str) -> None:
    out_dir.mkdir(parents=True, exist_ok=True)
    # 같은 소리가 나는 합성 결과(예: 이름만 다른 같은 음성)는 하나만 쓴다
    seen: set[bytes] = set()
    loaded = []
    for p in bases:
        data = sf.read(str(p), dtype="float32")[0]
        key = hashlib.md5(data.tobytes()).digest()
        if key not in seen:
            seen.add(key)
            loaded.append(trim(data))
    for i in range(count):
        y = vary(loaded[i % len(loaded)], rng, shift_pitch=True)
        sf.write(str(out_dir / f"{prefix}_{i:05d}.wav"), y, SR, subtype="PCM_16")


def add_server_uploads(server_dir: Path, root: Path, rng: random.Random, per_train: int = 20, per_test: int = 5) -> None:
    """서버에서 내려받은 voice_samples.csv 및 wav 녹음들을 학습/시험 묶음에 더한다.
    
    호출어(wake)는 positive, 그 외(other)는 negative로 들어간다.
    사용자가 2명 이상이면 마지막 사용자(f557bf3d... 28개)를 시험용(처음 보는 목소리)으로 남기고,
    앞선 사용자(4e67d5bd... 114개)를 학습용으로 쓴다.
    """
    csv_path = server_dir / "voice_samples.csv"
    if not csv_path.exists():
        print(f"  (서버 업로드 CSV 없음: {csv_path})")
        return

    with open(csv_path, "r", encoding="utf-8-sig") as f:
        rows = list(csv.DictReader(f))

    if not rows:
        print(f"  (서버 업로드 데이터 비어있음)")
        return

    users = sorted(set(r["user_id"] for r in rows))
    test_user = users[-1] if len(users) >= 2 else None
    print(f"서버 실제 녹음 처리: 총 {len(rows)}개 (사용자 {len(users)}명, 시험 평가 사용자: {test_user[:8] if test_user else '랜덤 20%'}...)")

    buckets = {"positive_train": [], "positive_test": [], "negative_train": [], "negative_test": []}
    for r in rows:
        kind = r.get("kind", "")
        sign = "positive" if kind == "wake" else "negative"
        fname = Path(r.get("file", "")).name
        fpath = server_dir / fname
        if not fpath.exists():
            continue

        is_test = (r["user_id"] == test_user) if test_user else (rng.random() < 0.2)
        target = f"{sign}_test" if is_test else f"{sign}_train"
        buckets[target].append(fpath)

    for name, files in buckets.items():
        if not files:
            continue
        per = per_train if name.endswith("train") else per_test
        out_dir = root / name
        out_dir.mkdir(parents=True, exist_ok=True)
        for fi, f in enumerate(files):
            data, sr = sf.read(str(f), dtype="float32")
            if data.ndim > 1:
                data = data.mean(axis=1)
            if sr != SR:
                from scipy.signal import resample_poly
                from math import gcd
                g = gcd(SR, sr)
                data = resample_poly(data, SR // g, sr // g).astype("float32")
            y = trim(data)
            # 원본 정제본
            sf.write(str(out_dir / f"server_raw_{name}_{fi:04d}.wav"), y, SR, subtype="PCM_16")
            # 빠른 리샘플링/볼륨/여백 증강본
            for k in range(per):
                sf.write(str(out_dir / f"server_aug_{name}_{fi:04d}_{k:02d}.wav"), vary(y, rng, shift_pitch=False), SR, subtype="PCM_16")
        print(f"  서버 실제 녹음 -> {name}: 원본 {len(files)}개 + 증강 {len(files) * per}개 = {len(files) * (per + 1)}개")


def add_real(real_dir: Path, root: Path, rng: random.Random, per_pos_train: int, per_pos_test: int) -> None:
    """record_samples.py로 녹음한 실제 사람 목소리를 학습/시험 묶음에 더한다."""
    people = sorted(p for p in real_dir.iterdir() if p.is_dir())
    if not people:
        print(f"  (실제 녹음 없음: {real_dir})")
        return

    def split(files: list[Path], person_index: int) -> tuple[list[Path], list[Path]]:
        if len(people) >= 2:
            return ([], files) if person_index == len(people) - 1 else (files, [])
        cut = max(1, int(len(files) * 0.8))
        return files[:cut], files[cut:]

    buckets = {"positive_train": [], "positive_test": [], "negative_train": [], "negative_test": []}
    for pi, person in enumerate(people):
        for kind, sign in (("pos", "positive"), ("neg", "negative")):
            files = sorted((person / kind).glob("*.wav"))
            train, test = split(files, pi)
            buckets[f"{sign}_train"] += train
            buckets[f"{sign}_test"] += test

    for name, files in buckets.items():
        if not files:
            continue
        per = per_pos_train if name.endswith("train") else per_pos_test
        out_dir = root / name
        for fi, f in enumerate(files):
            y = trim(sf.read(str(f), dtype="float32")[0] if sf.info(str(f)).channels == 1
                     else sf.read(str(f), dtype="float32")[0].mean(axis=1))
            for k in range(per):
                sf.write(str(out_dir / f"real_{name}_{fi:04d}_{k:02d}.wav"), vary(y, rng, shift_pitch=False), SR, subtype="PCM_16")
        print(f"  실제 녹음 -> {name}: {len(files)}개 x {per} = {len(files) * per}개")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--out", type=Path, default=HERE / "out" / "ko_clips")
    parser.add_argument("--base-clips", type=Path, help="기존 합성 음성 폴더 (예: out/v2/ko_clips/ko_wakeword). 지정하면 SAPI 합성을 건너뛰고 기존 합성음을 복사해 씀")
    parser.add_argument("--server-uploads", type=Path, help="server_uploads 폴더 (voice_samples.csv 및 wav 파일들)")
    parser.add_argument("--pos-train", type=int, default=2000)
    parser.add_argument("--pos-test", type=int, default=400)
    parser.add_argument("--neg-train", type=int, default=2000)
    parser.add_argument("--neg-test", type=int, default=400)
    parser.add_argument("--seed", type=int, default=7)
    parser.add_argument("--real", type=Path, help="record_samples.py가 만든 recordings 폴더. 실제 사람 목소리를 학습에 더한다 (강력 권장)")
    args = parser.parse_args()
    rng = random.Random(args.seed)

    out = args.out
    if out.exists():
        shutil.rmtree(out)
    root = out / "ko_wakeword"       # Colab 학습 폴더 이름과 같게 (MODEL_NAME 폴더 아래에 풀린다)
    root.mkdir(parents=True, exist_ok=True)

    if args.base_clips and args.base_clips.exists():
        print(f"기존 합성 음성 복사 중: {args.base_clips} -> {root}")
        for sub in ["positive_train", "positive_test", "negative_train", "negative_test"]:
            src_sub = args.base_clips / sub
            dst_sub = root / sub
            if src_sub.exists():
                shutil.copytree(src_sub, dst_sub, dirs_exist_ok=True)
                print(f"  {sub}: 기존 합성 음성 {len(list(dst_sub.glob('*.wav')))}개 복사 완료")
    else:
        voices = ps_voices()
        if not voices:
            sys.exit("한국어 Windows 음성을 찾지 못했어요. 설정 > 시간 및 언어 > 음성에서 한국어 음성을 설치하세요.")
        print("사용할 음성:", voices)

        work = out.parent / "_work"
        if work.exists():
            shutil.rmtree(work)
        (work / "pos").mkdir(parents=True)
        (work / "neg").mkdir(parents=True)

        jobs: list[dict] = []
        pos_train_bases: list[Path] = []
        pos_test_bases: list[Path] = []
        for vi, voice in enumerate(voices):
            for ti, text in enumerate(ko_phrases.POSITIVE_TEXTS):
                for rate in RATES_ALL:
                    path = work / "pos" / f"p_{vi}_{ti}_{rate}.wav"
                    jobs.append({"out": str(path), "voice": voice, "rate": rate, "text": text})
                    (pos_test_bases if rate in RATES_POS_TEST else pos_train_bases).append(path)

        neg_texts = ko_phrases.CONFUSABLE + ko_phrases.DAILY
        order = list(range(len(neg_texts)))
        rng.shuffle(order)
        n_test_sent = max(1, int(len(order) * 0.2))
        test_ids = set(order[:n_test_sent])
        neg_train_bases: list[Path] = []
        neg_test_bases: list[Path] = []
        for ni, text in enumerate(neg_texts):
            for vi, voice in enumerate(voices):
                for rate in NEG_RATES:
                    path = work / "neg" / f"n_{ni}_{vi}_{rate}.wav"
                    jobs.append({"out": str(path), "voice": voice, "rate": rate, "text": text})
                    (neg_test_bases if ni in test_ids else neg_train_bases).append(path)

        print(f"기본 음성 합성 {len(jobs)}개 (호출어 {len(pos_train_bases) + len(pos_test_bases)}, 그 외 {len(neg_train_bases) + len(neg_test_bases)})")
        synthesize(jobs, work)

        for name, bases, count, prefix in [
            ("positive_train", pos_train_bases, args.pos_train, "pt"),
            ("positive_test", pos_test_bases, args.pos_test, "pe"),
            ("negative_train", neg_train_bases, args.neg_train, "nt"),
            ("negative_test", neg_test_bases, args.neg_test, "ne"),
        ]:
            build(bases, count, root / name, rng, prefix)
            print(f"  {name}: {count}개 (기본 음성 {len(bases)}개 중 서로 다른 것들에서 변형)")
        shutil.rmtree(work)

    if args.server_uploads and args.server_uploads.exists():
        add_server_uploads(args.server_uploads, root, rng)

    if args.real:
        add_real(args.real, root, rng, per_pos_train=30, per_pos_test=10)

    # ── zip ─────────────────────────────────────────────────────────────
    zip_path = out.parent / "ko_wakeword_clips.zip"
    print(f"\nzip 파일 생성 중: {zip_path} ...")
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as z:
        for f in sorted(root.rglob("*.wav")):
            z.write(f, f.relative_to(root).as_posix())
    print(f"완료: {zip_path} ({zip_path.stat().st_size / 1e6:.1f} MB)")


if __name__ == "__main__":
    main()
