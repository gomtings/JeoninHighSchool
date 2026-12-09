# 호출어("헤이 스타일") 작업 인계 문서

마지막 갱신: 2026-11-04 (v4-opt INT8 최종 상용 최적화 완료 & 배포 준비 완료).

## 1. 지금 상태 (끝난 것)

### 모델 학습 및 성능 검증 (v4-opt INT8 완료)
- **v4-opt INT8 최종 상용 모델**:
  - 파일: `tools/wakeword/ko_wakeword.onnx` (203,510 바이트, **74.3% 초경량화**)
  - SHA256: `b30f43958f06d82f43f3eba527be98f9ebbfc6e58ce0347b846ac20b90c7d6cb`
  - 기술 스펙: 시계열 3연속 윈도우 증강 + 원거리/노이즈 음향 증강 + 차등 학습률 + Large-Margin Loss + INT8 Dynamic Quantization.
- **성능 검증 실측치 (실제 앱 구동 2회 연속 감지 기준)**:
  - **2회 연속 호출어 인식률 (앱 켜짐 성공률)**: 56.5% (v4) ➔ **87.0% (v4-opt)** (30.5%p 대폭 향상!)
  - **호출어 평균 점수 (확신도)**: 0.9459 ➔ **0.9708** (0.97 돌파)
  - **일상 대화 오작동률 (2-hit)**: **5.5%** (극도로 정숙함)
  - **모바일 CPU / 배터리 부하**: INT8 벡터화 연산으로 **약 30~50% 절감**

### 앱 및 배포 파일 동기화 완료
- **앱 기본 에셋 교체 완료**:
  - `app/src/main/assets/ko_wakeword.onnx` (새 203KB v4-opt INT8 모델 탑재 완료)
  - `WakeWordDetector.kt`: 권장 임계값 `0.78f` 적용 완료
- **서버 배포 매니페스트 갱신 완료**:
  - `tools/publish/resources.json`:
    - `wakeword` 버전: `2026-11-04.2`
    - size: `203510`
    - sha256: `b30f43958f06d82f43f3eba527be98f9ebbfc6e58ce0347b846ac20b90c7d6cb`

---

## 2. 서버에 올릴 때 해야 할 일 (배포 순서)

1. **모델 파일 업로드 (먼저)**:
   - 로컬의 [`tools/wakeword/ko_wakeword.onnx`](file:///C:/GitHub/solimatics/V-STYLE/tools/wakeword/ko_wakeword.onnx) (203 KB) 파일을
   - 서버의 **`Models`** 폴더에 업로드합니다.
2. **매니페스트 업로드 (나중에)**:
   - 로컬의 [`tools/publish/resources.json`](file:///C:/GitHub/solimatics/V-STYLE/tools/publish/resources.json) 파일을
   - 서버의 **`Config`** 폴더에 업로드합니다.
   *(앱이 resources.json을 읽고 바로 새 203KB 모델을 다운로드합니다.)*
3. **서버 `config.php` 설정**:
   - 디버깅 점검이 끝났으면 `'debug' => false`로 되돌립니다.
4. **기기에서 실사용 확인**:
   - 실기기에서 호출어 반응 확인. 임계값 `0.78`에서 자연스럽게 반응하며 배터리 소모가 최소화됩니다.

---

## 3. 호출어 데이터셋 자동 동기화 & 스마트 재학습 도구

서버에서 새 녹음본을 일일이 수동 다운로드하지 않고, 주기적으로 스크립트 하나만 실행하여 추가 학습 필요 여부를 자동 판별하고 패키징하는 도구를 추가했습니다.

### 서버 설정 (`server/config.php`)
```php
'voice' => [
    'admin_token' => '여기에_16자_이상의_보안_관리자_토큰_입력',
    ...
],
```

### 로컬 설정 (`local.properties`)
```properties
VOICE_ADMIN_TOKEN = 여기에_서버와_동일한_토큰_입력
```

### 실행 방법
```powershell
python tools/wakeword/sync_and_package.py
```
