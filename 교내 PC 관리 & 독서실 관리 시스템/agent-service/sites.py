"""사이트 차단: hosts 파일에 표시된 구간(BEGIN~END)을 넣고 빼는 방식.

차단 도메인을 0.0.0.0 으로 연결하면 브라우저 종류와 상관없이 접속이 막힌다.
이 모듈은 hosts 파일 안에서 **자기 구간만** 건드리고, 나머지 내용은 그대로 보존한다.
쓰려면 관리자 권한이 필요하다 (PermissionError 는 호출한 쪽에서 처리).

한계
  - hosts 에는 와일드카드가 없어서 도메인과 www. 만 막는다 (m.example.com 같은 하위 도메인은 목록에 따로 써야 한다).
  - IP 주소로 직접 접속하거나 VPN/프록시를 쓰면 못 막는다.
  - 관리자 권한 학생이 hosts 를 직접 고칠 수 있다. 감시 루프가 매번 확인해서 되돌리지만 자기 보호 단계에서 보강한다.
"""
import os
import re
import subprocess
import sys

BEGIN = "# >>> SchoolAgent block (do not edit) >>>"
END = "# <<< SchoolAgent block <<<"
DEFAULT_HOSTS = (r"C:\Windows\System32\drivers\etc\hosts" if sys.platform == "win32" else "/etc/hosts")

# 도메인 한 개의 허용 형식. 공백/줄바꿈/주석 문자가 섞여 hosts 파일이 망가지는 것을 막는다.
_DOMAIN = re.compile(r"^(?=.{1,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$")


def normalize_domains(sites):
    """입력 목록에서 올바른 도메인만 골라 (소문자, http://, 경로, www. 제거) 중복 없이 돌려준다."""
    out = []
    for s in sites:
        d = re.sub(r"^[a-z]+://", "", str(s).strip().lower()).split("/")[0].split(":")[0]
        if d.startswith("www."):
            d = d[4:]
        if _DOMAIN.match(d) and d not in out:
            out.append(d)
    return out


def _block_text(domains, newline):
    lines = [BEGIN]
    for d in domains:
        lines.append(f"0.0.0.0 {d}")
        lines.append(f"0.0.0.0 www.{d}")
    lines.append(END)
    return newline.join(lines)


def _split(text):
    """(구간 앞, 구간 뒤, 구간이 있었는지) 로 나눈다. 구간이 깨져 있으면(BEGIN 만 있음) 그 뒤를 모두 구간으로 본다."""
    b = text.find(BEGIN)
    if b == -1:
        return text, "", False
    e = text.find(END, b)
    after = text[e + len(END):] if e != -1 else ""
    return text[:b], after, True


def sync_hosts(domains, hosts_path=DEFAULT_HOSTS):
    """hosts 파일의 차단 구간을 domains 와 일치시킨다. domains 가 비면 구간을 제거한다.

    파일을 실제로 바꿨으면 True, 이미 일치해서 안 건드렸으면 False.
    """
    domains = normalize_domains(domains)
    with open(hosts_path, "rb") as f:
        raw = f.read()
    text = raw.decode("utf-8", errors="replace")
    newline = "\r\n" if "\r\n" in text else "\n"
    before, after, had = _split(text)

    if not domains:
        if not had:
            return False
        new = before.rstrip("\r\n") + (newline if before.strip() else "") + after.lstrip("\r\n")
    else:
        head = before.rstrip("\r\n")
        new = (head + newline if head else "") + _block_text(domains, newline) + newline + after.lstrip("\r\n")

    if new == text:
        return False
    with open(hosts_path, "wb") as f:
        f.write(new.encode("utf-8"))
    return True


def blocked_now(hosts_path=DEFAULT_HOSTS):
    """지금 hosts 에 차단 구간으로 들어 있는 도메인 목록 (www. 제외)."""
    with open(hosts_path, encoding="utf-8", errors="replace") as f:
        text = f.read()
    b = text.find(BEGIN)
    if b == -1:
        return []
    e = text.find(END, b)
    body = text[b + len(BEGIN): e if e != -1 else len(text)]
    found = []
    for line in body.splitlines():
        parts = line.split()
        if len(parts) == 2 and parts[0] == "0.0.0.0" and not parts[1].startswith("www."):
            found.append(parts[1])
    return found


def flush_dns():
    """윈도우 DNS 캐시를 비워서 변경이 바로 적용되게 한다 (윈도우가 아니면 아무것도 안 함)."""
    if sys.platform == "win32":
        subprocess.run(["ipconfig", "/flushdns"], capture_output=True, check=False)
