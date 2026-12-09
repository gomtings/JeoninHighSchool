# 추가 데이터셋 붙이기 (연구용). Input에 붙어 있는 데이터셋 중 'o365_' / 'df2_' 로 시작하는 사진이 있는 것을 찾아 학습 데이터에 합친다.
# 없으면 건너뛴다 (Objects365 소품: prepare_objects365.py, DeepFashion2: prepare_deepfashion2.py 가 PC에서 만든 폴더를 zip으로 올린 것)
import csv, glob, os, shutil, zipfile
DATA = '/kaggle/temp/fashion_data'
# 데이터셋이 풀리지 않은 zip 그대로 들어 있어도 쓸 수 있게, Input 안의 zip을 임시 폴더에 푼다
if MODE == 'full':
    for z in glob.glob('/kaggle/input/**/*.zip', recursive=True):
        out = '/kaggle/temp/extra_zips/' + os.path.basename(z)[:-4]
        if not os.path.exists(out):
            try:
                zipfile.ZipFile(z).extractall(out)
                print('zip 풀음:', z, '->', out)
            except Exception as e:
                print('zip 풀기 실패:', z, e)
def add_extra(prefix, label):
    found = glob.glob('/kaggle/input/**/images/*/' + prefix + '*.jpg', recursive=True) + glob.glob('/kaggle/temp/extra_zips/**/images/*/' + prefix + '*.jpg', recursive=True)
    roots = {os.path.dirname(os.path.dirname(os.path.dirname(p))) for p in found}
    if not roots:
        print(f'{label}: 붙어 있는 데이터셋이 없어 건너뜀')
        return
    for root in sorted(roots):
        n = 0
        for split in ('train', 'val'):
            os.makedirs(f'{DATA}/images/{split}', exist_ok=True)
            os.makedirs(f'{DATA}/labels/{split}', exist_ok=True)
            for img in glob.glob(f'{root}/images/{split}/{prefix}*.jpg'):
                lbl = f'{root}/labels/{split}/' + os.path.basename(img)[:-4] + '.txt'
                if os.path.exists(lbl):
                    shutil.copy(img, f'{DATA}/images/{split}/')
                    shutil.copy(lbl, f'{DATA}/labels/{split}/')
                    n += 1
        att = f'{root}/attribution.csv'
        if os.path.exists(att):
            rows = list(csv.reader(open(att, encoding='utf-8')))[1:]
            with open(f'{DATA}/attribution.csv', 'a', newline='', encoding='utf-8') as f:
                csv.writer(f).writerows(rows)
        print(f'{label}: {root} 에서 사진 {n}장 추가')
if MODE == 'full':
    add_extra('o365_', 'Objects365 소품')
    add_extra('df2_', 'DeepFashion2')
else:
    print('smoke 모드: 추가 데이터셋은 건너뜀')
