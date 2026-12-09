"""Kaggle 에서 D-FINE-N 을 파인튜닝하는 노트북(kaggle_dfine_n.ipynb)을 만든다. Colab 판(make_notebook.py)과 같은 파일을 쓴다.

Colab 판과 다른 점
- Google Drive 가 없다. 이어서 학습할 v1 체크포인트는 Kaggle 데이터셋으로 올려서 /kaggle/input 에서 읽는다.
- 경로: 작업 폴더 /kaggle/working (끝나고 Output 에 저장됨), 사진 데이터는 /kaggle/temp (Output 에 저장되지 않는 임시 공간).
- 결과는 /kaggle/working 의 zip 으로 만들고, 세션을 끝낸 뒤 Output 탭에서 받는다 (google.colab.files 는 없다).
- GPU 가 2장이면(T4 x2) 둘 다 쓰는 선택지가 있다 (USE_ALL_GPUS, 아직 시험하지 않았다).
- PyTorch 버전을 확인해서 ONNX 내보내기 패치(dynamo=False)를 필요할 때만 적용한다.
- 워커 수를 CPU 코어 수에 맞춘다.

사용법: python make_notebook_kaggle.py
"""
import json
import sys
from pathlib import Path

PSEUDO = "--pseudo" in sys.argv       # v6r: 연구용 + v3로 LVIS/Objects365 사진의 빠진 옷 라벨을 채운 패치(pseudo_clothing_patch.json)를 적용한다
IMG = next((int(a.split("=")[1]) for a in sys.argv if a.startswith("--size=")), 416)   # 입력 해상도 실험(예: --size=512). 32의 배수. v3 레시피(깨끗한 라이선스, 라벨 보정 없음)로 해상도만 바꾼다
EPOCHS_ARG = next((int(a.split("=")[1]) for a in sys.argv if a.startswith("--epochs=")), 0)   # 예: --epochs=30 (v3 체크포인트 없이 COCO 가중치에서 처음부터 학습할 때)
MODEL_S = "--model=s" in sys.argv   # D-FINE-S (N보다 큰 모델) 실험: 설정 파일과 COCO 사전학습 가중치를 S로 바꾼다
SCRATCH = "--scratch" in sys.argv   # v3 체크포인트를 Input에 붙이지 않고 COCO 가중치에서 시작하는 실험(해상도 공정 비교용)
RESEARCH = "--research" in sys.argv or PSEUDO   # 연구용: 사진 라이선스를 거르지 않은 데이터(Fashionpedia 전체, LVIS)를 더한다. 결과 모델은 상업 배포 금지
HERE = Path(__file__).parent
OUT = HERE / (f"kaggle_dfine_s_{IMG}.ipynb" if MODEL_S else f"kaggle_dfine_n_research_v6_{IMG}_scratch.ipynb" if (SCRATCH and PSEUDO) else f"kaggle_dfine_n_{IMG}_scratch.ipynb" if SCRATCH else f"kaggle_dfine_n_research_v6_{IMG}.ipynb" if (IMG != 416 and PSEUDO) else f"kaggle_dfine_n_{IMG}.ipynb" if IMG != 416 else "kaggle_dfine_n_research_v6.ipynb" if PSEUDO else "kaggle_dfine_n_research.ipynb" if RESEARCH else "kaggle_dfine_n.ipynb")
cells = []

WORK = "/kaggle/working"
DATA = "/kaggle/temp/fashion_data"


def md(text):
    cells.append({"cell_type": "markdown", "metadata": {}, "source": text.strip("\n").splitlines(keepends=True)})


def code(text):
    cells.append({"cell_type": "code", "metadata": {}, "execution_count": None, "outputs": [],
                  "source": text.strip("\n").splitlines(keepends=True)})


def write_file_cell(target, source_name, replace=None):
    content = (HERE / source_name).read_text(encoding="utf-8").rstrip("\n")
    for old, new in (replace or {}).items():
        assert old in content, f"{source_name} 에 {old!r} 가 없다"
        content = content.replace(old, new)
    code(f"%%writefile {target}\n{content}")


