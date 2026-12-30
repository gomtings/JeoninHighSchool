# agent-service (1단계: 파이썬 노트북 통제 에이전트)

학생 노트북에서 도는 `SchoolService`의 **파이썬 프로토타입**입니다. 일반 콘솔 프로세스로 동작하며, Windows 서비스 등록과 자기 보호(삭제/강제 종료 방지)는 포함하지 않습니다. **테스트 PC에서만** 실행하세요.

## 하는 일

1. 정책(JSON)을 읽는다. 서버 주소를 주면 내려받아 캐시하고, 서버에 못 닿으면 캐시를 쓴다.
2. 시계 조작에 속지 않는 **신뢰 시각**으로 지금이 통제 시간대인지 판정한다.
3. 통제 중이면 차단 목록 프로세스를 찾아, `--kill`일 때만 종료한다.
4. `--block-sites`일 때, 통제 시간대에만 `blocked_sites`를 hosts 파일로 차단한다 (시간대가 끝나거나 에이전트가 종료되면 해제).
5. `--restore-clock`일 때, 시계 조작이 감지되면 윈도우 시계를 신뢰 시각으로 되돌린다.
6. `watchdog.py`로 실행하면 **자기 보호**가 켜진다: 감시자와 에이전트가 서로를 감시해 한쪽이 강제 종료되면 되살리고, 교사 정지 허가가 있어야만 둘 다 정상 종료한다.

## 파일

| 파일 | 내용 |
|---|---|
| `agent.py` | 실행 진입점, 감시 루프 |
| `policy.py` | 정책 형식, 스케줄 판정, 서버 수신 + 캐시 |
| `clock_guard.py` | 시계 조작 감지, 신뢰 시각 계산, 서명된 마지막 시각 저장 |
| `sites.py` | 사이트 차단: hosts 파일의 표시된 구간만 넣고 빼기, 도메인 검증 |
| `watchdog.py` | 감시자. 에이전트를 자식으로 실행하고 죽으면 재실행 |
| `selfprotect.py` | 상호 감시(pid 확인, 재실행), 설치 폴더 잠금/해제 명령 |
| `release.py` | 교사 해제 절차: 비밀번호 등록, 정지 허가 토큰 발급/취소 |
| `clock_restore.py` | 윈도우 시계를 신뢰 시각으로 되돌림 (SetLocalTime) |
| `guard.py` | 차단 프로세스 찾기/종료 (`examples/process_guard.py`와 같은 로직) |
| `policy.sample.json` | 정책 예시 (평일 09:00~15:30, 19:00~22:00) |
| `test_agent.py` | 테스트 24개 (가짜 시계를 주입해서 조작 상황을 재현) |
| `test_sites.py` | 사이트 차단 테스트 17개 (임시 hosts 파일 사용) |
| `test_protect.py` | 자기 보호/교사 해제/시계 복구 테스트 26개 (가짜 함수 주입, 실제 시계/ACL 미변경) |

## 실행

```
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements.txt
pytest -v

python agent.py --policy policy.sample.json --once --ignore-schedule   # 찾기만 (안전)
python agent.py --policy policy.sample.json --kill --interval 2        # 통제 시간대에 실제 종료

# 사이트 차단: 실제 hosts 를 쓰므로 관리자 권한 PowerShell 이 필요하다
python agent.py --policy policy.sample.json --block-sites --ignore-schedule
# 먼저 임시 파일로 연습하려면
python agent.py --policy policy.sample.json --once --ignore-schedule --block-sites --hosts-file test_hosts.txt
```

### 자기 보호 / 교사 해제 / 시계 복구

```
python release.py set-password                      # 1) 먼저 교사 비밀번호 등록 (해제 수단부터 만든다)
python watchdog.py --policy policy.sample.json --kill --block-sites --restore-clock   # 2) 자기 보호로 실행 (관리자 권한)
python release.py stop --minutes 10                 # 교사가 정지 허가 -> 에이전트와 감시자가 정상 종료하고 차단도 해제
python release.py clear                             # 발급한 허가 취소

python selfprotect.py lock                          # 설치 폴더 잠금 명령 '출력만' (적용: --apply)
python selfprotect.py unlock --apply                # 잠금 해제 (관리자 권한)
```

