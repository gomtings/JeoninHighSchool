"""LLM(예: Claude)과 검출기(v3)를 같은 사진, 같은 질문("이 사진에 13개 항목 중 무엇이 보이는가")으로 비교하는 블라인드 평가.
  make : data_b 에서 120장(옷 45 + 소품 45 + 빈 장면 30)을 뽑아 섞고, 이름을 img_NNN.jpg 로 가려서 폴더에 저장한다. 정답 열쇠(key.json)는 폴더 밖에 따로 둔다.
         LLM은 이 폴더의 사진만 보고 답을 `img_001 top bottom` 형식의 줄로 적는다 (정답은 보지 않는다. 없으면 `none`).
  score: 답 파일을 정답과 v3(검출 캐시, 점수 0.5)에 맞춰 채점한다.
사용법: python llm_blind_eval.py make --out <폴더>
        python llm_blind_eval.py score --answers <답파일> --key <key.json> [--cache data_b/results/dfine_v3_dets.pkl]
채점 기준(라벨이 부분적인 Open Images의 한계 때문에 두 가지만 본다)
  - 재현율: 정답에 있는 (사진, 항목)을 맞혔나. 전체 정답, 그리고 화면의 3% 이상인 정답만.
  - 빈 장면 오탐: 옷/소품이 없는 사진에서 무언가 있다고 답한 사진 수.
  정답에 없는데 있다고 답한 것은 Open Images에 라벨이 없을 뿐일 수 있어 오탐으로 세지 않고 따로 건수만 보인다."""
import argparse, json, os, pickle, random, shutil, sys
from collections import defaultdict
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).parent
ROOT = HERE.parents[1]
spec = json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]
NAMES = [c["name"] for c in spec]
OI = {o: c["name"] for c in spec for o in c["openimages"]}

ap = argparse.ArgumentParser()
ap.add_argument("cmd", choices=["make", "score"])
ap.add_argument("--data", type=Path, default=HERE / "data_b")
ap.add_argument("--out", type=Path)
ap.add_argument("--answers", type=Path)
ap.add_argument("--key", type=Path)
ap.add_argument("--cache", type=Path, default=HERE / "data_b/results/dfine_v3_dets.pkl")
ap.add_argument("--threshold", type=float, default=0.5)
ap.add_argument("--seed", type=int, default=2026)
args = ap.parse_args()
man = json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]

if args.cmd == "make":
    from PIL import Image
    rng = random.Random(args.seed)
    by = {k: [e for e in man if e["kind"] == k] for k in ("clothing", "item", "negative", "negative_hard")}
    pick = rng.sample(by["clothing"], 45) + rng.sample(by["item"], 45) + rng.sample(by["negative"], 15) + rng.sample(by["negative_hard"], 15)
    rng.shuffle(pick)
    shutil.rmtree(args.out, ignore_errors=True)
    args.out.mkdir(parents=True)
    key = {}
    for i, e in enumerate(pick, 1):
        name = f"img_{i:03d}.jpg"
        im = Image.open(args.data / e["file"]).convert("RGB")
        im.thumbnail((512, 512))
        im.save(args.out / name, quality=88)
        key[name] = {"id": e["id"], "kind": e["kind"]}
    (args.out.parent / "llm_blind_key.json").write_text(json.dumps(key, ensure_ascii=False), encoding="utf-8")
    print(len(pick), "장 ->", args.out, "(정답 열쇠:", args.out.parent / "llm_blind_key.json", ")")
    sys.exit(0)

# ---- score
key = json.loads(args.key.read_text(encoding="utf-8"))
by_id = {e["id"]: e for e in man}
dets = pickle.loads(args.cache.read_bytes())
llm = {}
for line in args.answers.read_text(encoding="utf-8").splitlines():
    parts = line.split()
    if parts:
        name = parts[0] if parts[0].endswith(".jpg") else parts[0] + ".jpg"
        llm[name] = set() if parts[1:] == ["none"] else set(parts[1:])
bad = {c for v in llm.values() for c in v} - set(NAMES)
assert not bad, f"알 수 없는 항목: {bad}"
assert set(llm) == set(key), "답이 없는 사진이 있다"


def gt_of(e, min_area):
    s = set()
    for b in e["boxes"]:
        c = OI.get(b["cls"])
        if c and b["area"] >= min_area:
            s.add(c)
    return s


def v3_of(e):
    return {c for c, sc, _ in dets.get(e["id"], []) if sc >= args.threshold}


models = {"LLM": lambda n, e: llm[n], "v3 검출기": lambda n, e: v3_of(e)}
pos = [(n, by_id[k["id"]]) for n, k in key.items() if k["kind"] in ("clothing", "item")]
neg = [(n, by_id[k["id"]]) for n, k in key.items() if k["kind"].startswith("negative")]
print(f"사진 {len(key)}장: 정답이 있는 사진 {len(pos)}장, 빈 장면 {len(neg)}장\n")
for label, min_area in (("정답 전체", 0.0), ("화면의 3% 이상인 정답만", 0.03)):
    print(f"[재현율: {label}]")
    tot = {m: [0, 0] for m in models}
    per = {m: defaultdict(lambda: [0, 0]) for m in models}
    for n, e in pos:
        gt = gt_of(e, min_area)
        for m, f in models.items():
            pred = f(n, e)
            for c in gt:
                per[m][c][1] += 1
                tot[m][1] += 1
                if c in pred:
                    per[m][c][0] += 1
                    tot[m][0] += 1
    for m in models:
        print(f"  {m:8s}: {tot[m][0]}/{tot[m][1]} = {100 * tot[m][0] / tot[m][1]:.1f}%")
    print("  클래스별 (LLM / v3):")
    for c in NAMES:
        a, b = per["LLM"][c], per["v3 검출기"][c]
        if a[1]:
            print(f"    {c:9s} 정답 {a[1]:3d}개  LLM {100 * a[0] / a[1]:4.0f}%   v3 {100 * b[0] / b[1]:4.0f}%")
    print()
print("[빈 장면 오탐: 옷/소품이 없는 사진에서 무언가 있다고 답한 사진 수]")
for m, f in models.items():
    n_fp = sum(bool(f(n, e)) for n, e in neg)
    print(f"  {m:8s}: {n_fp}/{len(neg)}장")
print("\n[정답에 없는데 있다고 답한 건수 (라벨 누락일 수 있어 오탐으로 단정하지 않음), 사진당 평균]")
for m, f in models.items():
    extra = sum(len(f(n, e) - gt_of(e, 0.0)) for n, e in pos)
    print(f"  {m:8s}: {extra}건 (사진당 {extra / len(pos):.2f})")
