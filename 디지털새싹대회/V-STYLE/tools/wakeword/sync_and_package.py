#!/usr/bin/env python3
"""호출어 학습 데이터 서버 자동 동기화 및 스마트 패키징 도구.

동작 순서:
  1. 서버(PHP API)에서 DB의 voice_samples 메타데이터를 가져와 CSV를 갱신한다.
  2. 로컬에 없는 새 WAV 파일들을 서버에서 증분(Zip 일괄) 다운로드한다.
  3. 직전 학습(last_train_state.json) 대비 신규 음성 수, 신규 화자 수를 분석한다.
  4. 추가 학습이 필요한 조건(신규 화자 2명 이상 OR 신규 음성 150개 이상)을 판별한다.
  5. 조건 충족 시(또는 --force) 자동으로 make_ko_clips.py를 호출하여 새 버전 ko_wakeword_clips.zip을 빌드한다.
"""
from __future__ import annotations

import argparse
import csv
import io
import json
import os
import re
import shutil
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

# Windows cp949 콘솔 출력 호환 설정
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")

ROOT_DIR = Path(__file__).resolve().parent.parent.parent
WAKE_DIR = Path(__file__).resolve().parent
LOCAL_PROPERTIES_PATH = ROOT_DIR / "local.properties"
DEFAULT_UPLOADS_DIR = WAKE_DIR / "server_uploads"
DEFAULT_STATE_FILE = WAKE_DIR / "last_train_state.json"
BASE_CLIPS_DIR = WAKE_DIR / "out" / "v2" / "ko_clips" / "ko_wakeword"


def load_local_properties() -> dict[str, str]:
    props: dict[str, str] = {}
    if LOCAL_PROPERTIES_PATH.is_file():
        for line in LOCAL_PROPERTIES_PATH.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            if "=" in line:
                k, v = line.split("=", 1)
                props[k.strip()] = v.strip()
    return props


def resolve_server_url(arg_server: str | None) -> str:
    if arg_server:
        return arg_server.rstrip("/")
    env_val = os.environ.get("COMMUNITY_BASE_URL", "").strip()
    if env_val:
        return env_val.rstrip("/")
    props = load_local_properties()
    prop_val = props.get("COMMUNITY_BASE_URL", "").strip()
    if prop_val:
        return prop_val.rstrip("/")
    return "https://files.solimatics.co.kr/Jeonin_School/jeonin_vstyle/db"


DEFAULT_ADMIN_TOKEN = "jeonin_vstyle_wake_admin_2026!@#"


def resolve_admin_token(arg_token: str | None) -> str:
    if arg_token:
        return arg_token.strip()
    env_val = os.environ.get("VOICE_ADMIN_TOKEN", "").strip()
    if env_val:
        return env_val
    props = load_local_properties()
    prop_val = props.get("VOICE_ADMIN_TOKEN", "").strip()
    if prop_val:
        return prop_val
    return DEFAULT_ADMIN_TOKEN


def fetch_metadata(server_url: str, token: str) -> list[dict]:
    url = f"{server_url}/api.php?r=voice_admin_export"
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": "V-STYLE-VoiceSync/1.0",
            "X-Admin-Token": token,
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            data = json.loads(resp.read().decode("utf-8"))
            if not data.get("ok"):
                raise RuntimeError(f"서버 오류: {data.get('message', '알 수 없는 응답')}")
            return data.get("samples", [])
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"HTTP {e.code}: {body}") from e


