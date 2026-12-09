"""Colab 에서 D-FINE-N 을 파인튜닝하는 노트북(colab_dfine_n.ipynb)을 만든다.

저장소가 비공개라 Colab 에서 git clone 을 할 수 없어서, 필요한 파일(데이터 준비 스크립트, 클래스 목록, COCO 변환, D-FINE 설정)을
노트북 안에 %%writefile 셀로 그대로 넣는다. 파일을 고치면 이 스크립트를 다시 실행해서 노트북을 갱신한다.

사용법: python make_notebook.py
"""
import json
from pathlib import Path

HERE = Path(__file__).parent
OUT = HERE / "colab_dfine_n.ipynb"
cells = []


def md(text):
    cells.append({"cell_type": "markdown", "metadata": {}, "source": text.strip("\n").splitlines(keepends=True)})


def code(text):
    cells.append({"cell_type": "code", "metadata": {}, "execution_count": None, "outputs": [],
                  "source": text.strip("\n").splitlines(keepends=True)})


def write_file_cell(target, source_name):
    content = (HERE / source_name).read_text(encoding="utf-8").rstrip("\n")
    code(f"%%writefile {target}\n{content}")


md("""
# D-FINE-N 파인튜닝 (옷/액세서리 굵은 클래스 13개)

런타임 > 런타임 유형 변경 > **GPU**(T4 이상)를 고른 뒤 실행한다.

**사용법 (두 번 "모두 실행")**
1. 아래 `MODE = 'smoke'` 그대로 **런타임 > 모두 실행** → 수 분 만에 데이터 준비부터 ONNX 내보내기까지 짧게 한 바퀴 돈다. 오류가 없는지 본다.
2. `MODE = 'full'`로 바꾸고 다시 **모두 실행** → 본 데이터 준비(처음 10분 안팎)와 본 학습, 결과 zip 내려받기까지 한 번에 돈다.

- 데이터: Open Images 학습 분할의 **CC BY 사진만** (Colab 안에서 Google 서버에서 바로 받는다. 내 PC에서 올릴 것이 없다)
- 저작자 표시(CC BY 의무): 만들어지는 `attribution.csv`를 모델을 배포할 때 함께 공개한다
- 모델: COCO로 사전학습된 `dfine_n_coco.pth`에서 시작 (분류 머리는 13클래스로 새로 학습된다)
- 입력 크기 416 (앱의 분석 크기). 안 맞으면 `dfine_hgnetv2_n_fashion.yml`에서 640으로 올린다
""")

