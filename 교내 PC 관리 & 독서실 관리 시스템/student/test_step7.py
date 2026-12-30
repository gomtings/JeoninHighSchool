"""STEP 7  clock_restore.py 테스트.  시스템 시계는 바꾸지 않고, 가짜 setter 로 호출 내용만 확인한다.

나눠서 확인하려면:  pytest -v test_step7.py -k p01   (조각 번호는 PPT 의 '치고 나서 확인' 과 같다)
모두 확인하려면:    pytest -v test_step7.py
"""


from datetime import datetime

import clock_restore
from clock_guard import ClockGuard


def to_systemtime(dt):
    return clock_restore.to_systemtime(dt)


def restore_clock(*a, **k):
    return clock_restore.restore_clock(*a, **k)


def test_p01_SYSTEMTIME_변환():
    st = to_systemtime(datetime(2026, 12, 22, 9, 5, 7, 123000))
    assert (st.wYear, st.wMonth, st.wDay, st.wHour, st.wMinute, st.wSecond, st.wMilliseconds) == (2026, 12, 22, 9, 5, 7, 123)


class FakeTime:
    def __init__(self):
        self.wall, self.mono = 1_800_000_000.0, 1000.0


def test_p05_조작_후_복구하면_신뢰_시각으로_설정한다(tmp_path):
    t = FakeTime()
    g = ClockGuard(tmp_path / "c.json", key=b"k", tolerance=5.0, wall=lambda: t.wall, mono=lambda: t.mono)
    expected = g.trusted_now()
    t.wall += 3600
    assert g.check() is True
    set_to = []
    assert restore_clock(g, setter=lambda dt: set_to.append(dt) or True) is True
    assert set_to == [expected]                    # 조작된 시계가 아니라 신뢰 시각으로 되돌림


def test_p05_복구_실패는_False(tmp_path):
    t = FakeTime()
    g = ClockGuard(tmp_path / "c.json", key=b"k", wall=lambda: t.wall, mono=lambda: t.mono)
    assert restore_clock(g, setter=lambda dt: False) is False