def download_missing_files_zip(server_url: str, token: str, missing_files: list[str], dest_dir: Path) -> int:
    if not missing_files:
        return 0
    url = f"{server_url}/api.php?r=voice_admin_download"
    payload = json.dumps({"files": missing_files}).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=payload,
        headers={
            "Content-Type": "application/json",
            "User-Agent": "V-STYLE-VoiceSync/1.0",
            "X-Admin-Token": token,
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            content = resp.read()
            with zipfile.ZipFile(io.BytesIO(content)) as zf:
                zf.extractall(dest_dir)
                return len(zf.namelist())
    except Exception as e:
        print(f"  [경고] 일괄 Zip 다운로드 실패 ({e}). 개별 파일 다운로드로 대체합니다...", file=sys.stderr)
        return download_missing_files_individually(server_url, token, missing_files, dest_dir)


def download_missing_files_individually(server_url: str, token: str, missing_files: list[str], dest_dir: Path) -> int:
    downloaded = 0
    for name in missing_files:
        url = f"{server_url}/api.php?r=voice_admin_file&file={urllib.parse.quote(name)}"
        req = urllib.request.Request(
            url,
            headers={
                "User-Agent": "V-STYLE-VoiceSync/1.0",
                "X-Admin-Token": token,
            },
        )
        try:
            with urllib.request.urlopen(req, timeout=15) as resp:
                (dest_dir / name).write_bytes(resp.read())
                downloaded += 1
        except Exception as e:
            print(f"  [실패] {name} 다운로드 오류: {e}", file=sys.stderr)
    return downloaded


def save_csv(samples: list[dict], csv_path: Path) -> None:
    fields = ["id", "user_id", "kind", "text", "file", "duration_ms", "created_at"]
    with open(csv_path, "w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fields)
        writer.writeheader()
        for s in samples:
            writer.writerow({k: s.get(k, "") for k in fields})


def read_local_csv(csv_path: Path) -> list[dict]:
    if not csv_path.is_file():
        return []
    with open(csv_path, "r", encoding="utf-8") as f:
        return list(csv.DictReader(f))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--server", help="커뮤니티 서버 API 주소 (미지정 시 local.properties의 COMMUNITY_BASE_URL)")
    parser.add_argument("--token", help="관리자 토큰 (미지정 시 local.properties의 VOICE_ADMIN_TOKEN)")
    parser.add_argument("--dest", type=Path, default=DEFAULT_UPLOADS_DIR, help="음성 파일 저장 폴더")
    parser.add_argument("--state", type=Path, default=DEFAULT_STATE_FILE, help="직전 학습 상태 JSON 파일")
    parser.add_argument("--min-samples", type=int, default=150, help="추가 학습을 권장할 최소 신규 음성 수 (기본: 150)")
    parser.add_argument("--min-speakers", type=int, default=2, help="추가 학습을 권장할 최소 신규 화자 수 (기본: 2)")
    parser.add_argument("--force", action="store_true", help="기준 미달이라도 강제로 패키징 수행")
    parser.add_argument("--skip-download", action="store_true", help="서버 동기화 생략하고 현재 로컬 데이터만 분석/패키징")
    args = parser.parse_args()

    args.dest.mkdir(parents=True, exist_ok=True)
    csv_path = args.dest / "voice_samples.csv"

    # 1. 서버 동기화
    server_url = resolve_server_url(args.server)
    token = resolve_admin_token(args.token)

    if not args.skip_download:
        if not token:
            print("[알림] VOICE_ADMIN_TOKEN이 지정되지 않아 서버 다운로드를 건너뛰고 로컬 파일로 점검합니다.")
            print("       (서버 config.php의 admin_token과 local.properties의 VOICE_ADMIN_TOKEN을 맞춰주세요)\n")
        else:
            print(f"[*] 서버 연결 중: {server_url}")
            try:
                remote_samples = fetch_metadata(server_url, token)
                print(f"[*] 서버 DB 전체 샘플: {len(remote_samples)}개")

                # 누락된 파일 탐색
                missing = [s["file"] for s in remote_samples if s.get("file") and not (args.dest / s["file"]).is_file()]
                if missing:
                    print(f"[*] 신규 음성 파일 {len(missing)}개 일괄 다운로드 중...")
                    got = download_missing_files_zip(server_url, token, missing, args.dest)
                    print(f"[*] 다운로드 완료: {got}/{len(missing)}개")
                else:
                    print("[*] 모든 음성 파일이 이미 최신 상태입니다 (신규 다운로드 없음).")

                # CSV 갱신
                save_csv(remote_samples, csv_path)
                print(f"[*] 메타데이터 저장 완료: {csv_path.name}")
            except Exception as e:
                print(f"[!] 서버 동기화 오류: {e}")
                print("    로컬에 저장된 기존 데이터로 분석을 계속합니다.\n")

    # 2. 로컬 데이터 분석
    samples = read_local_csv(csv_path)
    if not samples:
        print("[!] 음성 데이터가 없습니다. server_uploads 폴더에 voice_samples.csv를 확인해 주세요.")
        sys.exit(1)

    total_count = len(samples)
    wake_count = sum(1 for s in samples if s.get("kind") == "wake")
    other_count = sum(1 for s in samples if s.get("kind") == "other")
    curr_speakers = set(s.get("user_id", "")[:8] for s in samples if s.get("user_id"))

    # 3. 직전 학습 상태 비교
    state = {}
    if args.state.is_file():
        try:
            state = json.loads(args.state.read_text(encoding="utf-8"))
        except Exception:
            pass

    last_ver = state.get("version", "v3")
    prev_count = state.get("samples_count", 0)
    prev_speakers = set(state.get("speakers", []))

    delta_samples = total_count - prev_count
    new_speakers = curr_speakers - prev_speakers

    print("\n" + "=" * 60)
    print(" [호출어 데이터셋 현황 및 추가 학습 판별 리포트]")
    print("=" * 60)
    print(f"  * 직전 학습 버전 : {last_ver} (기준 샘플 {prev_count}개, 화자 {len(prev_speakers)}명)")
    print(f"  * 현재 총 데이터 : {total_count}개 (호출어: {wake_count}개, 일반문장: {other_count}개)")
    print(f"  * 고유 화자 수   : {len(curr_speakers)}명 ({', '.join(sorted(curr_speakers))})")
    print("-" * 60)
    print(f"  * 신규 추가 샘플 : +{delta_samples}개 (목표 기준: {args.min_samples}개)")
    print(f"  * 신규 추가 화자 : +{len(new_speakers)}명 ({', '.join(sorted(new_speakers)) or '없음'}) (목표 기준: {args.min_speakers}명)")
    print("=" * 60)

    # 4. 판정
    need_train = (len(new_speakers) >= args.min_speakers) or (delta_samples >= args.min_samples) or args.force

    if not need_train:
        print("\n[판정: 추가 학습 대기 (코랩 실행 불필요)]")
        print("   이유: 아직 새로운 화자나 데이터가 충분히 모이지 않았습니다.")
        print(f"   현재 신규 샘플 +{delta_samples}개 (기준: {args.min_samples}개 이상) / 신규 화자 +{len(new_speakers)}명 (기준: {args.min_speakers}명 이상)")
        print("   데이터가 더 모인 뒤 다시 이 스크립트를 실행해 주세요.")
        print("   (강제로 패키징하려면 --force 옵션을 사용하세요)\n")
        return

    # 5. 자동 패키징
    # 다음 버전 번호 계산 (예: v3 -> v4)
    m = re.match(r"v(\d+)", last_ver)
    next_ver_num = int(m.group(1)) + 1 if m else 4
    next_ver = f"v{next_ver_num}"

    print(f"\n[판정: 추가 학습 적극 권장!]")
    print(f"   신규 데이터(+{delta_samples}개) 및 신규 화자({len(new_speakers)}명)가 반영되어 인식률이 향상될 수 있습니다.")
    print(f"   새 데이터셋 버전 [{next_ver}] 패키징을 시작합니다...")

    out_ver_dir = WAKE_DIR / "out" / next_ver
    out_clips_dir = out_ver_dir / "ko_clips"
    out_zip = out_ver_dir / "ko_wakeword_clips.zip"

    # make_ko_clips.py 실행
    make_clips_script = WAKE_DIR / "make_ko_clips.py"
    cmd = [
        sys.executable,
        str(make_clips_script),
        "--out", str(out_clips_dir),
        "--base-clips", str(BASE_CLIPS_DIR),
        "--server-uploads", str(args.dest),
    ]

    print(f"\n[*] 실행: {' '.join(cmd)}")
    res = subprocess.run(cmd)
    if res.returncode != 0:
        print("[!] make_ko_clips.py 실행 실패", file=sys.stderr)
        sys.exit(res.returncode)

    # Zip 압축 생성
    print(f"\n[*] 학습 데이터 압축 중: {out_zip}...")
    zip_base = str(out_ver_dir / "ko_wakeword_clips")
    shutil.make_archive(zip_base, "zip", str(out_clips_dir))

    zip_size_mb = out_zip.stat().st_size / (1024 * 1024)
    print(f"[*] 압축 완료! 파일 크기: {zip_size_mb:.1f} MB ({out_zip})")

    # 새 상태 기록 제안
    new_state = {
        "version": next_ver,
        "trained_at": None,  # 코랩 학습 완료 후 갱신
        "samples_count": total_count,
        "wake_count": wake_count,
        "other_count": other_count,
        "speakers": sorted(curr_speakers),
        "onnx_model": f"ko_wakeword_{next_ver}.onnx",
    }
    temp_state_file = out_ver_dir / "train_state_candidate.json"
    temp_state_file.write_text(json.dumps(new_state, indent=2, ensure_ascii=False), encoding="utf-8")

    print("\n" + "=" * 60)
    print(f" [{next_ver}] 학습용 데이터셋 패키징 완료!")
    print("=" * 60)
    print(f" 1. 생성된 파일: {out_zip}")
    print(" 2. 다음 단계 (Colab):")
    print(f"    - 구글 코랩(train_korean_wakeword.ipynb)을 열고")
    print(f"    - 생성된 '{out_zip.name}' 파일을 업로드한 뒤 실행하세요.")
    print(f"    - 학습이 완료되면 'ko_wakeword_{next_ver}.onnx'가 생성됩니다.")
    print(f" 3. 코랩 학습이 끝나면 아래 명령으로 상태를 갱신하세요:")
    print(f"    cp {temp_state_file} {args.state}")
    print("=" * 60 + "\n")


if __name__ == "__main__":
    main()