md("""
# D-FINE-N 파인튜닝 — Kaggle 판 (옷/액세서리 굵은 클래스 13개)

Colab 판(`colab_dfine_n.ipynb`)과 같은 학습을 Kaggle에서 한다. Colab GPU 사용량 한도에 걸렸을 때의 대안이다.
**이 노트북은 Kaggle에서 한 번도 실행해 보지 못했다.** 처음 실행에서 오류가 나면 메시지를 그대로 알려 달라.

## 준비 (한 번만)
1. **Kaggle 계정**으로 로그인한다. GPU와 인터넷을 쓰려면 계정 인증(전화번호)이 필요할 수 있다 (이 부분은 확인하지 못했다).
2. **v3 체크포인트를 데이터셋으로 올린다** (이어서 학습하려면 필요. 없으면 COCO 가중치에서 처음부터 시작한다):
   - Kaggle > Datasets > New Dataset 에서 `best_stg1.pth` 파일을 올린다. 이름은 `dfine-n-fashion-v3` 처럼 **v3가 들어간 이름**으로, 공개 범위는 **Private**.
   - 이 파일은 v3 결과 zip(`dfine_n_fashion_v3_result.zip`) 안의 `best_stg1.pth`(약 60MB)다. 로컬에는 `tools/train/v3_result/best_stg1.pth`.
3. 새 Notebook을 만들고 이 파일을 불러온다 (File > Import Notebook).
4. 오른쪽 **Settings**(또는 Session options)에서:
   - **Accelerator: GPU T4 x2** (AMP를 쓰는 학습이라 T4가 맞다. P100도 선택지지만 T4를 권한다. 둘 다 이 학습에서 재 보지는 못했다)
   - **Internet: On** (D-FINE 저장소, 가중치, Open Images 데이터를 받는다)
   - 오른쪽 **Input**에서 **+ Add Input**으로 위 `dfine-n-fashion-v3` 데이터셋을 추가한다.

## 실행 방법
- **시험(`smoke`)**: `MODE = 'smoke'` 그대로 위에서부터 **Run All**. 수 분 만에 한 바퀴 돈다. 배경 사진과 이어서 학습이 오류 없이 도는지 본다.
- **본 학습(`full`)**: `MODE = 'full'`로 바꾸고, 오른쪽 위 **Save Version > Save & Run All (Commit)** 으로 돌리는 것을 권한다. 브라우저를 닫아도 서버에서 끝까지 돌고, 끝나면 `/kaggle/working`의 내용(결과 zip)이 **Output**에 저장된다.
  세션 시간 한도는 자료마다 9~12시간으로 달라서 확인이 필요하다. 한 번에 안 끝나면 Output의 `last.pth`를 다시 데이터셋으로 올려 `RESUME_FROM`으로 이어서 한다.
- 일반 세션(Run All)으로 돌리면 브라우저를 닫거나 세션이 끊길 때 결과를 잃을 수 있다.

## 데이터와 저작자 표시
Open Images 학습 분할의 **CC BY 사진만** 쓴다. 만들어지는 `attribution.csv`를 모델을 배포할 때 함께 공개해야 한다 (CC BY 의무).
""")

md("## 0. 설정과 GPU 확인")
code("""
MODE = 'smoke'    # 'smoke' (짧은 시험) 또는 'full' (본 실행)
PER_CLASS = 400   # full: Open Images 원래 클래스(27개)마다 고를 사진 수. 이 값의 약 26배가 옷/소품 사진 수다 (200이면 약 5천 장, 400이면 약 1만 장)
NEGATIVES = 1500  # full: 옷/소품이 없는 배경 사진 수 (빈 라벨로 학습). 사람/옷이 없다고 확인된 사진만 쓴다
FASHIONPEDIA = True      # full: Fashionpedia에서 상업 이용이 허용되는 사진(Unsplash, Pexels, Freestocks, Burst)만 더한다 (약 4천 장). 이미지 zip 3.3GB를 받는다. 메모리는 약 8GB 쓴다
UNWORN_PER_CLASS = 300   # full: 입고 있지 않은 옷(펼침/옷걸이/마네킹/진열)을 원래 클래스마다 이만큼 더 고른다. 0이면 끈다. 옷장 등록은 이런 사진이 주된 사용이다
EPOCHS = 10       # full: 학습 에폭 수 (v3 체크포인트에서 이어서 하므로 적게 잡는다. v3는 에폭 0 이후 AP가 거의 안 올랐다)
FIX_LABELS = True # full: 눈으로 검토한 라벨 보정(label_patch.json)을 적용한다. 빠진 박스를 채워서 오탐 학습을 줄이려는 것이다. 끄면 v3와 같은 라벨이다
STAGE2 = False    # True: 마지막 15% 에폭에서 증강을 끄는 D-FINE의 2단계를 쓴다. v1에서는 AP가 내려가서(0.401 -> 0.38) 기본은 끔
USE_ALL_GPUS = False   # True: GPU가 2장이면 둘 다 쓴다(torchrun). 속도가 거의 2배가 될 수 있지만 이 환경에서 시험해 보지 못했다. 먼저 False로 확인한다
RESUME_FROM = None     # 끊긴 학습을 이어서 하려면 last.pth 경로를 적는다. 예: '/kaggle/input/내-데이터셋/last.pth'

import glob, os
import torch
assert MODE in ('smoke', 'full')
found = sorted(glob.glob('/kaggle/input/**/best_stg1.pth', recursive=True))   # 데이터셋이 어느 폴더에 마운트되든 찾는다
# 이어서 학습할 체크포인트(v3). 데이터셋이 둘 이상 붙어 있으면 이름에 v3가 든 것을 먼저 쓴다. 없으면 COCO 가중치에서 처음부터 시작한다
INIT_FROM = next((f for f in found if 'v3' in f), found[0] if found else None)
print('찾은 체크포인트:', found)
print('이어서 학습할 체크포인트:', INIT_FROM or '없음 (COCO에서 시작)')
print('GPU 개수:', torch.cuda.device_count(), '| CPU 코어:', os.cpu_count(), '| PyTorch', torch.__version__)
!nvidia-smi
""")

