"""STEP 2  guard.py 테스트.

나눠서 확인하려면:  pytest -v test_step2.py -k p02   (조각 번호는 PPT 의 '치고 나서 확인' 과 같다)
모두 확인하려면:    pytest -v test_step2.py
"""


import subprocess
import sys
import time

import psutil
import pytest

import guard
from guard import PROTECTED, find_blacklisted

LONG_COMMAND = (["ping", "-n", "60", "127.0.0.1"] if sys.platform == "win32" else ["sleep", "60"])


def kill(*a, **k):      # 아직 kill 을 치기 전에도 앞 조각을 시험할 수 있게 한 번 감싼다
    return guard.kill(*a, **k)


@pytest.fixture
def victim():
    """일부러 오래 도는 무해한 프로그램 하나를 띄우고, 끝나면 정리한다."""
    proc = subprocess.Popen(LONG_COMMAND, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(0.5)
    yield proc, psutil.Process(proc.pid).name()
    if proc.poll() is None:
        proc.kill()
    proc.wait()


def test_p02_보호_대상은_목록에_있어도_찾지_않는다():
    assert find_blacklisted(list(PROTECTED)) == []


def test_p02_실행중인_프로세스를_찾는다(victim):
    proc, name = victim
    assert proc.pid in [pid for pid, _ in find_blacklisted([name])]


def test_p03_이미_없는_프로세스를_종료해도_오류가_나지_않는다():
    assert kill(99999999) is False


def test_p03_실행중인_프로세스를_종료한다(victim):
    proc, _ = victim
    assert kill(proc.pid) is True
    proc.wait(timeout=5)
    assert proc.poll() is not None
