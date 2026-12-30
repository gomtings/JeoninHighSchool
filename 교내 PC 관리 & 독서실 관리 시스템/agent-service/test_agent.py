"""에이전트 테스트.  실행:  pytest -v

시계는 가짜(FakeTime)를 주입해서 시스템 시계를 건드리지 않고 조작 상황을 재현한다.
"""
import json
import subprocess
import sys
import time
from datetime import datetime

import psutil
import pytest

from agent import run_once
from clock_guard import ClockGuard
from guard import PROTECTED, find_blacklisted, kill
from policy import fetch_policy, load_policy, parse_policy

LONG_COMMAND = (["ping", "-n", "60", "127.0.0.1"] if sys.platform == "win32" else ["sleep", "60"])

SAMPLE = {
    "blacklist_processes": ["game.exe", " "],
    "blocked_sites": ["x.com"],
    "schedule": [{"days": [0, 1, 2, 3, 4], "start": "09:00", "end": "15:30"}],
}


# ---------- 정책 / 스케줄 ----------
def test_평일_수업시간은_통제중이다():
    p = parse_policy(SAMPLE)
    assert p.is_restricted(datetime(2026, 12, 14, 10, 0))      # 월요일 10:00


def test_시간대_경계는_시작_포함_끝_제외():
    p = parse_policy(SAMPLE)
    assert p.is_restricted(datetime(2026, 12, 14, 9, 0))
    assert not p.is_restricted(datetime(2026, 12, 14, 15, 30))


def test_주말과_시간외는_통제하지_않는다():
    p = parse_policy(SAMPLE)
    assert not p.is_restricted(datetime(2026, 12, 13, 10, 0))  # 일요일
    assert not p.is_restricted(datetime(2026, 12, 14, 20, 0))


def test_시간대가_없으면_통제하지_않는다():
    assert not parse_policy({"blacklist_processes": ["a.exe"]}).is_restricted(datetime(2026, 12, 14, 10, 0))


def test_빈_이름은_차단_목록에서_걸러진다():
    assert parse_policy(SAMPLE).blacklist_processes == ["game.exe"]


@pytest.mark.parametrize("bad", [
    {"schedule": [{"days": [7], "start": "09:00", "end": "10:00"}]},
    {"schedule": [{"days": [], "start": "09:00", "end": "10:00"}]},
    {"schedule": [{"days": [0], "start": "10:00", "end": "09:00"}]},
])
def test_잘못된_정책은_거부한다(bad):
    with pytest.raises(ValueError):
        parse_policy(bad)


def test_서버_실패시_캐시를_쓴다(tmp_path):
    cache = tmp_path / "cache.json"
    cache.write_text(json.dumps(SAMPLE), encoding="utf-8")
    p = fetch_policy("http://127.0.0.1:9/policy", cache, timeout=0.5)  # 9번 포트: 접속 불가
    assert p.blacklist_processes == ["game.exe"]


def test_정책_파일을_읽는다(tmp_path):
    f = tmp_path / "p.json"
    f.write_text(json.dumps(SAMPLE), encoding="utf-8")
    assert load_policy(f).blocked_sites == ["x.com"]


# ---------- 시계 조작 방어 ----------
class FakeTime:
    def __init__(self, wall=1_800_000_000.0, mono=1000.0):
        self.wall, self.mono = wall, mono

    def tick(self, sec):  # 정상적으로 시간이 흐름
        self.wall += sec
        self.mono += sec


def make_guard(tmp_path, t):
    return ClockGuard(tmp_path / "clock.json", key=b"k", tolerance=5.0, wall=lambda: t.wall, mono=lambda: t.mono)


def test_정상적으로_흐르면_조작이_아니다(tmp_path):
    t = FakeTime()
    g = make_guard(tmp_path, t)
    t.tick(600)
    assert g.check() is False and not g.tampered


def test_시계를_앞으로_돌리면_감지하고_신뢰시각은_그대로다(tmp_path):
    t = FakeTime()
    g = make_guard(tmp_path, t)
    before = g.trusted_now()
    t.wall += 3600                      # 학생이 시계를 1시간 앞으로
    assert g.check() is True and g.tampered
    assert g.trusted_now() == before    # 단조 시계는 안 변했으므로 신뢰 시각도 그대로


