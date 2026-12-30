"""STEP 6  selfprotect.py(p), watchdog.py(w) 테스트.  STEP 5 의 release.py 가 같은 폴더에 있어야 한다.

나눠서 확인하려면:  pytest -v test_step6.py -k p02   (조각 번호는 PPT 의 '치고 나서 확인' 과 같다)
모두 확인하려면:    pytest -v test_step6.py
"""


import argparse
import json
import os
import subprocess
import sys

import psutil
import pytest

import release
import selfprotect


# 아직 치지 않은 함수가 있어도 파일 전체가 실패하지 않도록, 이름을 한 번 감싸서 쓴다.
def write_pid(*a, **k):
    return selfprotect.write_pid(*a, **k)


def is_alive(*a, **k):
    return selfprotect.is_alive(*a, **k)


def ensure_peer(*a, **k):
    return selfprotect.ensure_peer(*a, **k)


def Supervisor(*a, **k):
    return selfprotect.Supervisor(*a, **k)


@pytest.fixture
def cfg(tmp_path):
    p = tmp_path / "release.json"
    release.set_password(p, "teacher-pw")
    return p


@pytest.fixture
def agent_dir(tmp_path):
    (tmp_path / "agent.py").write_text("", encoding="utf-8")
    return tmp_path


class FakeChild:
    def __init__(self, code=1):
        self.returncode, self.terminated = code, False
        self._polls = 0

    def poll(self):                      # 첫 확인에서 바로 종료된 상태
        return self.returncode

    def terminate(self):
        self.terminated = True


def test_p02_자기_보호_옵션의_기본값():
    ap = argparse.ArgumentParser()
    selfprotect.add_protect_args(ap)
    a = ap.parse_args([])
    assert a.protect is False and a.stop_token == "stop.token" and a.agent_pid == "agent.pid"
    assert ap.parse_args(["--protect"]).protect is True


def test_p03_자기_pid는_살아있다고_본다(tmp_path):
    f = tmp_path / "a.pid"
    write_pid(f)
    assert is_alive(f)


def test_p03_파일이_없거나_깨졌거나_pid가_재사용되면_죽은_것이다(tmp_path):
    assert not is_alive(tmp_path / "none.pid")
    bad = tmp_path / "bad.pid"
    bad.write_text("x", encoding="utf-8")
    assert not is_alive(bad)
    reused = tmp_path / "re.pid"
    reused.write_text(json.dumps({"pid": os.getpid(), "created": 1.0}), encoding="utf-8")  # 생성 시각이 다름
    assert not is_alive(reused)


def test_p03_죽은_프로세스는_감지한다(tmp_path):
    p = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(30)"])
    f = tmp_path / "c.pid"
    write_pid(f, p.pid)
    assert is_alive(f)
    p.kill(); p.wait()
    assert not is_alive(f)


def test_p06_감시자는_자식이_죽으면_다시_실행한다():
    spawned = []
    sup = Supervisor(["x"], lambda: False, popen=lambda cmd: spawned.append(cmd) or FakeChild(),
                     sleep=lambda s: None, max_restarts=3, log=lambda m: None)
    assert sup.run() == 3
    assert len(spawned) == 3


def test_p06_정지_허가가_있으면_다시_실행하지_않는다():
    spawned = []
    sup = Supervisor(["x"], lambda: True, popen=lambda cmd: spawned.append(cmd) or FakeChild(),
                     sleep=lambda s: None, log=lambda m: None)
    sup.run()
    assert spawned == []


def test_p06_실행_중_정지_허가가_나오면_자식을_정리하고_끝낸다():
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


def test_p06_실제_프로세스가_강제종료되면_감시자가_되살린다(tmp_path):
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


def test_p07_상대가_죽었으면_다시_띄운다(tmp_path):
    calls = []
    assert ensure_peer(tmp_path / "none.pid", lambda: calls.append(1), lambda: False) is True
    assert calls == [1]


def test_p07_상대가_살아있거나_정지_허가가_있으면_띄우지_않는다(tmp_path):
    f = tmp_path / "a.pid"
    write_pid(f)
    calls = []
    assert ensure_peer(f, lambda: calls.append(1), lambda: False) is False
    assert ensure_peer(tmp_path / "none.pid", lambda: calls.append(1), lambda: True) is False
    assert calls == []


def test_p08_에이전트_폴더가_아니면_잠금_명령을_만들지_않는다(tmp_path):
    with pytest.raises(ValueError):
        selfprotect.lock_commands(tmp_path)
    with pytest.raises(ValueError):
        selfprotect.lock_commands("C:\\Windows" if sys.platform == "win32" else "/etc")


def test_p08_잠금_명령은_SYSTEM_전체_관리자_삭제금지(agent_dir):
    text = "\n".join(" ".join(c) for c in selfprotect.lock_commands(agent_dir))
    assert "/inheritance:r" in text
    assert f"{selfprotect.SYSTEM_SID}:(OI)(CI)F" in text
    assert f"/deny {selfprotect.ADMINS_SID}:(OI)(CI)(DE,DC)" in text


def test_p09_해제_명령은_잠금을_되돌린다(agent_dir):
    text = "\n".join(" ".join(c) for c in selfprotect.unlock_commands(agent_dir))
    assert f"/remove:d {selfprotect.ADMINS_SID}" in text
    assert "/inheritance:e" in text


def test_p09_명령이_하나라도_실패하면_멈춘다():
    seen = []

    def fake_run(c, capture_output):
        seen.append(c)
        return subprocess.CompletedProcess(c, 1 if len(seen) == 2 else 0)

    assert selfprotect.run_commands([["a"], ["b"], ["c"]], run=fake_run) is False
    assert seen == [["a"], ["b"]]


def test_p11_기본은_출력만_하고_실행하지_않는다(agent_dir, capsys, monkeypatch):
    ran = []
    monkeypatch.setattr(selfprotect, "run_commands", lambda cmds: ran.append(cmds) or True)
    assert selfprotect.main(["lock", "--folder", str(agent_dir)]) == 0
    assert ran == [] and "icacls" in capsys.readouterr().out


def test_w02_정지_허가가_있으면_감시자가_바로_끝난다(cfg, tmp_path):
    import watchdog
    tok = tmp_path / "stop.token"
    release.issue_stop_token(cfg, tok, "teacher-pw", 10)
    argv = ["--release-config", str(cfg), "--stop-token", str(tok), "--supervisor-pid", str(tmp_path / "s.pid")]
    assert watchdog.main(argv) == 0