md("""
## 0. 설정과 GPU 확인
- `smoke`: 사진 수백 장 + 배경 사진 60장, **1 에폭** (파이프라인 확인용, 결과 모델은 쓸모없음). v2 설정에서 처음 쓰는 것(배경 사진, 이어서 학습)이 오류 없이 도는지 본다
- `full`: 옷/소품 사진 약 `PER_CLASS`×26장 + 배경 사진 `NEGATIVES`장, **`EPOCHS` 에폭**
- **이어서 학습**: `INIT_FROM`의 v1 체크포인트(AP 0.401)에서 시작한다. COCO에서 처음부터 하는 것보다 같은 에폭으로 더 멀리 간다
- **시간 가늠**: v1 로그에서 T4는 반복(배치 32)당 약 1.55초였다. 기본값(옷/소품 약 1만 장 + 배경 1,500장 ≈ 11,300장 학습)은 약 353반복 × 1.55초 ≈ **에폭당 9분, 20에폭 약 3시간**. 무료 Colab이 도중에 끊기면 `RESUME_FROM`으로 이어서 한다
""")
code("""
MODE = 'smoke'   # 'smoke' (짧은 시험) 또는 'full' (본 실행)
SAVE_TO_DRIVE = False   # True: full 학습 결과(체크포인트/로그/ONNX)를 Google Drive에 보관한다. 세션이 끊겨도 남는다
DRIVE_OUT = '/content/drive/MyDrive/dfine_n_fashion_v2'   # Drive 안의 저장 폴더 (없으면 학습이 만든다). 실행마다 다른 이름을 쓰면 이전 결과를 덮어쓰지 않는다
PER_CLASS = 400   # full: Open Images 원래 클래스(27개)마다 고를 사진 수. 이 값의 약 26배가 옷/소품 사진 수다 (200이면 약 5천 장, 400이면 약 1만 장, 600이면 약 1만 6천 장)
FASHIONPEDIA = True      # full: Fashionpedia에서 상업 이용이 허용되는 사진(Unsplash, Pexels, Freestocks, Burst)만 더한다 (약 4천 장). 이미지 zip 3.3GB와 메모리 약 8GB가 필요해서 무료 Colab(12GB)에서는 부족할 수 있다
UNWORN_PER_CLASS = 300   # full: 입고 있지 않은 옷(펼침/옷걸이/마네킹/진열)을 원래 클래스마다 이만큼 더 고른다. 0이면 끈다
NEGATIVES = 1500  # full: 옷/소품이 없는 배경 사진 수 (빈 라벨로 학습). 아무것도 없는 곳에서 오탐하는 것을 줄인다. 사람/옷이 없다고 확인된 사진만 쓴다
EPOCHS = 20       # full: 학습 에폭 수
STAGE2 = False    # True: 마지막 15% 에폭에서 증강을 끄는 D-FINE의 2단계를 쓴다. v1(20에폭)에서는 오히려 AP가 내려가서(0.401 -> 0.38) 기본은 끔
INIT_FROM = '/content/drive/MyDrive/dfine_n_fashion/best_stg1.pth'   # 이어서 학습할 체크포인트(v1). 없으면 COCO 가중치에서 처음부터 시작한다 (None 또는 파일이 없을 때)
assert MODE in ('smoke', 'full')
!nvidia-smi
""")

md("""
## 1. 설치
D-FINE 저장소를 받고 필요한 패키지를 설치한다. (0단계의 `SAVE_TO_DRIVE = True`이면 Google Drive도 마운트한다)
""")
code("""
if SAVE_TO_DRIVE:   # 처음에는 Google 계정 권한 허용 창이 뜬다
    from google.colab import drive
    drive.mount('/content/drive')
import os
os.chdir('/content')   # 이전 실행에서 지워진 폴더 안에 있어도 빠져나온다
%cd /content
!rm -rf /content/D-FINE
!git clone -q https://github.com/Peterande/D-FINE.git /content/D-FINE
%cd /content/D-FINE
!pip -q install -r requirements.txt onnx onnxsim onnxscript Pillow
""")

md("""
## 2. 파일 만들기
데이터 준비 스크립트, 클래스 목록, COCO 변환, D-FINE 설정을 만든다 (이 노트북에 들어 있는 그대로).
""")
code("""
# %%writefile 은 폴더를 만들어 주지 않으므로 먼저 만든다
!mkdir -p /content/tools/train /content/D-FINE/configs/dfine/custom
""")
write_file_cell("/content/tools/train/prepare_openimages_train.py", "prepare_openimages_train.py")
write_file_cell("/content/tools/train/prepare_fashionpedia.py", "prepare_fashionpedia.py")
write_file_cell("/content/tools/train/classes.json", "classes.json")
write_file_cell("/content/tools/train/to_coco.py", "to_coco.py")
write_file_cell("/content/D-FINE/configs/dfine/custom/dfine_hgnetv2_n_fashion.yml", "dfine_hgnetv2_n_fashion.yml")

