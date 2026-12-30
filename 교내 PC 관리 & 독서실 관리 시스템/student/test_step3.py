"""STEP 3  clock_guard.py 테스트.

나눠서 확인하려면:  pytest -v test_step3.py -k p03   (조각 번호는 PPT 의 '치고 나서 확인' 과 같다)
모두 확인하려면:    pytest -v test_step3.py
"""


import json
from datetime import datetime

from clock_guard import ClockGuard

SAMPLE = {"schedule": [{"days": [0, 1, 2, 3, 4], "start": "09:00", "end": "15:30"}]}


class Stub(ClockGuard):
    """_load 와 _flag 를 아직 치지 않았어도 앞 조각을 시험할 수 있게, 임시로 채워 둔 클래스."""
    def _load(self):
        return None

    def _flag(self, reason):
        self.tampered, self.reason = True, reason


class FakeTime:
    """가짜 시계: wall 은 윈도우 시계, mono 는 단조 시계.  시스템 시계는 건드리지 않는다."""
    def __init__(self, wall=1_800_000_000.0, mono=1000.0):
        self.wall, self.mono = wall, mono

    def tick(self, sec):  # 정상적으로 시간이 흐름
        self.wall += sec
        self.mono += sec


def make_guard(tmp_path, t, cls=ClockGuard):
    return cls(tmp_path / "clock.json", key=b"k", tolerance=5.0, wall=lambda: t.wall, mono=lambda: t.mono)


def test_p03_신뢰_시각은_단조_시계를_따라_흐른다(tmp_path):
    t = FakeTime()
    g = make_guard(tmp_path, t, Stub)
    start = g.trusted_now()
    t.tick(60)
    assert (g.trusted_now() - start).total_seconds() == 60


def test_p03_윈도우_시계를_바꿔도_신뢰_시각은_그대로다(tmp_path):
    t = FakeTime()
    g = make_guard(tmp_path, t, Stub)
    before = g.trusted_now()
    t.wall += 3600
    assert g.trusted_now() == before


def test_p04_정상적으로_흐르면_조작이_아니다(tmp_path):
    t = FakeTime()
    g = make_guard(tmp_path, t, Stub)
    t.tick(600)
    assert g.check() is False and not g.tampered


def test_p04_시계를_앞으로_돌리면_감지하고_신뢰시각은_그대로다(tmp_path):
    t = FakeTime()
    g = make_guard(tmp_path, t, Stub)
    before = g.trusted_now()
    t.wall += 3600                      # 학생이 시계를 1시간 앞으로
    assert g.check() is True and g.tampered
    assert g.trusted_now() == before    # 단조 시계는 안 변했으므로 신뢰 시각도 그대로


def test_p04_시계를_과거로_돌려도_감지한다(tmp_path):
    t = FakeTime()
    g = make_guard(tmp_path, t, Stub)
    t.wall -= 7200
    assert g.check() is True


def test_p05_저장하면_서명이_붙은_파일이_생긴다(tmp_path):
    t = FakeTime()
    g = make_guard(tmp_path, t, Stub)
    g.save()
    data = json.loads((tmp_path / "clock.json").read_text(encoding="utf-8"))
    assert "payload" in data and len(data["sig"]) == 64


def test_p05_표시하면_이유가_남는다(tmp_path):
    g = make_guard(tmp_path, FakeTime(), Stub)
    g._flag("이유")
    assert g.tampered and g.reason == "이유"


def test_p06_조작해서_수업시간_밖으로_옮겨도_통제는_유지된다(tmp_path):
    from policy import parse_policy     # STEP 1 에서 완성한 policy.py 가 필요하다
    p = parse_policy(SAMPLE)
    t = FakeTime(wall=datetime(2026, 12, 14, 10, 0).timestamp())   # 월요일 10:00 (통제 중)
    g = make_guard(tmp_path, t)
    t.wall = datetime(2026, 12, 14, 20, 0).timestamp()             # 시계를 20:00 으로 조작
    g.check()
    assert not p.is_restricted(datetime.fromtimestamp(t.wall))     # 조작된 시계로는 속는다
    assert p.is_restricted(g.trusted_now())                        # 신뢰 시각으로는 여전히 통제 중


def test_p06_재부팅후_시계를_과거로_돌리면_감지한다(tmp_path):
    t = FakeTime()
    g1 = make_guard(tmp_path, t)
    t.tick(1000)
    g1.save()
    saved = g1.trusted_now()
    t2 = FakeTime(wall=t.wall - 86400, mono=5.0)    # 재부팅(단조 시계 리셋) + 시계를 하루 전으로
    g2 = make_guard(tmp_path, t2)
    assert g2.tampered
    assert g2.trusted_now() >= saved                # 저장된 시각보다 과거로 가지 않는다


def test_p06_재부팅후_정상이면_조작이_아니다(tmp_path):
    t = FakeTime()
    g1 = make_guard(tmp_path, t)
    t.tick(1000)
    g1.save()
    t2 = FakeTime(wall=t.wall + 300, mono=5.0)      # 5분 뒤 정상 부팅
    assert not make_guard(tmp_path, t2).tampered


def test_p06_저장_파일을_고치면_감지한다(tmp_path):
    t = FakeTime()
    g = make_guard(tmp_path, t)
    g.save()
    f = tmp_path / "clock.json"
    data = json.loads(f.read_text(encoding="utf-8"))
    data["payload"] = json.dumps({"t": 1.0})        # 값만 바꾸고 서명은 그대로
    f.write_text(json.dumps(data), encoding="utf-8")
    assert make_guard(tmp_path, t).tampered


def test_p06_저장_파일이_깨져도_죽지_않는다(tmp_path):
    (tmp_path / "clock.json").write_text("not json", encoding="utf-8")
    assert make_guard(tmp_path, FakeTime()).tampered
