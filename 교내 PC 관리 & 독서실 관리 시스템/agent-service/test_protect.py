"""자기 보호 / 교사 해제 / 시계 복구 테스트.  실행:  pytest -v

윈도우 시계와 폴더 권한은 실제로 바꾸지 않고, 가짜 함수를 주입해서 호출 내용만 검증한다.
"""
import json
import os
import subprocess
import sys
from datetime import datetime

import psutil
import pytest

import release
import selfprotect
from clock_guard import ClockGuard
from clock_restore import restore_clock, to_systemtime
from selfprotect import Supervisor, ensure_peer, is_alive, write_pid


# ---------- 교사 해제 ----------
@pytest.fixture
def cfg(tmp_path):
    p = tmp_path / "release.json"
    release.set_password(p, "teacher-pw")
    return p


def test_비밀번호는_평문으로_저장되지_않는다(cfg):
    assert "teacher-pw" not in cfg.read_text(encoding="utf-8")


def test_비밀번호_검증(cfg):
    assert release.verify_password(cfg, "teacher-pw")
    assert not release.verify_password(cfg, "wrong")


def test_짧은_비밀번호는_거부한다(tmp_path):
    with pytest.raises(ValueError):
        release.set_password(tmp_path / "r.json", "abc")


def test_비밀번호_변경에는_현재_비밀번호가_필요하다(cfg):
    with pytest.raises(PermissionError):
        release.set_password(cfg, "new-password", current="wrong")
    release.set_password(cfg, "new-password", current="teacher-pw")
    assert release.verify_password(cfg, "new-password")


def test_정지_허가를_발급하면_유효하다(cfg, tmp_path):
    tok = tmp_path / "stop.token"
    release.issue_stop_token(cfg, tok, "teacher-pw", 10, now=1000.0)
    assert release.stop_authorized(cfg, tok, now=1000.0 + 599)
    assert not release.stop_authorized(cfg, tok, now=1000.0 + 601)   # 만료


def test_틀린_비밀번호로는_발급할_수_없다(cfg, tmp_path):
    tok = tmp_path / "stop.token"
    with pytest.raises(PermissionError):
        release.issue_stop_token(cfg, tok, "wrong", 10)
    assert not tok.exists()


def test_토큰의_만료시각을_고치면_무효다(cfg, tmp_path):
    tok = tmp_path / "stop.token"
    release.issue_stop_token(cfg, tok, "teacher-pw", 1, now=1000.0)
    d = json.loads(tok.read_text(encoding="utf-8"))
    d["expires"] = 9e12                                               # 학생이 만료를 늘림
    tok.write_text(json.dumps(d), encoding="utf-8")
    assert not release.stop_authorized(cfg, tok, now=2000.0)


def test_설정이나_토큰이_없거나_깨지면_허가되지_않는다(cfg, tmp_path):
    assert not release.stop_authorized(cfg, tmp_path / "none.token")
    bad = tmp_path / "bad.token"
    bad.write_text("garbage", encoding="utf-8")
    assert not release.stop_authorized(cfg, bad)
    assert not release.stop_authorized(tmp_path / "none.json", bad)


def test_허가_시간은_24시간까지(cfg, tmp_path):
    with pytest.raises(ValueError):
        release.issue_stop_token(cfg, tmp_path / "t", "teacher-pw", 24 * 60 + 1)


# ---------- pid / 상호 감시 ----------
def test_자기_pid는_살아있다고_본다(tmp_path):
    f = tmp_path / "a.pid"
    write_pid(f)
    assert is_alive(f)


def test_파일이_없거나_깨졌거나_pid가_재사용되면_죽은_것이다(tmp_path):
    assert not is_alive(tmp_path / "none.pid")
    bad = tmp_path / "bad.pid"
    bad.write_text("x", encoding="utf-8")
    assert not is_alive(bad)
    reused = tmp_path / "re.pid"
    reused.write_text(json.dumps({"pid": os.getpid(), "created": 1.0}), encoding="utf-8")  # 생성 시각이 다름
    assert not is_alive(reused)


def test_죽은_프로세스는_감지한다(tmp_path):
    p = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(30)"])
    f = tmp_path / "c.pid"
    write_pid(f, p.pid)
    assert is_alive(f)
    p.kill(); p.wait()
    assert not is_alive(f)


def test_상대가_죽었으면_다시_띄운다(tmp_path):
    calls = []
    assert ensure_peer(tmp_path / "none.pid", lambda: calls.append(1), lambda: False) is True
    assert calls == [1]


def test_상대가_살아있거나_정지_허가가_있으면_띄우지_않는다(tmp_path):
    f = tmp_path / "a.pid"
    write_pid(f)
    calls = []
    assert ensure_peer(f, lambda: calls.append(1), lambda: False) is False
    assert ensure_peer(tmp_path / "none.pid", lambda: calls.append(1), lambda: True) is False
    assert calls == []


class FakeChild:
    def __init__(self, code=1):
        self.returncode, self.terminated = code, False
        self._polls = 0

    def poll(self):                      # 첫 확인에서 바로 종료된 상태
        return self.returncode

    def terminate(self):
        self.terminated = True


