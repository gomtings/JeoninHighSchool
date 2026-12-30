"""자기 보호: 상호 감시(감시자 <-> 에이전트)와 설치 폴더 잠금.

상호 감시
  - 감시자(Supervisor)가 에이전트를 자식으로 실행하고, 죽으면 다시 띄운다.
  - 에이전트는 반대로 감시자가 살아 있는지 확인하고, 죽었으면 다시 띄운다.
  - 둘 중 하나만 강제 종료하면 곧 되살아난다. 단, 교사의 정지 허가 토큰(release.py)이 유효하면 둘 다 정상 종료한다.

폴더 잠금
  - icacls 로 일반 관리자 그룹의 삭제 권한을 막고 SYSTEM 만 전체 제어를 갖게 한다. 해제 명령도 같이 만든다.
  - 기본은 실행하지 않고 **명령만 출력**한다 (--apply 를 줘야 실제 적용). 테스트 PC에서 먼저 해제까지 확인할 것.

한계 (파이썬 프로토타입)
  - 작업 관리자에서 감시자와 에이전트를 **동시에** 종료하거나 '프로세스 트리 종료'를 하면 되살아나지 못한다.
    진짜 방어는 Windows 서비스(SYSTEM + 복구 옵션)로 옮길 때 가능하다.
  - 폴더를 잠그면 에이전트가 그 폴더 안에 파일을 쓸 수 없다. 상태/캐시 파일은 다른 폴더에 두거나, SYSTEM 으로 실행할 것.
"""
import argparse
import json
import os
import subprocess
import sys
import time

import psutil

ADMINS_SID = "*S-1-5-32-544"   # BUILTIN\Administrators
SYSTEM_SID = "*S-1-5-18"       # NT AUTHORITY\SYSTEM


def add_protect_args(ap):
    """agent.py 와 watchdog.py 가 함께 쓰는 자기 보호 옵션."""
    ap.add_argument("--protect", action="store_true",
                    help="자기 보호: 감시자와 상호 감시 (교사 정지 허가가 있어야 종료)")
    ap.add_argument("--release-config", default="release.json",
                    help="교사 비밀번호 파일 (release.py set-password 로 생성)")
    ap.add_argument("--stop-token", default="stop.token", help="교사 정지 허가 토큰 파일")
    ap.add_argument("--agent-pid", default="agent.pid")
    ap.add_argument("--supervisor-pid", default="supervisor.pid")


# ---------- pid 파일 ----------
def write_pid(path, pid=None):
    pid = pid or os.getpid()
    with open(path, "w", encoding="utf-8") as f:
        json.dump({"pid": pid, "created": psutil.Process(pid).create_time()}, f)


def is_alive(path):
    """pid 파일의 프로세스가 살아 있으면 True. pid 가 재사용된 다른 프로세스는 생성 시각이 달라서 걸러낸다."""
    try:
        with open(path, encoding="utf-8") as f:
            d = json.load(f)
        p = psutil.Process(int(d["pid"]))
        return abs(p.create_time() - float(d["created"])) < 1.0 and p.is_running()
    except (OSError, ValueError, KeyError, psutil.Error):
        return False


# ---------- 감시자 ----------
class Supervisor:
    """cmd 를 자식 프로세스로 실행하고, 정지 허가가 없는 한 죽을 때마다 다시 실행한다."""

    def __init__(self, cmd, stop_check, pid_file=None, restart_delay=1.0, popen=subprocess.Popen,
                 sleep=time.sleep, max_restarts=None, log=print):
        self.cmd, self.stop_check, self.pid_file = cmd, stop_check, pid_file
        self.restart_delay, self._popen, self._sleep = restart_delay, popen, sleep
        self.max_restarts, self.log = max_restarts, log
        self.restarts = 0

    def run(self):
        if self.pid_file:
            write_pid(self.pid_file)
        while not self.stop_check():
            child = self._popen(self.cmd)
            while child.poll() is None:
                if self.stop_check():          # 교사가 정지를 허가함 -> 자식도 정리하고 끝낸다
                    child.terminate()
                    return self.restarts
                self._sleep(0.2)
            if self.stop_check():
                break
            self.restarts += 1
            self.log(f"에이전트가 종료됨(코드 {child.returncode}) -> "
                     f"{self.restart_delay}초 뒤 재실행 ({self.restarts}회)")
            if self.max_restarts is not None and self.restarts >= self.max_restarts:
                break
            self._sleep(self.restart_delay)
        return self.restarts


def ensure_peer(pid_file, spawn, stop_check):
    """상대 프로세스가 죽어 있고 정지 허가가 없으면 spawn() 으로 다시 띄운다. 띄웠으면 True."""
    if stop_check() or is_alive(pid_file):
        return False
    spawn()
    return True


def spawn_detached(cmd):
    """부모와 분리된 새 프로세스로 실행한다 (부모가 죽어도 살아남게)."""
    flags = 0
    if sys.platform == "win32":
        flags = subprocess.DETACHED_PROCESS | subprocess.CREATE_NEW_PROCESS_GROUP | subprocess.CREATE_NO_WINDOW
    return subprocess.Popen(cmd, creationflags=flags, stdin=subprocess.DEVNULL,
                            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, close_fds=True)


# ---------- 폴더 잠금 ----------
def _check_folder(folder):
    """잠가도 되는 폴더인지 확인한다. 에이전트 폴더(agent.py 가 있는 곳)만 허용해서 실수로 시스템 폴더를 잠그지 않는다."""
    folder = os.path.abspath(folder)
    if not os.path.isfile(os.path.join(folder, "agent.py")):
        raise ValueError(f"에이전트 폴더가 아닙니다 (agent.py 없음): {folder}")
    return folder


def lock_commands(folder):
    folder = _check_folder(folder)
    return [
        ["icacls", folder, "/inheritance:r"],
        ["icacls", folder, "/grant:r", f"{SYSTEM_SID}:(OI)(CI)F"],
        ["icacls", folder, "/grant:r", f"{ADMINS_SID}:(OI)(CI)RX"],
        ["icacls", folder, "/deny", f"{ADMINS_SID}:(OI)(CI)(DE,DC)"],
    ]


def unlock_commands(folder):
    folder = _check_folder(folder)
    return [
        ["icacls", folder, "/remove:d", ADMINS_SID],
        ["icacls", folder, "/grant:r", f"{ADMINS_SID}:(OI)(CI)F"],
        ["icacls", folder, "/inheritance:e"],
    ]


def run_commands(cmds, run=subprocess.run):
    """명령을 차례로 실행한다. 하나라도 실패하면 거기서 멈추고 False."""
    for c in cmds:
        if run(c, capture_output=True).returncode != 0:
            return False
    return True


def main(argv=None):
    ap = argparse.ArgumentParser(description="설치 폴더 잠금/해제 (기본은 명령 출력만)")
    ap.add_argument("action", choices=["lock", "unlock"])
    ap.add_argument("--folder", default=os.path.dirname(os.path.abspath(__file__)))
    ap.add_argument("--apply", action="store_true", help="실제로 적용한다 (관리자 권한)")
    a = ap.parse_args(argv)
    cmds = (lock_commands if a.action == "lock" else unlock_commands)(a.folder)
    for c in cmds:
        print(" ".join(c))
    if not a.apply:
        print("(출력만 했습니다. 적용하려면 --apply)")
        return 0
    ok = run_commands(cmds)
    print("적용했습니다." if ok else "실패했습니다 (관리자 권한인지 확인하세요).")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