md("""
## 3. 학습 데이터 준비
Open Images 학습 분할에서 CC BY 사진을 골라 내려받는다. 어노테이션 CSV(약 2.2GB)를 스트리밍으로 읽는다.
- `smoke`: 앞부분 300만 줄만 읽고 Open Images 원래 클래스마다 40장 (수 분)
- `full`: 전체를 읽고 원래 클래스(27개)마다 `PER_CLASS`장 + 배경 사진 `NEGATIVES`장. 굵은 클래스로 합쳐지면 일부 사진이 겹친다 (처음에 **10~15분**. 배경 후보를 찾느라 파일을 하나 더 읽는다)
- **배경 사진**은 "사람과 옷이 **없다고 확인된**" 사진에서만 고르고, 시계/그릇/바퀴/휴대폰처럼 소품으로 오인하기 쉬운 모양이 있는 사진과 일반 배경(건물, 자동차, 음식 등)을 반반 섞는다
""")
code("""
args = '--per-class 40 --limit-rows 3000000 --negatives 60 --unworn-per-class 10' if MODE == 'smoke' else f'--per-class {PER_CLASS} --negatives {NEGATIVES} --unworn-per-class {UNWORN_PER_CLASS}'
!rm -rf /content/fashion_data
!python /content/tools/train/prepare_openimages_train.py --out /content/fashion_data {args}
fp_args = '--val-only --max-images 30' if MODE == 'smoke' else ''
if FASHIONPEDIA:
    !python /content/tools/train/prepare_fashionpedia.py --out /content/fashion_data {fp_args}
""")

md("""
## 4. COCO 형식으로 변환
D-FINE이 읽는 형식(`annotations/instances_*.json`)으로 바꾼다. 카테고리 번호는 0부터 시작해서 `num_classes: 13`과 맞는다.
""")
code("!python /content/tools/train/to_coco.py --data /content/fashion_data")

md("## 5. 사전학습 가중치 받기")
code("""
%cd /content/D-FINE
!wget -q -O dfine_n_coco.pth https://github.com/Peterande/storage/releases/download/dfinev1.0/dfine_n_coco.pth
!ls -la dfine_n_coco.pth
""")

md("""
## 6. 학습
- `smoke`: **1 에폭**만 돈다. 확인할 것:
  - `Load model.state_dict, {...}` 줄에서 분류 머리(`dec_score_head`, `enc_score_head`)가 `unmatched`로 나오는 것은 **정상**이다 (80클래스 → 13클래스라서 새로 초기화된다). 그 외 대부분은 불러와져야 한다.
  - 손실이 NaN이 아니고, **첫 에폭에 걸린 시간**을 적어 둔다 → `full`의 60 에폭이 얼마나 걸릴지 가늠한다 (full은 데이터가 훨씬 많아서 에폭당 시간도 더 걸린다).
- `full`: `EPOCHS`(기본 20)만큼 학습한다. Colab은 세션이 끊길 수 있으니 가능하면 0단계에서 `SAVE_TO_DRIVE = True`로 둔다 (체크포인트가 Drive에 남는다).
""")
code("""
%cd /content/D-FINE
if MODE == 'smoke':
    OUT_DIR = './output/smoke'
else:
    OUT_DIR = DRIVE_OUT if SAVE_TO_DRIVE else './output/dfine_hgnetv2_n_fashion'
print('결과 저장 위치:', OUT_DIR)
E = 1 if MODE == 'smoke' else EPOCHS
STOP = max(1, int(E * 0.85)) if STAGE2 else E   # 강한 증강을 끄는 시점. STAGE2=False면 끝까지 켜 둔다 (E와 같으면 2단계에 들어가지 않는다)
RESUME_FROM = None   # 끊긴 학습을 이어서 하려면 Drive의 last.pth 경로를 적는다. 예: '/content/drive/MyDrive/dfine_n_fashion/last.pth'
import os
if RESUME_FROM:
    start = f'-r {RESUME_FROM}'
elif INIT_FROM and os.path.exists(INIT_FROM):
    start = f'-t {INIT_FROM}'
    print('이어서 학습: ', INIT_FROM)
else:
    start = '-t dfine_n_coco.pth'
    print('COCO 가중치에서 처음부터 시작 (INIT_FROM을 못 찾음)')
extra = f'-u epochs={E} train_dataloader.dataset.transforms.policy.epoch={STOP} train_dataloader.collate_fn.stop_epoch={STOP}'
!python train.py -c configs/dfine/custom/dfine_hgnetv2_n_fashion.yml --use-amp --seed=0 {start} --output-dir {OUT_DIR} {extra}
""")

