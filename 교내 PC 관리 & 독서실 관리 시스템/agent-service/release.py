"""교사용 해제 절차: 교사 비밀번호로 '정지 허가 토큰'을 발급한다.

자기 보호(자동 재실행)가 켜진 에이전트는 이 토큰이 유효할 때만 스스로 끝나고, 감시자도 다시 띄우지 않는다.
졸업/전학/점검 때 교사가 이 절차로 정상 종료한다. 자기 보호보다 **먼저** 있어야 하는 기능이다.

사용:
    python release.py set-password            # 최초 1회: 교사 비밀번호 등록
    python release.py stop --minutes 10       # 10분 동안 정지 허가 (비밀번호 확인)
    python release.py clear                   # 발급한 허가를 즉시 취소

한계: 비밀번호 해시 파일을 읽을 수 있는 관리자 권한 학생은 토큰을 위조할 수 있다.
      서비스(SYSTEM)로 옮기고 파일 ACL 을 잠그는 단계에서 보강한다.
"""
import argparse
import getpass
import hashlib
import hmac
import json
import os
import sys
import time

MAX_MINUTES = 24 * 60
_N, _R, _P = 2 ** 14, 8, 1


def _hash(password, salt):
    return hashlib.scrypt(password.encode("utf-8"), salt=salt, n=_N, r=_R, p=_P, dklen=32)


def set_password(cfg_path, password, current=None):
    """교사 비밀번호를 등록한다. 이미 있으면 현재 비밀번호(current)가 맞아야 바꿀 수 있다."""
    if len(password) < 6:
        raise ValueError("비밀번호는 6자 이상이어야 합니다")
    if os.path.exists(cfg_path) and not verify_password(cfg_path, current or ""):
        raise PermissionError("현재 비밀번호가 맞지 않습니다")
    salt = os.urandom(16)
    with open(cfg_path, "w", encoding="utf-8") as f:
        json.dump({"salt": salt.hex(), "hash": _hash(password, salt).hex()}, f)


def _load(cfg_path):
    try:
        with open(cfg_path, encoding="utf-8") as f:
            d = json.load(f)
        return bytes.fromhex(d["salt"]), bytes.fromhex(d["hash"])
    except (OSError, ValueError, KeyError):
        return None


def verify_password(cfg_path, password):
    cfg = _load(cfg_path)
    return cfg is not None and hmac.compare_digest(_hash(password, cfg[0]), cfg[1])


def _sign(key, expires):
    return hmac.new(key, f"stop:{expires}".encode(), hashlib.sha256).hexdigest()


def issue_stop_token(cfg_path, token_path, password, minutes, now=None):
    """비밀번호가 맞으면 minutes 분 동안 유효한 정지 허가 토큰을 쓴다."""
    if not 0 < minutes <= MAX_MINUTES:
        raise ValueError(f"minutes 는 1~{MAX_MINUTES} 이어야 합니다")
    if not verify_password(cfg_path, password):
        raise PermissionError("비밀번호가 맞지 않습니다")
    expires = (time.time() if now is None else now) + minutes * 60
    key = _load(cfg_path)[1]
    with open(token_path, "w", encoding="utf-8") as f:
        json.dump({"expires": expires, "sig": _sign(key, expires)}, f)
    return expires


def stop_authorized(cfg_path, token_path, now=None):
    """유효한(서명이 맞고 만료 전인) 정지 허가 토큰이 있으면 True. 설정/토큰이 없거나 깨졌으면 False."""
    cfg = _load(cfg_path)
    if cfg is None:
        return False
    try:
        with open(token_path, encoding="utf-8") as f:
            t = json.load(f)
        expires = float(t["expires"])
        if not hmac.compare_digest(_sign(cfg[1], expires), t["sig"]):
            return False
    except (OSError, ValueError, KeyError, TypeError):
        return False
    return (time.time() if now is None else now) < expires


def main(argv=None):
    ap = argparse.ArgumentParser(description="교사용 해제 절차")
    ap.add_argument("action", choices=["set-password", "stop", "clear"])
    ap.add_argument("--minutes", type=int, default=10)
    ap.add_argument("--config", default="release.json")
    ap.add_argument("--token", default="stop.token")
    a = ap.parse_args(argv)
    try:
        if a.action == "set-password":
            cur = getpass.getpass("현재 비밀번호 (처음이면 엔터): ") if os.path.exists(a.config) else None
            pw = getpass.getpass("새 비밀번호: ")
            if pw != getpass.getpass("다시 입력: "):
                print("비밀번호가 서로 다릅니다.")
                return 1
            set_password(a.config, pw, cur)
            print("등록했습니다.")
        elif a.action == "stop":
            issue_stop_token(a.config, a.token, getpass.getpass("교사 비밀번호: "), a.minutes)
            print(f"{a.minutes}분 동안 정지를 허가했습니다.")
        else:
            if os.path.exists(a.token):
                os.remove(a.token)
            print("허가를 취소했습니다.")
    except (ValueError, PermissionError) as e:
        print(f"실패: {e}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
