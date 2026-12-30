"""차단 프로세스 찾기/종료. examples/process_guard.py 를 에이전트용으로 옮긴 것.

**테스트 PC에서만 사용한다.** 시스템 프로세스와 파이썬/셸은 이름으로 보호되어 차단 목록에 있어도 건드리지 않는다.
"""
import os

import psutil

PROTECTED = {
    "system", "system idle process", "registry", "smss.exe", "csrss.exe", "wininit.exe", "winlogon.exe",
    "services.exe", "lsass.exe", "svchost.exe", "explorer.exe", "dwm.exe", "conhost.exe",
    "cmd.exe", "powershell.exe", "python.exe", "pythonw.exe", "py.exe",
}


def find_blacklisted(blacklist):
    """실행 중인 프로세스 중 차단 목록에 있는 것을 [(pid, 이름), ...] 로 돌려준다 (대소문자 무시, 자기 자신 제외)."""
    names = {n.strip().lower() for n in blacklist if n.strip()} - PROTECTED
    found = []
    for p in psutil.process_iter(["pid", "name"]):
        name = p.info["name"] or ""
        if name.lower() in names and p.info["pid"] != os.getpid():
            found.append((p.info["pid"], name))
    return found


def kill(pid, timeout=3.0):
    """정상 종료를 먼저 요청하고, 안 되면 강제 종료한다. 이미 없거나 권한이 없으면 False."""
    try:
        proc = psutil.Process(pid)
        proc.terminate()
        try:
            proc.wait(timeout)
        except psutil.TimeoutExpired:
            proc.kill()
        return True
    except (psutil.NoSuchProcess, psutil.AccessDenied):
        return False