md("## 1. 설치\nD-FINE 저장소를 받고 필요한 패키지를 설치한다. (Settings에서 Internet이 On이어야 한다)")
code(f"""
import os
os.chdir('{WORK}')   # 이전 실행에서 지워진 폴더 안에 있어도 빠져나온다
%cd {WORK}
!rm -rf {WORK}/D-FINE
!git clone -q https://github.com/Peterande/D-FINE.git {WORK}/D-FINE
%cd {WORK}/D-FINE
!pip -q install -r requirements.txt onnx onnxsim onnxscript Pillow
""")

md("## 2. 파일 만들기\n데이터 준비 스크립트, 클래스 목록, COCO 변환, D-FINE 설정을 만든다 (이 노트북에 들어 있는 그대로. 설정의 데이터 경로만 Kaggle 경로로 바꿨다).")
code(f"""
# %%writefile 은 폴더를 만들어 주지 않으므로 먼저 만든다
!mkdir -p {WORK}/tools/train {WORK}/D-FINE/configs/dfine/custom /kaggle/temp
""")
write_file_cell(f"{WORK}/tools/train/prepare_openimages_train.py", "prepare_openimages_train.py")
write_file_cell(f"{WORK}/tools/train/prepare_fashionpedia.py", "prepare_fashionpedia.py")
write_file_cell(f"{WORK}/tools/train/classes.json", "classes.json")
write_file_cell(f"{WORK}/tools/train/to_coco.py", "to_coco.py")
write_file_cell(f"{WORK}/tools/train/apply_label_patch.py", "apply_label_patch.py")
if RESEARCH:
    # Kaggle 노트북 소스는 1MB를 넘으면 저장되지 않는다. 그래서 라벨 보정 패치(0.4MB)는 빼고(연구용은 FIX_LABELS=False),
    # LVIS 선택 목록은 gzip+base64로 줄인 .b64(합쳐서 약 0.4MB)를 쓴다 (prepare_lvis.py pack 으로 만든다)
    write_file_cell(f"{WORK}/tools/train/prepare_lvis.py", "prepare_lvis.py")
    write_file_cell(f"{WORK}/tools/train/lvis_subset_train.b64", "lvis_subset_train.b64")
    write_file_cell(f"{WORK}/tools/train/lvis_subset_val.b64", "lvis_subset_val.b64")
    if PSEUDO:
        import base64, gzip
        (HERE / "pseudo_clothing_patch.b64").write_text(base64.b64encode(gzip.compress((HERE / "pseudo_clothing_patch.json").read_bytes(), 9)).decode("ascii"))
        write_file_cell(f"{WORK}/tools/train/pseudo_clothing_patch.b64", "pseudo_clothing_patch.b64")
else:
    write_file_cell(f"{WORK}/tools/train/label_patch.json", "label_patch.json")
write_file_cell(f"{WORK}/D-FINE/configs/dfine/custom/dfine_hgnetv2_n_fashion.yml", "dfine_hgnetv2_s_fashion.yml" if MODEL_S else "dfine_hgnetv2_n_fashion.yml",
                replace={"/content/fashion_data": DATA, **({"eval_spatial_size: [416, 416]": f"eval_spatial_size: [{IMG}, {IMG}]", "size: [416, 416]": f"size: [{IMG}, {IMG}]", "base_size: 416": f"base_size: {IMG}"} if IMG != 416 else {})})

