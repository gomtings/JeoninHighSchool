"""노트북 통제 에이전트 (1단계: 일반 콘솔 프로세스).

동작: 정책을 읽고 -> 신뢰 시각으로 통제 시간대인지 판정 -> 통제 중이면 차단 프로세스를 찾아 (옵션) 종료한다.
기본은 '찾기만' 한다. 실제 종료는 --kill 을 줄 때만 한다.

실행 예:
    python agent.py --policy policy.sample.json --once                    # 한 번만 검사 (목록만 출력)
    python agent.py --policy policy.sample.json --kill --interval 2       # 2초마다 검사하며 종료
    python agent.py --policy policy.json --server http://192.168.0.10:8000/policy --kill
    python agent.py --policy policy.sample.json --once --ignore-schedule  # 시간대와 무관하게 검사 (테스트용)
    python agent.py --policy policy.sample.json --kill --block-sites      # 사이트 차단 (hosts 수정, 관리자 권한 필요)
    python agent.py --policy policy.sample.json --restore-clock           # 시계 조작 시 되돌림 (관리자 권한 필요)
    python watchdog.py --policy policy.sample.json --kill --protect       # 자기 보호: 감시자가 에이전트를 지키며 실행
"""
import argparse
import os
import sys
import time
from datetime import datetime

from clock_guard import ClockGuard
import release
import selfprotect
import sites
from clock_restore import restore_clock
from guard import PROTECTED, find_blacklisted, kill
from policy import fetch_policy, load_policy


def log(msg):
    print(f"[{datetime.now():%Y-%m-%d %H:%M:%S}] {msg}", flush=True)


def run_once(policy, now, do_kill, ignore_schedule=False):
    """한 번 검사한다. 처리한 [(pid, 이름, 결과)] 를 돌려준다. 통제 시간대가 아니면 아무것도 하지 않는다."""
    if not ignore_schedule and not policy.is_restricted(now):
        return []
    results = []
    for pid, name in find_blacklisted(policy.blacklist_processes):
        if do_kill:
            results.append((pid, name, "종료 성공" if kill(pid) else "종료 실패"))
        else:
            results.append((pid, name, "발견 (종료하려면 --kill)"))
    return results


def desired_sites(policy, now, ignore_schedule=False):
    """지금 hosts 로 막아야 할 도메인 목록. 통제 시간대가 아니면 빈 목록(= 차단 해제)."""
    if ignore_schedule or policy.is_restricted(now):
        return sites.normalize_domains(policy.blocked_sites)
    return []


def apply_sites(domains, hosts_path):
    """hosts 를 domains 와 일치시킨다. 바꿨으면 DNS 캐시를 비우고 True. 권한이 없으면 안내하고 False."""
    try:
        changed = sites.sync_hosts(domains, hosts_path)
    except PermissionError:
        log("hosts 파일을 수정할 권한이 없습니다. 관리자 권한으로 실행하세요.")
        return False
    if changed:
        sites.flush_dns()
        log(f"사이트 차단 {'적용: ' + ', '.join(domains) if domains else '해제'}")
    return changed


def main():
    ap = argparse.ArgumentParser(description="교내 노트북 통제 에이전트")
    ap.add_argument("--policy", required=True, help="정책 JSON 경로 (--server 와 쓰면 캐시 파일 경로)")
    ap.add_argument("--server", help="정책을 내려받을 URL (실패하면 --policy 파일 사용)")
    ap.add_argument("--kill", action="store_true", help="차단 프로세스를 종료한다 (없으면 목록만 출력)")
    ap.add_argument("--interval", type=float, default=2.0, help="검사 간격(초), 기본 2")
    ap.add_argument("--once", action="store_true", help="한 번만 검사하고 끝낸다")
    ap.add_argument("--ignore-schedule", action="store_true", help="스케줄을 무시하고 항상 통제 (테스트용)")
    ap.add_argument("--block-sites", action="store_true", help="통제 시간대에 hosts 파일로 사이트를 차단한다 (관리자 권한)")
    ap.add_argument("--hosts-file", default=sites.DEFAULT_HOSTS, help="hosts 파일 경로 (테스트용으로 바꿀 수 있음)")
    ap.add_argument("--clock-state", default="clock_state.json", help="시계 방어 상태 파일")
    ap.add_argument("--restore-clock", action="store_true", help="시계 조작이 감지되면 윈도우 시계를 신뢰 시각으로 되돌린다 (관리자 권한)")
    selfprotect.add_protect_args(ap)
    ap.add_argument("--refresh", type=float, default=60.0, help="서버에서 정책을 다시 받는 간격(초)")
    args = ap.parse_args()

    load = (lambda: fetch_policy(args.server, args.policy)) if args.server else (lambda: load_policy(args.policy))
    policy = load()
    clock = ClockGuard(args.clock_state)
    ignored = [n for n in policy.blacklist_processes if n.lower() in PROTECTED]
    if ignored:
        log(f"보호 대상이라 무시함: {', '.join(ignored)}")
    log(f"시작: 차단 {len(policy.blacklist_processes)}개, 시간대 {len(policy.windows)}개, "
        f"모드={'종료' if args.kill else '찾기만'}, 사이트 차단={'켬' if args.block_sites else '끔'}")

    def stop_ok():
        return release.stop_authorized(args.release_config, args.stop_token)

    if args.protect:
        selfprotect.write_pid(args.agent_pid)
        log("자기 보호 켬: 감시자와 서로 감시합니다 (교사 정지 허가가 있어야 정상 종료)")

    try:
        last_refresh = last_save = time.monotonic()
        last_restore = -1e9
        announced = False
        while True:
            if args.protect and not args.once:
                if stop_ok():
                    log("교사의 정지 허가를 확인했습니다. 종료합니다.")
                    break
                if selfprotect.ensure_peer(args.supervisor_pid, lambda: selfprotect.spawn_detached(
                        [sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "watchdog.py"),
                         *sys.argv[1:]]), stop_ok):
                    log("감시자가 꺼져 있어 다시 실행했습니다")
            if clock.check():
                if not announced:
                    log(f"경고: {clock.reason} -> 신뢰 시각으로 판정합니다")
                    announced = True  # 같은 경고를 반복 출력하지 않는다
                if args.restore_clock and time.monotonic() - last_restore >= 10:  # 10초에 한 번만 시도
                    last_restore = time.monotonic()
                    log("윈도우 시계를 신뢰 시각으로 되돌렸습니다" if restore_clock(clock)
                        else "시계 복구 실패 (관리자 권한이 필요합니다)")
            now_t = clock.trusted_now()
            for pid, name, result in run_once(policy, now_t, args.kill, args.ignore_schedule):
                log(f"{name} (pid {pid}): {result}")
            if args.block_sites:
                apply_sites(desired_sites(policy, now_t, args.ignore_schedule), args.hosts_file)
            if args.once:
                break
            time.sleep(args.interval)
            now = time.monotonic()
            if now - last_save >= 30:
                clock.save()
                last_save = now
            if args.server and now - last_refresh >= args.refresh:
                policy, last_refresh = load(), now
    finally:
        if args.block_sites:  # 어떤 이유로 끝나든 (Ctrl+C 포함) 차단을 풀어 둔다
            apply_sites([], args.hosts_file)


if __name__ == "__main__":
    main()
