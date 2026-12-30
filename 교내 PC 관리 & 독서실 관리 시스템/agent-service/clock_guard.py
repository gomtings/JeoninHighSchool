"""시계 조작 방어: 윈도우 시계를 바꿔도 스케줄 판정이 속지 않게 한다.

원리
  1) 시작 시점의 시계(wall)와 단조 시계(monotonic, 사용자가 못 바꿈)를 함께 기록한다.
  2) 이후 '신뢰 시각' = 시작 시계 + (단조 시계 경과). 실제 시계가 신뢰 시각과 tolerance 이상 어긋나면 조작으로 본다.
  3) 신뢰 시각을 주기적으로 파일에 서명(HMAC)해서 저장한다. 재부팅 후 시계가 저장된 시각보다 과거면 조작으로 본다.

한계 (1단계)
  - 서명 키가 코드/환경변수에 있어 관리자 권한이 있는 학생이 읽을 수 있다. 자기 보호 단계에서 보강한다.
  - 파이썬 monotonic 이 절전/최대 절전 중에 멈추는지는 윈도우 버전에 따라 다르다. 실제 노트북에서 테스트해야 한다.
  - 여기서는 조작을 '감지'하고 올바른 시각을 '계산'할 뿐, 윈도우 시계를 직접 되돌리지는 않는다.
"""
import hashlib
import hmac
import json
import os
import time
from datetime import datetime, timedelta

DEFAULT_KEY = b"change-me-before-deploy"


class ClockGuard:
    def __init__(self, state_path, key=None, tolerance=5.0, wall=time.time, mono=time.monotonic):
        self.state_path = state_path
        self.key = key or os.environ.get("SCHOOL_CLOCK_KEY", "").encode() or DEFAULT_KEY
        self.tolerance = tolerance
        self._wall, self._mono = wall, mono
        self.tampered = False  # 한 번이라도 조작이 감지되면 True 로 남는다
        self.reason = ""

        saved = self._load()
        now_wall, now_mono = self._wall(), self._mono()
        base = now_wall
        if saved is not None and saved > now_wall + tolerance:
            # 저장된 마지막 정상 시각이 지금 시계보다 미래 -> 껐다 켜면서 시계를 과거로 돌림
            self._flag(f"시계가 마지막 기록보다 {saved - now_wall:.0f}초 과거입니다 (재부팅 후 조작 의심)")
            base = saved
        self._base_wall, self._base_mono = base, now_mono

    # ---- 공개 API ----
    def trusted_now(self) -> datetime:
        """조작과 무관한 현재 시각 (로컬 시간대 기준 naive datetime)."""
        return datetime.fromtimestamp(self._base_wall + (self._mono() - self._base_mono))

    def check(self) -> bool:
        """실제 시계와 신뢰 시각을 비교한다. 어긋나면 True(조작 감지)를 돌려주고 기록한다."""
        expected = self._base_wall + (self._mono() - self._base_mono)
        drift = self._wall() - expected
        if abs(drift) > self.tolerance:
            self._flag(f"시계가 {drift:+.0f}초 어긋났습니다 (시계 조작 의심)")
            return True
        return False

    def save(self):
        """현재 신뢰 시각을 서명해서 저장한다 (주기적으로 호출)."""
        stamp = self._base_wall + (self._mono() - self._base_mono)
        payload = json.dumps({"t": stamp})
        sig = hmac.new(self.key, payload.encode(), hashlib.sha256).hexdigest()
        with open(self.state_path, "w", encoding="utf-8") as f:
            json.dump({"payload": payload, "sig": sig}, f)

    # ---- 내부 ----
    def _flag(self, reason):
        self.tampered, self.reason = True, reason

    def _load(self):
        """저장된 시각을 읽는다. 파일이 없으면 None, 서명이 틀리면 조작으로 보고 None."""
        if not os.path.exists(self.state_path):
            return None
        try:
            with open(self.state_path, encoding="utf-8") as f:
                data = json.load(f)
            good = hmac.new(self.key, data["payload"].encode(), hashlib.sha256).hexdigest()
            if not hmac.compare_digest(good, data["sig"]):
                self._flag("저장된 시각 파일의 서명이 맞지 않습니다 (파일 변조 의심)")
                return None
            return float(json.loads(data["payload"])["t"])
        except (OSError, ValueError, KeyError):
            self._flag("저장된 시각 파일을 읽을 수 없습니다 (파일 손상/변조 의심)")
            return None