md("""
## 3. 학습 데이터 준비
Open Images 학습 분할에서 CC BY 사진을 골라 내려받는다. 사진은 `/kaggle/temp`(Output에 저장되지 않는 임시 공간)에 둔다.
- `smoke`: 앞부분 300만 줄만 읽고 Open Images 원래 클래스마다 40장 + 배경 60장 (수 분)
- `full`: 전체를 읽고 원래 클래스(27개)마다 `PER_CLASS`장 + 입고 있지 않은 옷 `UNWORN_PER_CLASS`장 + 배경 사진 `NEGATIVES`장 (처음에 **15~20분**. 사람 박스와 사진 단위 라벨을 읽느라 파일을 더 읽는다)
- **Fashionpedia**(`FASHIONPEDIA = True`): 사진마다 라이선스가 달라서(55%가 비상업) **사이트 자체 라이선스로 상업 이용이 허용되는 사진만**(Unsplash, Pexels, Freestocks, Burst) 쓴다. 작가 표시 의무가 없고 라벨이 빠짐없이 달려 있다. `attribution.csv`에 출처가 함께 기록된다
- **입고 있지 않은 옷**은 옷 박스 가운데가 사람 박스 밖에 있고, 사진에 사람이 보인다는 라벨이 없고, 박스가 화면의 15% 이상인 사진이다 (펼친 옷, 옷걸이, 마네킹, 진열). 완벽한 분류는 아니라서 사람이 있는 사진도 일부 섞인다
- 배경 사진은 "사람과 옷이 **없다고 확인된**" 사진에서만 고르고, 소품으로 오인하기 쉬운 모양(시계, 그릇, 바퀴 등)과 일반 배경을 반반 섞는다
""")
code(f"""
args = '--per-class 40 --limit-rows 3000000 --negatives 60 --unworn-per-class 10' if MODE == 'smoke' else f'--per-class {{PER_CLASS}} --negatives {{NEGATIVES}} --unworn-per-class {{UNWORN_PER_CLASS}}'
!rm -rf {DATA}
!python {WORK}/tools/train/prepare_openimages_train.py --out {DATA} {{args}}
fp_args = '--val-only --max-images 30' if MODE == 'smoke' else ''
if FASHIONPEDIA:
    !python {WORK}/tools/train/prepare_fashionpedia.py --out {DATA} {{fp_args}}
""")

md("""
## 3-1. 라벨 보정 적용
모델이 찾았는데 정답에 없던 박스(Open Images의 빠진 라벨) 중, 눈으로 확인해서 맞는 비율이 높았던 클래스(상의, 아우터, 하의, 신발, 가방)를 정답에 더한다.
눈으로 본 300장은 확인한 그대로 적용한다. 학습 분할만 바꾸고 검증 분할은 그대로다 (v3와 같은 기준으로 AP를 비교하려고).
`적용 ...장`이 패치 전체에 가까워야 한다 (데이터 표본이 같아야 사진 id가 맞는다). 많이 건너뛰면 알려 달라.
""")
code(f"""
if FIX_LABELS:
    !python {WORK}/tools/train/apply_label_patch.py --data {DATA} --patch {WORK}/tools/train/label_patch.json
else:
    print('FIX_LABELS = False: 라벨 보정을 적용하지 않는다')
""")

md("## 4. COCO 형식으로 변환\nD-FINE이 읽는 형식으로 바꾼다. 카테고리 번호는 0부터이고 배경 사진은 박스 없이 들어간다.")
code(f"!python {WORK}/tools/train/to_coco.py --data {DATA}")

md("## 5. 사전학습 가중치 받기\n`INIT_FROM`(v1)이 없을 때 쓰는 COCO 가중치다.")
code(f"""
%cd {WORK}/D-FINE
!wget -q -O dfine_n_coco.pth https://github.com/Peterande/storage/releases/download/dfinev1.0/dfine_n_coco.pth
!ls -la dfine_n_coco.pth
""")

