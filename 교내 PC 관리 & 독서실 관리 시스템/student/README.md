# 학생용 실습 폴더

- **STEP 1** 은 **빈칸 채우기**: `policy.py` 의 `TODO` 를 직접 채웁니다.
- **STEP 2~7** 은 **따라 치기**: 슬라이드의 코드를 조각 단위로 새 파일에 치고, 조각마다 `pytest` 로 확인합니다.
설명 슬라이드는 `docs/03_학습자료_단계별.pptx` 입니다.

## 공부하는 순서

1. 슬라이드에서 해당 STEP의 코드를 **읽는다**
2. 이 폴더의 파일에서 `TODO 1`부터 **채운다**
3. `pytest` 로 **확인한다** (한 칸 채울 때마다)
4. 다 채우면 `agent-service/` 의 **완성본과 비교한다**

## 환경 준비

```
cd student
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements.txt
```

## STEP 1: 정책과 시간대 (`policy.py`)

```
pytest -v test_step1_policy.py              # 처음에는 거의 다 실패합니다 (정상!)
pytest -v test_step1_policy.py -k todo1     # TODO 1 만 확인
pytest -v test_step1_policy.py              # 다 채운 뒤: 20 passed 가 목표
```

| TODO | 채울 곳 | 확인 |
|---|---|---|
| 1 | `Window.contains` | `-k todo1` |
| 2 | `Policy.is_restricted` | `-k todo2` |
| 3 | `_parse_time` | `-k todo3` |
| 4 | `parse_policy` 의 days 검사 | `-k todo4` |
| 5 | `parse_policy` 의 start/end 검사 | `-k todo5` |
| 6 | `parse_policy` 의 이름 정리 | `-k todo6` |
| 7 | `load_policy` | `-k todo7` |

번호 순서대로 채워야 합니다 (2번은 1번을, 5번은 3번을 사용합니다). `fetch_policy` 는 완성되어 있으니 읽어 보기만 하세요.

## STEP 2~7: 따라 치기

슬라이드(`docs/03_학습자료_단계별.pptx`)의 **'따라 치기' 슬라이드**를 순서대로 보면서, 이 폴더에 **새 파일**을 만들어 코드를 칩니다.
조각 하나를 치고 나면 슬라이드 오른쪽 아래의 **'치고 나서 확인'** 명령을 실행합니다.

| STEP | 새로 만들 파일 | 테스트 파일 | 조각 확인 | 끝났을 때 |
|---|---|---|---|---|
| 2 | `guard.py` | `test_step2.py` | `-k p02` | `pytest -v test_step2.py` → 4 passed |
| 3 | `clock_guard.py` | `test_step3.py` | `-k p03` ~ `p05` | 12 passed |
| 4 | `sites.py` | `test_step4.py` | `-k p02` ~ `p07` | 20 passed |
| 5 | `release.py` | `test_step5.py` | `-k p02` ~ `p05` | 11 passed |
| 6 | `selfprotect.py`, `watchdog.py` | `test_step6.py` | `-k p02` ~ `p09`, `-k w02` | 16 passed |
| 7 | `clock_restore.py` | `test_step7.py` | `-k p01` | 3 passed |

```
pytest -v test_step2.py -k p02     # 2번 조각만 확인
pytest -v test_step2.py            # 파일 전체 확인
```

**치는 규칙**

- 슬라이드의 코드를 그대로 칩니다. 들여쓰기는 스페이스 4칸입니다.
- `#` 주석과 `"""` 설명 글은 슬라이드에서 뺐습니다. 칠 필요가 없습니다.
- 빈 줄이 몇 줄이든 동작에는 상관없습니다.
- 한 조각을 치고 **바로 확인**합니다. 한꺼번에 치고 확인하면 어디가 틀렸는지 찾기 어렵습니다.
- 확인 명령이 `python -c "import ..."` 이면, **아무 출력이 없는 것**이 성공입니다 (문법 오류만 검사).
- 앞 STEP 에서 만든 파일이 같은 폴더에 있어야 합니다. STEP 3 의 테스트 1개는 STEP 1 의 `policy.py`(완성)가, STEP 6 은 STEP 5 의 `release.py` 가 필요합니다.

**`agent.py` 는 치지 않습니다.** 모든 모듈을 이어 붙이는 연결 파일이라서, 실습(에이전트 실행)은 `agent-service/` 의 완성본으로 합니다.
나중에 이 폴더에서도 실행해 보고 싶다면 `agent-service/agent.py` 를 이 폴더로 복사하면 됩니다. (STEP 7 까지 모두 쳤을 때만 동작합니다.)

## 막혔을 때

1. 테스트 실패 메시지(`assert ...`, `Error`)와 **줄 번호를 읽는다**
2. 슬라이드의 코드와 **한 글자씩 비교한다** (쉼표, 따옴표, 괄호, 들여쓰기)
3. 해당 조각만 다시 확인한다 (`-k pNN`)
4. 그래도 안 되면 `agent-service/` 의 완성본과 비교한다
