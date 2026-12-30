"""정책(차단 목록 + 통제 스케줄) 로드와 스케줄 판정.

정책은 JSON 파일이다. 나중에 서버가 같은 형식을 내려주면 fetch_policy()로 받아서 파일에 캐시한다.
서버에 접속하지 못하면(교내 와이파이 꺼짐 등) 마지막으로 받은 캐시를 그대로 쓴다.
"""
import json
import urllib.request
from dataclasses import dataclass, field
from datetime import datetime, time as dtime


@dataclass
class Window:
    """통제 시간대 하나. days: 0=월 ... 6=일. start <= 시각 < end 이면 통제 중."""
    days: list
    start: dtime
    end: dtime

    def contains(self, now: datetime) -> bool:
        return now.weekday() in self.days and self.start <= now.time() < self.end


@dataclass
class Policy:
    blacklist_processes: list = field(default_factory=list)
    blocked_sites: list = field(default_factory=list)  # 1단계에서는 저장만 한다 (차단 미구현)
    windows: list = field(default_factory=list)

    def is_restricted(self, now: datetime) -> bool:
        """now 가 통제 시간대 안이면 True. 시간대가 하나도 없으면 항상 False."""
        return any(w.contains(now) for w in self.windows)


def _parse_time(text: str) -> dtime:
    h, m = text.split(":")
    return dtime(int(h), int(m))


def parse_policy(data: dict) -> Policy:
    """JSON 에서 읽은 dict 를 Policy 로 바꾼다. 형식이 틀리면 ValueError."""
    windows = []
    for w in data.get("schedule", []):
        days = list(w["days"])
        if not days or any(d not in range(7) for d in days):
            raise ValueError(f"days 는 0(월)~6(일) 이어야 합니다: {days}")
        start, end = _parse_time(w["start"]), _parse_time(w["end"])
        if start >= end:
            raise ValueError(f"start 는 end 보다 빨라야 합니다: {w['start']} ~ {w['end']}")
        windows.append(Window(days, start, end))
    return Policy(
        blacklist_processes=[str(n).strip() for n in data.get("blacklist_processes", []) if str(n).strip()],
        blocked_sites=[str(s).strip() for s in data.get("blocked_sites", []) if str(s).strip()],
        windows=windows,
    )


def load_policy(path) -> Policy:
    with open(path, encoding="utf-8") as f:
        return parse_policy(json.load(f))


def fetch_policy(url: str, cache_path, timeout=5.0) -> Policy:
    """서버에서 정책을 받아 cache_path 에 저장한다. 실패하면 캐시를 읽는다 (캐시도 없으면 예외)."""
    try:
        with urllib.request.urlopen(url, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8")
        policy = parse_policy(json.loads(raw))  # 검증에 성공한 것만 캐시에 덮어쓴다
        with open(cache_path, "w", encoding="utf-8") as f:
            f.write(raw)
        return policy
    except (OSError, ValueError, KeyError):
        return load_policy(cache_path)
