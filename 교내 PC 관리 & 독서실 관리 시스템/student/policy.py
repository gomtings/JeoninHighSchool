"""[학습용 뼈대] STEP 1: 정책(차단 목록 + 통제 스케줄) 읽기와 시간대 판정.

TODO 1~7 을 순서대로 채우세요. 칸을 채울 때마다 테스트로 확인합니다.

    pytest -v test_step1_policy.py -k todo1      # 1번만 확인
    pytest -v test_step1_policy.py               # 전체 확인

막히면 슬라이드(STEP 1)를 보거나, 완성본 agent-service/policy.py 와 비교해 보세요.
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
        # TODO 1: 요일(now.weekday())이 days 안에 있고,
        #         start <= now.time() < end 이면 True 를 돌려준다. (끝 시각은 포함하지 않는다!)
        raise NotImplementedError("TODO 1")


@dataclass
class Policy:
    blacklist_processes: list = field(default_factory=list)
    blocked_sites: list = field(default_factory=list)
    windows: list = field(default_factory=list)

    def is_restricted(self, now: datetime) -> bool:
        # TODO 2: windows 중 하나라도 now 를 포함하면 True, 하나도 없으면 False
        #         (힌트: any(...) 와 w.contains(now))
        raise NotImplementedError("TODO 2")


def _parse_time(text: str) -> dtime:
    # TODO 3: "09:00" 같은 글자를 dtime(9, 0) 으로 바꿔 돌려준다.
    #         (힌트: text.split(":") 으로 나누고 int() 로 숫자로 바꾼다)
    raise NotImplementedError("TODO 3")


def parse_policy(data: dict) -> Policy:
    """JSON 에서 읽은 dict 를 Policy 로 바꾼다. 형식이 틀리면 ValueError."""
    windows = []
    for w in data.get("schedule", []):
        days = list(w["days"])
        # TODO 4: days 가 비어 있거나 0~6 밖의 숫자가 있으면 ValueError 를 일으킨다.
        #         (힌트: range(7), any(...))

        # TODO 5: w["start"], w["end"] 를 _parse_time 으로 읽어 start, end 에 담고,
        #         start >= end 이면 ValueError 를 일으킨다.
        start, end = None, None

        windows.append(Window(days, start, end))

    # TODO 6: blacklist_processes, blocked_sites 의 각 이름을 str() 로 바꿔 앞뒤 공백을 없애고
    #         (strip), 빈 이름은 버린 뒤 Policy 로 돌려준다. 키가 없으면 빈 목록.
    return Policy(windows=windows)


def load_policy(path) -> Policy:
    # TODO 7: path 의 JSON 파일을 utf-8 로 열어서 parse_policy 에 넘겨 돌려준다.
    #         (힌트: open(path, encoding="utf-8"), json.load)
    raise NotImplementedError("TODO 7")


def fetch_policy(url: str, cache_path, timeout=5.0) -> Policy:
    """[읽어 보기] 서버에서 정책을 받아 cache_path 에 저장한다. 실패하면 캐시를 읽는다.

    이 함수는 완성되어 있습니다. 코드를 읽고 '왜 이렇게 했을까?' 생각해 보세요.
    """
    try:
        with urllib.request.urlopen(url, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8")
        policy = parse_policy(json.loads(raw))  # 검증에 성공한 것만 캐시에 덮어쓴다
        with open(cache_path, "w", encoding="utf-8") as f:
            f.write(raw)
        return policy
    except (OSError, ValueError, KeyError):
        return load_policy(cache_path)
