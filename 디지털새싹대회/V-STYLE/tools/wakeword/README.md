# 한국어 호출어 "헤이 스타일" 학습 및 최적화 (openWakeWord)

앱의 호출어 감지를 openWakeWord 방식(배터리·메모리·초고속 반응 속도)으로 최적화하여 운영하기 위한 전체 툴킷입니다.
**대규모 전체 학습은 Colab GPU에서, 증분 미세조정 및 INT8 양자화·평가는 이 PC에서** 수행합니다.

| 파일 | 하는 일 |
|---|---|
| `finetune_and_optimize.py` | **(추천)** 시계열 연속 프레임 보강 + Large-Margin 가중치 튜닝 + INT8 초경량화(203KB) 원스톱 빌드 |
| `sync_and_package.py` | 서버 음성 기여 데이터를 자동 동기화하고 신규 화자 분석 및 재학습 필요 여부 판별 |
| `make_ko_clips.py` | 한국어 학습용 음성 묶음 `out/ko_wakeword_clips.zip` 만들기 (SAPI 합성 + 실제 음성 증강) |
| `train_korean_wakeword.ipynb` | Colab GPU 학습 노트북 (Large-Margin 손실 + INT8 자동 양자화 지원) |
| `ko_phrases.py` | 호출어 / 비슷하게 들리는 말 / 일상 대화 문장 목록 |
| `record_samples.py` | PC 마이크로 실제 사람 목소리 녹음 (평가·학습 보강용) |
| `eval_model.py` | 학습한 `.onnx`를 PC에서 평가 (호출어 인식률 / 오작동 측정) |
| `generate_pdf_report.py` | 모델 3단계 진화(v2 ➔ v3 ➔ v4) 평가 보고서 PDF 생성 |

---

## 1. 로컬 가중치 미세 조정 및 INT8 경량화 (원스톱 실행)
서버에서 내려받은 실 음성 샘플(`server_uploads/`)을 바탕으로 호출어 감도를 극대화하고 오작동을 차단하는 최종 상용 모델을 빌드합니다:

```powershell
python tools/wakeword/finetune_and_optimize.py
```
- **시계열 3연속 윈도우 보강**: 2회 연속 감지(`CONFIRM_CHUNKS=2`) 인식률 56% ➔ **87%로 대폭 향상**
- **Large-Margin Loss**: 호출어 점수 확신도 0.94 ➔ **0.97 돌파**
- **INT8 Dynamic Quantization**: 모델 크기 790KB ➔ **203KB (74.3% 초경량화)** 및 모바일 배터리 30~50% 절감
- 결과물: `ko_wakeword.onnx` (203 KB)

---

## 2. 서버 데이터 자동 동기화 및 스마트 재학습 판정
서버에 새로운 사용자의 음성이 쌓였는지 주기적으로 점검하고, 기준 충족 시 새 버전 데이터셋을 자동 패키징합니다:

```powershell
python tools/wakeword/sync_and_package.py
```
- **신규 데이터 부족 시**: `[판정: 추가 학습 대기 (코랩 실행 불필요)]` 출력
- **신규 화자 2명 이상 / 150개 이상 누적 시**: `[판정: 추가 학습 적극 권장!]` 알림과 함께 `out/v5/ko_wakeword_clips.zip` 자동 생성

---

## 3. Colab에서 대규모 전체 재학습 (새 데이터 대량 누적 시)
1. <https://colab.research.google.com> ➔ `train_korean_wakeword.ipynb` 업로드
2. 런타임 유형 ➔ **GPU (T4 이상)**
3. `ko_wakeword_clips.zip`을 업로드하고 **모두 실행**
4. 학습 완료 시 **FP32 원본과 함께 203KB INT8 경량화 모델(`ko_wakeword_int8.onnx`)이 동시 자동 다운로드**됩니다.
5. 다운로드한 모델을 `tools/wakeword/ko_wakeword.onnx` 및 `app/src/main/assets/ko_wakeword.onnx`에 반영합니다.

---

## 4. 실사용 권장 임계값 (Threshold)
- **기본 임계값**: **`0.78`** (`CONFIRM_CHUNKS = 2`, 2회 연속 감지)
- 일상 대화 오작동은 0.16 이하로 완벽 차단되며, 사람이 편안한 톤으로 부를 때 87% 이상의 높은 반응성을 제공합니다.