md("""
## 6. 학습
- `smoke`: **1 에폭**만 돈다. 확인할 것: 아래 `이어서 학습:` 줄(v3를 찾았는지), `Load model.state_dict` 줄에서 분류 머리가 `unmatched`로 **안** 나오는지(v1에서 이어받으면 클래스 수가 같아서 전부 불러온다), 오류 없이 에폭이 끝나는지, 에폭 시간.
- `full`: `EPOCHS`(기본 20)만큼 학습한다. 결과는 `/kaggle/working/output/`에 저장된다.
- `USE_ALL_GPUS = True`이고 GPU가 2장이면 `torchrun`으로 둘 다 쓴다 (시험하지 못한 선택지).
""")
code(f"""
%cd {WORK}/D-FINE
OUT_DIR = '{WORK}/output/smoke' if MODE == 'smoke' else '{WORK}/output/dfine_n_fashion_v4'
E = 1 if MODE == 'smoke' else EPOCHS
STOP = max(1, int(E * 0.85)) if STAGE2 else E   # 강한 증강을 끄는 시점. STAGE2=False면 끝까지 켜 둔다 (E와 같으면 2단계에 들어가지 않는다)
if RESUME_FROM:
    start = f'-r {{RESUME_FROM}}'
elif INIT_FROM:
    start = f'-t {{INIT_FROM}}'
    print('이어서 학습: ', INIT_FROM)
else:
    start = '-t dfine_n_coco.pth'
    print('COCO 가중치에서 처음부터 시작 (v1 체크포인트를 못 찾음)')
workers = min(4, os.cpu_count() or 2)
extra = (f'-u epochs={{E}} train_dataloader.dataset.transforms.policy.epoch={{STOP}} train_dataloader.collate_fn.stop_epoch={{STOP}} '
         f'train_dataloader.num_workers={{workers}} val_dataloader.num_workers={{workers}}')
gpus = torch.cuda.device_count()
runner = f'torchrun --nproc_per_node={{gpus}}' if (USE_ALL_GPUS and gpus > 1) else 'python'
print('실행 방식:', runner, '| 결과 저장 위치:', OUT_DIR)
!{{runner}} train.py -c configs/dfine/custom/dfine_hgnetv2_n_fashion.yml --use-amp --seed=0 {{start}} --output-dir {{OUT_DIR}} {{extra}}
""")

md("## 7. ONNX 내보내기\n가장 좋은 체크포인트(`best_stg2.pth` > `best_stg1.pth` > `last.pth` 순)로 만든다. export_onnx.py가 입력 크기를 640으로 고정해 둬서 설정의 `eval_spatial_size`(416)로 고쳐서 쓴다.")
code(f"""
%cd {WORK}/D-FINE
import yaml
CKPT = next(p for p in (f'{{OUT_DIR}}/best_stg2.pth', f'{{OUT_DIR}}/best_stg1.pth', f'{{OUT_DIR}}/last.pth') if os.path.exists(p))
print('내보낼 체크포인트:', CKPT)
SIZE = yaml.safe_load(open('configs/dfine/custom/dfine_hgnetv2_n_fashion.yml'))['eval_spatial_size'][0]
!sed -i 's/640/{{SIZE}}/g' tools/deployment/export_onnx.py
# 새 PyTorch(2.9+)의 torch.onnx.export는 기본이 dynamo 방식이라 onnxscript가 필요하고 D-FINE이 기대한 방식이 아니다.
# dynamo 인자는 PyTorch 2.5부터 있으므로 그보다 낮으면 패치하지 않는다
major, minor = (int(x) for x in torch.__version__.split('+')[0].split('.')[:2])
if (major, minor) >= (2, 5):
    !sed -i 's/do_constant_folding=True,/do_constant_folding=True, dynamo=False,/' tools/deployment/export_onnx.py
!grep -nE "{{SIZE}}|dynamo" tools/deployment/export_onnx.py
!python tools/deployment/export_onnx.py --check -c configs/dfine/custom/dfine_hgnetv2_n_fashion.yml -r {{CKPT}}
!ls -la {{OUT_DIR}}/*.onnx
""")

md("""
## 8. 결과 묶기
ONNX + 체크포인트 + 저작자 표시 + 클래스 목록 + 학습 로그를 `/kaggle/working/dfine_n_fashion_v4_result.zip`으로 묶는다.
**받는 법**: 일반 세션에서는 오른쪽 파일 탐색기(Data > Output)에서 zip을 받는다. **Save & Run All (Commit)** 으로 돌렸다면 버전이 끝난 뒤 노트북의 **Output** 탭에서 받는다.
""")
code(f"""
import shutil
os.makedirs('{WORK}/result', exist_ok=True)
for f in glob.glob(f'{{OUT_DIR}}/*.onnx') + glob.glob(f'{{OUT_DIR}}/best_stg*.pth') + glob.glob(f'{{OUT_DIR}}/last.pth') + [f'{{OUT_DIR}}/log.txt', '{DATA}/attribution.csv', '{DATA}/classes.json']:
    if os.path.exists(f):
        shutil.copy(f, '{WORK}/result/')
zip_path = shutil.make_archive('{WORK}/dfine_n_fashion_v4_result', 'zip', '{WORK}/result')
print(zip_path, round(os.path.getsize(zip_path) / 1e6, 1), 'MB')
for name in sorted(os.listdir('{WORK}/result')):
    print(' ', name, round(os.path.getsize(f'{WORK}/result/' + name) / 1e6, 2), 'MB')
if MODE == 'smoke':
    print("smoke 모드: 여기까지 오류 없이 왔으면 MODE = 'full'로 바꾸고 Save & Run All (Commit)으로 돌린다.")
""")

