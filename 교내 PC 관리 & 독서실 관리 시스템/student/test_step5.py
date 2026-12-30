"""STEP 5  release.py 테스트.

나눠서 확인하려면:  pytest -v test_step5.py -k p02   (조각 번호는 PPT 의 '치고 나서 확인' 과 같다)
모두 확인하려면:    pytest -v test_step5.py
"""


import json

import pytest

import release


@pytest.fixture
def cfg(tmp_path):
    p = tmp_path / "release.json"
    release.set_password(p, "teacher-pw")
    return p


def test_p02_비밀번호는_평문으로_저장되지_않는다(cfg):
    assert "teacher-pw" not in cfg.read_text(encoding="utf-8")


def test_p02_짧은_비밀번호는_거부한다(tmp_path):
    with pytest.raises(ValueError):
        release.set_password(tmp_path / "r.json", "abc")


def test_p03_비밀번호_검증(cfg):
    assert release.verify_password(cfg, "teacher-pw")
    assert not release.verify_password(cfg, "wrong")


def test_p03_비밀번호_변경에는_현재_비밀번호가_필요하다(cfg):
    with pytest.raises(PermissionError):
        release.set_password(cfg, "new-password", current="wrong")
    release.set_password(cfg, "new-password", current="teacher-pw")
    assert release.verify_password(cfg, "new-password")


def test_p04_발급하면_토큰_파일에_만료와_서명이_있다(cfg, tmp_path):
    tok = tmp_path / "stop.token"
    expires = release.issue_stop_token(cfg, tok, "teacher-pw", 10, now=1000.0)
    data = json.loads(tok.read_text(encoding="utf-8"))
    assert expires == 1000.0 + 600 and data["expires"] == expires and len(data["sig"]) == 64


def test_p04_틀린_비밀번호로는_발급할_수_없다(cfg, tmp_path):
    tok = tmp_path / "stop.token"
    with pytest.raises(PermissionError):
        release.issue_stop_token(cfg, tok, "wrong", 10)
    assert not tok.exists()


def test_p04_허가_시간은_24시간까지(cfg, tmp_path):
    with pytest.raises(ValueError):
        release.issue_stop_token(cfg, tmp_path / "t", "teacher-pw", 24 * 60 + 1)


def test_p05_정지_허가를_발급하면_유효하다(cfg, tmp_path):
    tok = tmp_path / "stop.token"
    release.issue_stop_token(cfg, tok, "teacher-pw", 10, now=1000.0)
    assert release.stop_authorized(cfg, tok, now=1000.0 + 599)
    assert not release.stop_authorized(cfg, tok, now=1000.0 + 601)   # 만료


def test_p05_토큰의_만료시각을_고치면_무효다(cfg, tmp_path):
    tok = tmp_path / "stop.token"
    release.issue_stop_token(cfg, tok, "teacher-pw", 1, now=1000.0)
    d = json.loads(tok.read_text(encoding="utf-8"))
    d["expires"] = 9e12                                               # 학생이 만료를 늘림
    tok.write_text(json.dumps(d), encoding="utf-8")
    assert not release.stop_authorized(cfg, tok, now=2000.0)


def test_p05_설정이나_토큰이_없거나_깨지면_허가되지_않는다(cfg, tmp_path):
    assert not release.stop_authorized(cfg, tmp_path / "none.token")
    bad = tmp_path / "bad.token"
    bad.write_text("garbage", encoding="utf-8")
    assert not release.stop_authorized(cfg, bad)
    assert not release.stop_authorized(tmp_path / "none.json", bad)


def test_p08_clear_는_토큰을_지운다(cfg, tmp_path):
    tok = tmp_path / "stop.token"
    release.issue_stop_token(cfg, tok, "teacher-pw", 10)
    assert tok.exists()
    assert release.main(["clear", "--config", str(cfg), "--token", str(tok)]) == 0
    assert not tok.exists()
