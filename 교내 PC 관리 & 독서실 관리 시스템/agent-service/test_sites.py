"""사이트 차단(hosts) 테스트.  실행:  pytest -v

실제 hosts 파일은 건드리지 않고 임시 파일로만 검증한다.
"""
from datetime import datetime

import pytest

import sites
from agent import desired_sites
from policy import parse_policy

ORIGINAL = "# my hosts\r\n127.0.0.1 localhost\r\n10.0.0.5 intranet\r\n"


@pytest.fixture
def hosts(tmp_path):
    f = tmp_path / "hosts"
    f.write_bytes(ORIGINAL.encode("utf-8"))
    return f


def read(f):
    return f.read_bytes().decode("utf-8")


def test_도메인_정리():
    got = sites.normalize_domains(["HTTPS://WWW.Example.com/path?x=1", "example.com", "a.b.co.kr:8080"])
    assert got == ["example.com", "a.b.co.kr"]


@pytest.mark.parametrize("bad", ["", "localhost", "a b.com", "evil.com\n127.0.0.1 bank.com", "x.com # c", "-a.com", "a..com"])
def test_이상한_도메인은_버린다(bad):
    assert sites.normalize_domains([bad]) == []


def test_차단_구간을_추가하고_원래_내용은_보존한다(hosts):
    assert sites.sync_hosts(["game.com"], hosts) is True
    text = read(hosts)
    assert text.startswith(ORIGINAL)                        # 기존 줄이 그대로
    assert "0.0.0.0 game.com" in text and "0.0.0.0 www.game.com" in text
    assert "\r\n" in text and "\n" not in text.replace("\r\n", "")  # 줄바꿈 형식 유지


def test_같은_목록을_다시_적용하면_파일을_건드리지_않는다(hosts):
    sites.sync_hosts(["game.com"], hosts)
    assert sites.sync_hosts(["game.com"], hosts) is False


def test_빈_목록이면_구간을_제거하고_원래대로_돌아간다(hosts):
    sites.sync_hosts(["game.com", "bad.net"], hosts)
    assert sites.sync_hosts([], hosts) is True
    assert read(hosts) == ORIGINAL


def test_차단이_없을_때_해제해도_아무것도_안_한다(hosts):
    assert sites.sync_hosts([], hosts) is False
    assert read(hosts) == ORIGINAL


def test_목록이_바뀌면_구간만_갱신한다(hosts):
    sites.sync_hosts(["a.com"], hosts)
    sites.sync_hosts(["b.com"], hosts)
    text = read(hosts)
    assert "b.com" in text and "a.com" not in text
    assert text.count(sites.BEGIN) == 1


def test_학생이_구간을_지우면_다시_채운다(hosts):
    sites.sync_hosts(["game.com"], hosts)
    hosts.write_bytes(ORIGINAL.encode("utf-8"))             # 학생이 직접 지움
    assert sites.sync_hosts(["game.com"], hosts) is True
    assert sites.blocked_now(hosts) == ["game.com"]


def test_구간_뒤에_다른_내용이_있어도_보존한다(hosts):
    sites.sync_hosts(["a.com"], hosts)
    with open(hosts, "ab") as f:
        f.write(b"1.2.3.4 after.example\r\n")
    sites.sync_hosts(["b.com"], hosts)
    assert "1.2.3.4 after.example" in read(hosts)
    sites.sync_hosts([], hosts)
    assert read(hosts) == ORIGINAL + "1.2.3.4 after.example\r\n"


def test_현재_차단_목록을_읽는다(hosts):
    sites.sync_hosts(["a.com", "b.net"], hosts)
    assert sites.blocked_now(hosts) == ["a.com", "b.net"]


def test_통제시간에만_차단한다():
    p = parse_policy({"blocked_sites": ["game.com"], "schedule": [{"days": [0], "start": "09:00", "end": "10:00"}]})
    assert desired_sites(p, datetime(2026, 12, 14, 9, 30)) == ["game.com"]    # 월 09:30
    assert desired_sites(p, datetime(2026, 12, 14, 11, 0)) == []              # 시간대 밖
    assert desired_sites(p, datetime(2026, 12, 14, 11, 0), ignore_schedule=True) == ["game.com"]