def test_감시자는_자식이_죽으면_다시_실행한다():
    spawned = []
    sup = Supervisor(["x"], lambda: False, popen=lambda cmd: spawned.append(cmd) or FakeChild(),
                     sleep=lambda s: None, max_restarts=3, log=lambda m: None)
    assert sup.run() == 3
    assert len(spawned) == 3


def test_정지_허가가_있으면_다시_실행하지_않는다():
    spawned = []
    sup = Supervisor(["x"], lambda: True, popen=lambda cmd: spawned.append(cmd) or FakeChild(),
                     sleep=lambda s: None, log=lambda m: None)
    sup.run()
    assert spawned == []


def test_실행_중_정지_허가가_나오면_자식을_정리하고_끝낸다():
    state = {"n": 0}

    class Running(FakeChild):
        def poll(self):
            return None                  # 계속 실행 중

    child = Running()

    def stop():                          # 세 번째 확인부터 허가
        state["n"] += 1
        return state["n"] >= 3

    sup = Supervisor(["x"], stop, popen=lambda cmd: child, sleep=lambda s: None, log=lambda m: None)
    sup.run()
    assert child.terminated


def test_실제_프로세스가_강제종료되면_감시자가_되살린다(tmp_path):
    """진짜 자식 프로세스를 띄우고 강제 종료했을 때 새로 뜨는지 확인한다."""
    pids = []
    real_popen = subprocess.Popen

    def popen(cmd):
        p = real_popen([sys.executable, "-c", "import time; time.sleep(30)"])
        pids.append(p.pid)
        if len(pids) == 1:
            p.kill()                     # 첫 자식은 '작업 관리자로 강제 종료'된 것으로 친다
            p.wait()
        return p

    sup = Supervisor(["x"], lambda: len(pids) >= 2, popen=popen, sleep=lambda s: None, log=lambda m: None)
    sup.run()
    assert len(pids) == 2 and pids[0] != pids[1]
    for pid in pids[1:]:
        try:
            psutil.Process(pid).kill()
        except psutil.Error:
            pass


# ---------- 폴더 잠금 ----------
def test_에이전트_폴더가_아니면_잠금_명령을_만들지_않는다(tmp_path):
    with pytest.raises(ValueError):
        selfprotect.lock_commands(tmp_path)
    with pytest.raises(ValueError):
        selfprotect.lock_commands("C:\\Windows" if sys.platform == "win32" else "/etc")


@pytest.fixture
def agent_dir(tmp_path):
    (tmp_path / "agent.py").write_text("", encoding="utf-8")
    return tmp_path


def test_잠금_명령은_SYSTEM_전체_관리자_삭제금지(agent_dir):
    text = "\n".join(" ".join(c) for c in selfprotect.lock_commands(agent_dir))
    assert "/inheritance:r" in text
    assert f"{selfprotect.SYSTEM_SID}:(OI)(CI)F" in text
    assert f"/deny {selfprotect.ADMINS_SID}:(OI)(CI)(DE,DC)" in text


def test_해제_명령은_잠금을_되돌린다(agent_dir):
    text = "\n".join(" ".join(c) for c in selfprotect.unlock_commands(agent_dir))
    assert f"/remove:d {selfprotect.ADMINS_SID}" in text
    assert "/inheritance:e" in text


def test_기본은_출력만_하고_실행하지_않는다(agent_dir, capsys, monkeypatch):
    ran = []
    monkeypatch.setattr(selfprotect, "run_commands", lambda cmds: ran.append(cmds) or True)
    assert selfprotect.main(["lock", "--folder", str(agent_dir)]) == 0
    assert ran == [] and "icacls" in capsys.readouterr().out


def test_명령이_하나라도_실패하면_멈춘다():
    seen = []

    def fake_run(c, capture_output):
        seen.append(c)
        return subprocess.CompletedProcess(c, 1 if len(seen) == 2 else 0)

    assert selfprotect.run_commands([["a"], ["b"], ["c"]], run=fake_run) is False
    assert seen == [["a"], ["b"]]


# ---------- 시계 복구 ----------
class FakeTime:
    def __init__(self):
        self.wall, self.mono = 1_800_000_000.0, 1000.0


def test_조작_후_복구하면_신뢰_시각으로_설정한다(tmp_path):
    t = FakeTime()
    g = ClockGuard(tmp_path / "c.json", key=b"k", tolerance=5.0, wall=lambda: t.wall, mono=lambda: t.mono)
    expected = g.trusted_now()
    t.wall += 3600
    assert g.check() is True
    set_to = []
    assert restore_clock(g, setter=lambda dt: set_to.append(dt) or True) is True
    assert set_to == [expected]                    # 조작된 시계가 아니라 신뢰 시각으로 되돌림


def test_복구_실패는_False(tmp_path):
    t = FakeTime()
    g = ClockGuard(tmp_path / "c.json", key=b"k", wall=lambda: t.wall, mono=lambda: t.mono)
    assert restore_clock(g, setter=lambda dt: False) is False


def test_SYSTEMTIME_변환():
    st = to_systemtime(datetime(2026, 12, 22, 9, 5, 7, 123000))
    assert (st.wYear, st.wMonth, st.wDay, st.wHour, st.wMinute, st.wSecond, st.wMilliseconds) == (2026, 12, 22, 9, 5, 7, 123)