md("""
## 7. ONNX 내보내기
가장 좋은 체크포인트(`best_stg2.pth` > `best_stg1.pth` > `last.pth` 순)로 ONNX를 만든다. export_onnx.py가 640으로 고정돼 있어서 설정의 `eval_spatial_size`(416)로 고쳐서 쓴다.
""")
code("""
%cd /content/D-FINE
import os
CKPT = next(p for p in (f'{OUT_DIR}/best_stg2.pth', f'{OUT_DIR}/best_stg1.pth', f'{OUT_DIR}/last.pth') if os.path.exists(p))
print('내보낼 체크포인트:', CKPT)
# D-FINE의 export_onnx.py는 입력 크기를 640x640으로 하드코딩하고 있다. 설정(eval_spatial_size)의 크기로 바꾸지 않으면 416으로 학습한 모델이 맞지 않는다
import yaml
SIZE = yaml.safe_load(open('configs/dfine/custom/dfine_hgnetv2_n_fashion.yml'))['eval_spatial_size'][0]
!sed -i 's/640/{SIZE}/g' tools/deployment/export_onnx.py
# 새 PyTorch(2.9+)의 torch.onnx.export는 기본이 dynamo 방식이라 onnxscript가 필요하고, D-FINE이 기대한 방식이 아니다. 예전(TorchScript) 방식을 쓰도록 고정한다
!sed -i 's/do_constant_folding=True,/do_constant_folding=True, dynamo=False,/' tools/deployment/export_onnx.py
!grep -nE "{SIZE}|dynamo" tools/deployment/export_onnx.py
!python tools/deployment/export_onnx.py --check -c configs/dfine/custom/dfine_hgnetv2_n_fashion.yml -r {CKPT}
!ls -la {OUT_DIR}/*.onnx
""")

md("""
## 8. 결과 내려받기 (`full`에서만)
ONNX + 체크포인트 + 저작자 표시 + 클래스 목록 + 학습 로그를 zip으로 묶어 내려받는다. `smoke`에서는 내려받지 않는다.
""")
code("""
if MODE == 'full':
    !rm -rf /content/result && mkdir -p /content/result
    !cp {OUT_DIR}/*.onnx {OUT_DIR}/best_stg*.pth /content/result/ 2>/dev/null
    !cp /content/fashion_data/attribution.csv /content/fashion_data/classes.json /content/result/
    !cp {OUT_DIR}/log.txt /content/result/ 2>/dev/null
    !cd /content && zip -qr dfine_n_fashion_result.zip result
    from google.colab import files
    files.download('/content/dfine_n_fashion_result.zip')
else:
    print("smoke 모드: 여기까지 오류 없이 왔으면 MODE = 'full'로 바꾸고 다시 '모두 실행'한다.")
""")

md("""
## 다음 단계 (PC에서)
받은 ONNX를 `tools/eval`의 평가 세트(Open Images 검증 분할)로 재서 현재 모델과 비교한다. 카테고리별 재현율과 옷이 없는 장면의 오탐을 본다.
`attribution.csv`는 앱/모델을 배포할 때 저작자 표시로 함께 공개해야 한다 (Open Images CC BY).
""")

notebook = {
    "cells": cells,
    "metadata": {"accelerator": "GPU", "colab": {"provenance": []}, "kernelspec": {"display_name": "Python 3", "name": "python3"},
                 "language_info": {"name": "python"}},
    "nbformat": 4,
    "nbformat_minor": 5,
}
OUT.write_text(json.dumps(notebook, ensure_ascii=False, indent=1), encoding="utf-8")
print(f"저장: {OUT} (셀 {len(cells)}개)")