md("""
## 다음 단계 (PC에서)
받은 ONNX를 `tools/eval`의 평가 세트로 재서 v1과 비교한다 (`evaluate_detector.py`). 음성 사진의 소품 오탐이 줄었는지, 옷 재현율이 유지되는지를 본다.
`attribution.csv`는 앱/모델을 배포할 때 저작자 표시로 함께 공개해야 한다 (Open Images CC BY).
""")

if RESEARCH:
    def find(marker):
        return next(i for i, c in enumerate(cells) if marker in "".join(c["source"]))

    def edit(marker, old, new):
        i = find(marker)
        text = "".join(cells[i]["source"])
        assert old in text, f"{marker!r} 셀에 {old!r} 가 없다"
        cells[i]["source"] = text.replace(old, new).splitlines(keepends=True)

    # 설정: 연구용 값 덮어쓰기
    i = find("PER_CLASS = 400")
    text = "".join(cells[i]["source"]).replace("EPOCHS = 10 ", "EPOCHS = 8 ").replace("FIX_LABELS = True", "FIX_LABELS = False")
    extra = (
        "# ---- 연구용 설정 (사진 라이선스를 거르지 않는다. 이 모델은 상업 배포에 쓰면 안 된다) ----\n"
        "FP_MAX_IMAGES = 20000   # full: Fashionpedia 전체 라이선스 사진 중 이만큼만 쓴다 (전체 약 4.5만 장이면 학습이 너무 길어진다)\n"
        "USE_LVIS = True         # full: LVIS(COCO 사진)의 우리 클래스 박스를 더한다. 스카프/장갑/목걸이/벨트/시계/선글라스 보강용\n\n"
    )
    assert "import glob, os" in text
    cells[i]["source"] = text.replace("import glob, os", extra + "import glob, os", 1).splitlines(keepends=True)
    # 데이터 준비: Fashionpedia 전체 라이선스 + LVIS
    edit("fp_args = ", "fp_args = '--val-only --max-images 30' if MODE == 'smoke' else ''",
         "fp_args = '--val-only --max-images 30 --all-licenses' if MODE == 'smoke' else f'--all-licenses --max-images {FP_MAX_IMAGES}'")
    lvis_block = (
        f"\nif USE_LVIS:\n"
        f"    lv = '--limit 100' if MODE == 'smoke' else ''\n"
        f"    lvv = '--limit 50' if MODE == 'smoke' else ''\n"
        f"    !python {WORK}/tools/train/prepare_lvis.py fetch --subset {WORK}/tools/train/lvis_subset_train.b64 --out {DATA} --split train {{lv}}\n"
        f"    !python {WORK}/tools/train/prepare_lvis.py fetch --subset {WORK}/tools/train/lvis_subset_val.b64 --out {DATA} --split val {{lvv}}"
    )
    i = find("fp_args = ")
    cells[i]["source"] = ("".join(cells[i]["source"]).rstrip("\n") + lvis_block + "\n").splitlines(keepends=True)
    # 설명 문구를 연구용 판에 맞게 고친다
    edit("D-FINE-N 파인튜닝", "**이 노트북은 Kaggle에서 한 번도 실행해 보지 못했다.** 처음 실행에서 오류가 나면 메시지를 그대로 알려 달라.",
         "이 연구용 판은 `smoke`(1에폭)까지 Kaggle에서 확인했고(2026-11-08), 본 학습(`full`)은 아직 확인 전이다. 오류가 나면 메시지를 그대로 알려 달라.")
    edit("D-FINE-N 파인튜닝", "3. 새 Notebook을 만들고 이 파일을 불러온다 (File > Import Notebook).",
         "3. **Objects365 소품 데이터셋**을 올린다: PC에서 `prepare_objects365.py`로 만든 `o365_subset.zip`(사진 3,418장, 약 260MB)을 Kaggle 데이터셋(이름 `o365-subset`, Private)으로 올린다. zip이 풀리지 않은 채 들어가도 노트북이 `full`에서 풀어서 쓴다. (DeepFashion2도 `prepare_deepfashion2.py`로 만든 `df2_subset` zip을 같은 방식으로 올리면 자동으로 합쳐진다. 없으면 건너뛴다.)\n4. 새 Notebook을 만들고 이 파일을 불러온다 (File > Import Notebook).")
    edit("D-FINE-N 파인튜닝", "4. 오른쪽 **Settings**(또는 Session options)에서:", "5. 오른쪽 **Settings**(또는 Session options)에서:")
    edit("D-FINE-N 파인튜닝", "- 오른쪽 **Input**에서 **+ Add Input**으로 위 `dfine-n-fashion-v3` 데이터셋을 추가한다.",
         "- 오른쪽 **Input**에서 **+ Add Input**으로 위 v3 체크포인트 데이터셋과 `o365-subset` 데이터셋을 추가한다.")
    edit("D-FINE-N 파인튜닝", "Open Images 학습 분할의 **CC BY 사진만** 쓴다. 만들어지는 `attribution.csv`를 모델을 배포할 때 함께 공개해야 한다 (CC BY 의무).",
         "**연구용: 사진 라이선스를 거르지 않는다.** Open Images(CC BY) + Fashionpedia 전체 라이선스(약 2만 장) + LVIS/COCO(약 9.5천 장) + Objects365 소품(3,418장). 사진마다 출처와 라이선스는 `attribution.csv`(kind 열)에 남는다. 이 모델(`v5r`)은 상업 배포용이 아니므로 서버나 앱에 넣지 않는다.")
    # PC에서 미리 만들어 Kaggle 데이터셋으로 올린 추가 데이터(Objects365 소품 부분집합, DeepFashion2 부분집합)를 붙인다
    extra_src = (
        "# 추가 데이터셋 붙이기 (연구용). Input에 붙어 있는 데이터셋 중 'o365_' / 'df2_' 로 시작하는 사진이 있는 것을 찾아 학습 데이터에 합친다.\n"
        "# 없으면 건너뛴다 (Objects365 소품: prepare_objects365.py, DeepFashion2: prepare_deepfashion2.py 가 PC에서 만든 폴더를 zip으로 올린 것)\n"
        "import csv, glob, os, shutil, zipfile\n"
        f"DATA = '{DATA}'\n"
        "# 데이터셋이 풀리지 않은 zip 그대로 들어 있어도 쓸 수 있게, Input 안의 zip을 임시 폴더에 푼다\n"
        "if MODE == 'full':\n"
        "    for z in glob.glob('/kaggle/input/**/*.zip', recursive=True):\n"
        "        out = '/kaggle/temp/extra_zips/' + os.path.basename(z)[:-4]\n"
        "        if not os.path.exists(out):\n"
        "            try:\n"
        "                zipfile.ZipFile(z).extractall(out)\n"
        "                print('zip 풀음:', z, '->', out)\n"
        "            except Exception as e:\n"
        "                print('zip 풀기 실패:', z, e)\n"
        "def add_extra(prefix, label):\n"
        "    found = glob.glob('/kaggle/input/**/images/*/' + prefix + '*.jpg', recursive=True) + glob.glob('/kaggle/temp/extra_zips/**/images/*/' + prefix + '*.jpg', recursive=True)\n"
        "    roots = {os.path.dirname(os.path.dirname(os.path.dirname(p))) for p in found}\n"
        "    if not roots:\n"
        "        print(f'{label}: 붙어 있는 데이터셋이 없어 건너뜀')\n"
        "        return\n"
        "    for root in sorted(roots):\n"
        "        n = 0\n"
        "        for split in ('train', 'val'):\n"
        "            os.makedirs(f'{DATA}/images/{split}', exist_ok=True)\n"
        "            os.makedirs(f'{DATA}/labels/{split}', exist_ok=True)\n"
        "            for img in glob.glob(f'{root}/images/{split}/{prefix}*.jpg'):\n"
        "                lbl = f'{root}/labels/{split}/' + os.path.basename(img)[:-4] + '.txt'\n"
        "                if os.path.exists(lbl):\n"
        "                    shutil.copy(img, f'{DATA}/images/{split}/')\n"
        "                    shutil.copy(lbl, f'{DATA}/labels/{split}/')\n"
        "                    n += 1\n"
        "        att = f'{root}/attribution.csv'\n"
        "        if os.path.exists(att):\n"
        "            rows = list(csv.reader(open(att, encoding='utf-8')))[1:]\n"
        "            with open(f'{DATA}/attribution.csv', 'a', newline='', encoding='utf-8') as f:\n"
        "                csv.writer(f).writerows(rows)\n"
        "        print(f'{label}: {root} 에서 사진 {n}장 추가')\n"
        "if MODE == 'full':\n"
        "    add_extra('o365_', 'Objects365 소품')\n"
        "    add_extra('df2_', 'DeepFashion2')\n"
        "    add_extra('kf_', 'K-Fashion')\n"
        "else:\n"
        "    print('smoke 모드: 추가 데이터셋은 건너뜀')\n"
    )
    extra_cell = {"cell_type": "code", "metadata": {}, "execution_count": None, "outputs": [], "source": extra_src.splitlines(keepends=True)}
    cells.insert(find("fp_args = ") + 1, extra_cell)
    if PSEUDO:
        pseudo_lines = [
            "# v3로 만든 '빠진 옷 라벨' 패치를 LVIS/Objects365 학습 사진의 라벨에 덧붙인다 (연구용. 이미 있는 라벨은 그대로 두고 줄만 추가)",
            "import base64, gzip, json, os",
            f"DATA = '{DATA}'",
            "if MODE == 'full':",
            f"    patch = json.loads(gzip.decompress(base64.b64decode(open('{WORK}/tools/train/pseudo_clothing_patch.b64').read())))",
            "    n = 0",
            "    for stem, rows in patch.items():",
            "        f = f'{DATA}/labels/train/{stem}.txt'",
            "        if os.path.exists(f):",
            "            with open(f, 'a', encoding='utf-8') as fh:",
            "                fh.write(''.join(f'{c} {cx} {cy} {w} {h}' + chr(10) for c, cx, cy, w, h in rows))",
            "            n += len(rows)",
            "    print(f'v3 보충 옷 라벨 {n}개 추가 (패치 후보 {len(patch)}장)')",
            "else:",
            "    print('smoke 모드: 보충 라벨은 건너뜀')",
        ]
        pseudo_src = chr(10).join(pseudo_lines) + chr(10)
        cells.insert(find("fp_args = ") + 2, {"cell_type": "code", "metadata": {}, "execution_count": None, "outputs": [], "source": pseudo_src.splitlines(keepends=True)})
    # 결과 이름
    for c in cells:
        c["source"] = "".join(c["source"]).replace("dfine_n_fashion_v4", "dfine_n_fashion_v6r" if PSEUDO else "dfine_n_fashion_v5r").splitlines(keepends=True)
    cells.insert(1, {"cell_type": "markdown", "metadata": {}, "source": [
        "> **연구용 노트북**: 사진 라이선스를 거르지 않은 데이터(Fashionpedia 전체 라이선스, LVIS/COCO)로 학습한다. 결과 모델(`v5r`)은 성능 실험용이며 **서버에 올리거나 앱에 넣으면 안 된다** (상업 배포 불가). 상업 배포용 모델은 `kaggle_dfine_n.ipynb`(v3 계열)다.\n"]})