**비밀번호를 등록하지 않으면 정지 허가를 낼 방법이 없으니** `watchdog.py`를 켜기 전에 반드시 `set-password`를 먼저 하세요. 폴더 잠금은 `--apply` 전에 출력된 명령을 확인하고, 테스트 PC에서 해제까지 먼저 해 보세요.

기본은 **찾기만** 합니다. 먼저 `notepad.exe` 같은 무해한 프로그램으로 시험하세요.

## 정책 형식

```json
{
  "blacklist_processes": ["notepad.exe"],
  "blocked_sites": ["example-game.com"],
  "schedule": [{"days": [0, 1, 2, 3, 4], "start": "09:00", "end": "15:30"}]
}
```

`days`는 0=월 ~ 6=일, 시간대는 `start <= 시각 < end`입니다. `schedule`이 비어 있으면 통제하지 않습니다.

## 아직 안 된 것 / 한계

- **경고 팝업**: 차단 시 콘솔 로그만 남깁니다 (Portal GUI와 함께 구현).
- **사이트 차단 한계**: hosts에는 와일드카드가 없어 도메인과 `www.`만 막습니다 (`m.example.com` 등은 목록에 따로 적어야 함). IP 직접 접속, VPN, 프록시는 못 막습니다. 관리자 권한 학생이 hosts를 고치면 최대 `--interval`초 안에 다시 채우지만, 근본 방어는 자기 보호 단계에서 합니다. 에이전트를 강제 종료하면 차단이 그대로 남을 수 있으니 테스트 PC에서는 hosts의 `SchoolAgent block` 구간을 직접 지울 수 있어야 합니다.
- **시계 복구 위험**: 신뢰 시각은 단조 시계 기준이라, 절전/최대 절전 중 단조 시계가 멈추는 환경이면 깨어난 직후를 조작으로 오판해 시계를 **과거로** 돌릴 수 있습니다. 학생 노트북에 켜기 전에 절전 테스트를 꼭 하세요 (그래서 `--restore-clock`은 켜야만 동작합니다). 관리자 권한이 없으면 복구에 실패하고 로그만 남깁니다.
- **자기 보호 한계**: 감시자와 에이전트를 동시에 종료하거나 '프로세스 트리 종료'를 하면 되살아나지 못합니다. 콘솔에서 Ctrl+C로도 끌 수 있습니다. 진짜 방어는 Windows 서비스(SYSTEM + 복구 옵션)로 옮길 때 가능합니다. 정지 허가 토큰은 해시 파일을 읽을 수 있는 관리자 권한 학생이 위조할 수 있어 서비스 단계에서 ACL로 보강해야 합니다.
- **폴더 잠금**: 잠그면 에이전트가 그 폴더에 파일을 쓸 수 없습니다. 상태/캐시 파일(`--clock-state`, `--policy` 캐시 등)은 다른 폴더에 두거나 SYSTEM으로 실행해야 합니다. 프로그램 목록 숨김(SystemComponent)과 서비스 중지 버튼 비활성화는 서비스/설치 단계에서 다룹니다.
- **서명 키**: 기본값이 코드에 있습니다. 환경변수 `SCHOOL_CLOCK_KEY`로 바꿀 수 있지만, 관리자 권한 학생이 읽을 수 있어 자기 보호 단계에서 보강이 필요합니다.
- **절전/최대 절전**: 파이썬의 `time.monotonic()`이 절전 중에 멈추면 신뢰 시각이 실제보다 늦어집니다. 실제 노트북에서 확인이 필요합니다 (`docs/01_확인필요사항.md`의 TickCount64 항목).
- **서버 없음**: `--server`는 정책 JSON을 돌려주는 URL이면 되지만, 서버 쪽은 아직 없습니다.
- 이름으로만 차단하므로 학생이 `notepad.exe`를 다른 이름으로 복사해 실행하면 막지 못합니다.