def test_시계를_과거로_돌려도_감지한다(tmp_path):
    t = FakeTime()
    g = make_guard(tmp_path, t)
    t.wall -= 7200
    assert g.check() is True


def test_조작해서_수업시간_밖으로_옮겨도_통제는_유지된다(tmp_path):
    p = parse_policy(SAMPLE)
    t = FakeTime(wall=datetime(2026, 12, 14, 10, 0).timestamp())   # 월요일 10:00 (통제 중)
    g = make_guard(tmp_path, t)
    t.wall = datetime(2026, 12, 14, 20, 0).timestamp()             # 시계를 20:00 으로 조작
    g.check()
    assert not p.is_restricted(datetime.fromtimestamp(t.wall))     # 조작된 시계로는 속는다
    assert p.is_restricted(g.trusted_now())                        # 신뢰 시각으로는 여전히 통제 중


def test_재부팅후_시계를_과거로_돌리면_감지한다(tmp_path):
    t = FakeTime()
    g1 = make_guard(tmp_path, t)
    t.tick(1000)
    g1.save()
    saved = g1.trusted_now()
    t2 = FakeTime(wall=t.wall - 86400, mono=5.0)    # 재부팅(단조 시계 리셋) + 시계를 하루 전으로
    g2 = make_guard(tmp_path, t2)
    assert g2.tampered
    assert g2.trusted_now() >= saved                # 저장된 시각보다 과거로 가지 않는다


def test_재부팅후_정상이면_조작이_아니다(tmp_path):
    t = FakeTime()
    g1 = make_guard(tmp_path, t)
    t.tick(1000)
    g1.save()
    t2 = FakeTime(wall=t.wall + 300, mono=5.0)      # 5분 뒤 정상 부팅
    assert not make_guard(tmp_path, t2).tampered


def test_저장_파일을_고치면_감지한다(tmp_path):
    t = FakeTime()
    g = make_guard(tmp_path, t)
    g.save()
    f = tmp_path / "clock.json"
    data = json.loads(f.read_text(encoding="utf-8"))
    data["payload"] = json.dumps({"t": 1.0})        # 값만 바꾸고 서명은 그대로
    f.write_text(json.dumps(data), encoding="utf-8")
    assert make_guard(tmp_path, t).tampered


def test_저장_파일이_깨져도_죽지_않는다(tmp_path):
    (tmp_path / "clock.json").write_text("not json", encoding="utf-8")
    assert make_guard(tmp_path, FakeTime()).tampered


# ---------- 프로세스 차단 ----------
@pytest.fixture
def victim():
    proc = subprocess.Popen(LONG_COMMAND, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(0.5)
    yield proc, psutil.Process(proc.pid).name()
    if proc.poll() is None:
        proc.kill()
    proc.wait()


def test_보호_대상은_목록에_있어도_찾지_않는다():
    assert find_blacklisted(list(PROTECTED)) == []


def test_이미_없는_프로세스를_종료해도_오류가_나지_않는다():
    assert kill(99999999) is False


def test_통제시간이면_찾아서_종료한다(victim):
    proc, name = victim
    policy = parse_policy({"blacklist_processes": [name], "schedule": SAMPLE["schedule"]})
    res = run_once(policy, datetime(2026, 12, 14, 10, 0), do_kill=True)
    assert [(pid, r) for pid, _, r in res] == [(proc.pid, "종료 성공")]
    proc.wait(timeout=5)


def test_통제시간이_아니면_아무것도_하지_않는다(victim):
    proc, name = victim
    policy = parse_policy({"blacklist_processes": [name], "schedule": SAMPLE["schedule"]})
    assert run_once(policy, datetime(2026, 12, 14, 20, 0), do_kill=True) == []
    assert proc.poll() is None                      # 살아 있어야 한다


def test_kill_옵션이_없으면_찾기만_한다(victim):
    proc, name = victim
    policy = parse_policy({"blacklist_processes": [name], "schedule": SAMPLE["schedule"]})
    res = run_once(policy, datetime(2026, 12, 14, 10, 0), do_kill=False)
    assert res and "발견" in res[0][2]
    assert proc.poll() is None


def test_스케줄_무시_옵션(victim):
    proc, name = victim
    policy = parse_policy({"blacklist_processes": [name]})        # 시간대 없음
    assert run_once(policy, datetime(2026, 12, 14, 20, 0), do_kill=False, ignore_schedule=True)