if IMG != 416 or SCRATCH or MODEL_S:
    for c in cells:
        t = "".join(c["source"])
        if PSEUDO:   # 연구용 v6r 데이터 그대로, 해상도만 바꾼다 (v6r이 416 기준선이다)
            t = t.replace("dfine_n_fashion_v6r", f"dfine_n_fashion_v6r_{IMG}" + ("_scratch" if SCRATCH else ""))
            if EPOCHS_ARG: t = t.replace("EPOCHS = 8 ", f"EPOCHS = {EPOCHS_ARG} ")
        elif MODEL_S:   # D-FINE-S: v3 데이터(깨끗한 라이선스, 라벨 보정 없음)로 COCO S 가중치에서 시작
            t = t.replace("EPOCHS = 10 ", f"EPOCHS = {EPOCHS_ARG or 24} ").replace("FIX_LABELS = True", "FIX_LABELS = False").replace("dfine_n_fashion_v4", f"dfine_s_fashion_v3_{IMG}")
            t = t.replace("dfine_n_coco", "dfine_s_coco").replace("D-FINE-N", "D-FINE-S")
        else:        # v3 레시피(깨끗한 라이선스, 라벨 보정 없음)로 해상도만 바꾼다
            t = t.replace("EPOCHS = 10 ", f"EPOCHS = {EPOCHS_ARG or 8} ").replace("FIX_LABELS = True", "FIX_LABELS = False").replace("dfine_n_fashion_v4", f"dfine_n_fashion_v3_{IMG}" + ("_scratch" if SCRATCH else ""))
        c["source"] = t.splitlines(keepends=True)

notebook = {
    "cells": cells,
    "metadata": {"kernelspec": {"display_name": "Python 3", "language": "python", "name": "python3"},
                 "language_info": {"name": "python"}},
    "nbformat": 4,
    "nbformat_minor": 5,
}
OUT.write_text(json.dumps(notebook, ensure_ascii=False, indent=1), encoding="utf-8")
print(f"저장: {OUT} (셀 {len(cells)}개)")
