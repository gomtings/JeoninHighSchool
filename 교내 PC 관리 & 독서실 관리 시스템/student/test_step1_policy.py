"""STEP 1 확인 테스트.  실행:  pytest -v test_step1_policy.py

테스트 이름의 todo1 ~ todo7 은 policy.py 의 TODO 1~7 과 같습니다.
한 칸씩 채우면서 해당 번호만 돌려 보세요:  pytest -v test_step1_policy.py -k todo3
"""
import json
from datetime import datetime, time as dtime

import pytest

from policy import Policy, Window, _parse_time, fetch_policy, load_policy, parse_policy

MON_10 = datetime(2026, 12, 14, 10, 0)      # 월요일 10:00
SUN_10 = datetime(2026, 12, 13, 10, 0)      # 일요일 10:00
WEEKDAYS = Window([0, 1, 2, 3, 4], dtime(9, 0), dtime(15, 30))

SAMPLE = {
    "blacklist_processes": ["game.exe", " "],
    "blocked_sites": [" x.com "],
    "schedule": [{"days": [0, 1, 2, 3, 4], "start": "09:00", "end": "15:30"}],
}


# ---------- TODO 1 Window.contains ----------
def test_todo1_평일_수업시간은_포함한다():
    assert WEEKDAYS.contains(MON_10) is True


def test_todo1_시작은_포함하고_끝은_제외한다():
    assert WEEKDAYS.contains(datetime(2026, 12, 14, 9, 0)) is True
    assert WEEKDAYS.contains(datetime(2026, 12, 14, 15, 30)) is False


def test_todo1_주말과_시간외는_포함하지_않는다():
    assert WEEKDAYS.contains(SUN_10) is False
    assert WEEKDAYS.contains(datetime(2026, 12, 14, 20, 0)) is False


# ---------- TODO 2 Policy.is_restricted ----------
def test_todo2_시간대_하나라도_맞으면_통제중():
    evening = Window([0], dtime(19, 0), dtime(22, 0))
    p = Policy(windows=[WEEKDAYS, evening])
    assert p.is_restricted(MON_10) is True
    assert p.is_restricted(datetime(2026, 12, 14, 20, 0)) is True
    assert p.is_restricted(datetime(2026, 12, 14, 17, 0)) is False


def test_todo2_시간대가_없으면_통제하지_않는다():
    assert Policy().is_restricted(MON_10) is False


# ---------- TODO 3 _parse_time ----------
def test_todo3_글자를_시각으로_바꾼다():
    assert _parse_time("09:00") == dtime(9, 0)
    assert _parse_time("15:30") == dtime(15, 30)


def test_todo3_한자리_시도_읽는다():
    assert _parse_time("7:05") == dtime(7, 5)


# ---------- TODO 4 days 검사 ----------
@pytest.mark.parametrize("days", [[7], [], [-1], [0, 9]])
def test_todo4_잘못된_요일은_거부한다(days):
    with pytest.raises(ValueError):
        parse_policy({"schedule": [{"days": days, "start": "09:00", "end": "10:00"}]})


# ---------- TODO 5 start / end 검사 ----------
@pytest.mark.parametrize("start,end", [("10:00", "09:00"), ("10:00", "10:00")])
def test_todo5_시작이_끝보다_빠르지_않으면_거부한다(start, end):
    with pytest.raises(ValueError):
        parse_policy({"schedule": [{"days": [0], "start": start, "end": end}]})


def test_todo5_올바른_시간대는_Window_로_만든다():
    w = parse_policy(SAMPLE).windows[0]
    assert (w.days, w.start, w.end) == ([0, 1, 2, 3, 4], dtime(9, 0), dtime(15, 30))


# ---------- TODO 6 이름 정리 ----------
def test_todo6_빈_이름은_버리고_공백은_없앤다():
    p = parse_policy(SAMPLE)
    assert p.blacklist_processes == ["game.exe"]
    assert p.blocked_sites == ["x.com"]


def test_todo6_키가_없으면_빈_목록():
    p = parse_policy({})
    assert (p.blacklist_processes, p.blocked_sites, p.windows) == ([], [], [])


# ---------- TODO 7 load_policy ----------
def test_todo7_파일에서_정책을_읽는다(tmp_path):
    f = tmp_path / "p.json"
    f.write_text(json.dumps(SAMPLE), encoding="utf-8")
    assert load_policy(f).blocked_sites == ["x.com"]


def test_todo7_한글이_들어_있어도_읽는다(tmp_path):
    f = tmp_path / "p.json"
    f.write_text(json.dumps({"blacklist_processes": ["한글게임.exe"]}, ensure_ascii=False), encoding="utf-8")
    assert load_policy(f).blacklist_processes == ["한글게임.exe"]


# ---------- 마무리 확인 (이미 완성된 fetch_policy 포함) ----------
def test_final_샘플_정책으로_월요일은_통제_일요일은_아니다():
    p = load_policy("policy.sample.json")
    assert p.is_restricted(MON_10) is True
    assert p.is_restricted(SUN_10) is False


def test_final_서버에_못_닿으면_캐시를_쓴다(tmp_path):
    cache = tmp_path / "cache.json"
    cache.write_text(json.dumps(SAMPLE), encoding="utf-8")
    p = fetch_policy("http://127.0.0.1:9/policy", cache, timeout=0.5)   # 9번 포트: 접속 불가
    assert p.blacklist_processes == ["game.exe"]
