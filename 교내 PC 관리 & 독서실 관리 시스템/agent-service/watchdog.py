"""감시자: 에이전트를 자식으로 실행하고, 죽으면 다시 띄운다. 교사의 정지 허가(release.py stop)가 있으면 함께 끝난다.

옵션은 agent.py 와 같다. 받은 옵션을 그대로 agent.py 에 넘기고, 자기 보호 옵션(--protect 등)은 자동으로 켠다.

    python watchdog.py --policy policy.sample.json --kill --block-sites
"""
import argparse
import os
import sys

import release
import selfprotect


def main(argv=None):
    argv = sys.argv[1:] if argv is None else argv
    ap = argparse.ArgumentParser(add_help=False)
    selfprotect.add_protect_args(ap)
    opts, _ = ap.parse_known_args(argv)
    agent = os.path.join(os.path.dirname(os.path.abspath(__file__)), "agent.py")
    cmd = [sys.executable, agent, *argv] + ([] if opts.protect else ["--protect"])
    sup = selfprotect.Supervisor(
        cmd,
        stop_check=lambda: release.stop_authorized(opts.release_config, opts.stop_token),
        pid_file=opts.supervisor_pid,
        log=lambda m: print(m, flush=True),
    )
    print("감시자 시작", flush=True)
    sup.run()
    print("정지 허가에 따라 감시자를 종료합니다", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
