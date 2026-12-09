"""위치까지 맞힌 비율: (사진, 항목 종류) 쌍마다, 같은 종류의 예측 박스가 그 종류의 정답 박스와 IoU 0.5 이상으로 겹치면 맞음.
대상 쌍: 사진에 그 종류의 정답 박스가 면적 2% 이상으로 하나라도 있는 경우(옷 사진과 소품 사진 전체).
예측: 이전 방식(YOLO, 점수 0.5 이상, 옷만) / v3 단독(점수 0.5, 안경 0.4) / v3 + CLIP(CLIP 확인을 거친 검출: 옷은 박스 확인과 원피스/아우터 재판정, 소품은 '배경' 거르기. main_item_cache.pkl)
          / Gemma(박스 좌표를 말하게 한 결과, 있으면)
사용법: python position_eval.py [--gemma boxes_gemma.json --key llm_blind/key.json]"""
import argparse, json, pickle, sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
HERE = Path(__file__).parent
ROOT = HERE.parents[1]
ap = argparse.ArgumentParser()
ap.add_argument("--data", type=Path, default=HERE / "data_b")
ap.add_argument("--gemma", type=Path)
ap.add_argument("--claude", type=Path)
ap.add_argument("--key", type=Path, default=HERE / "llm_blind/key.json")
args = ap.parse_args()

spec = json.loads((ROOT / "tools/train/classes.json").read_text(encoding="utf-8"))["classes"]
OI = {o: c["name"] for c in spec for o in c["openimages"]}
CLOTHING = {"top", "outer", "bottom", "dress"}
man = {e["id"]: e for e in json.loads((args.data / "manifest.json").read_text(encoding="utf-8"))["images"]}
yolo = pickle.loads((args.data / "results/yolo_df2_dets.pkl").read_bytes())
v3 = pickle.loads((args.data / "results/dfine_v3_dets.pkl").read_bytes())
clipc = pickle.loads((args.data / "results/main_item_cache.pkl").read_bytes())   # id -> [(class, score, box)] (CLIP 확인을 거친 후보)


def iou(a, b):
    ix = max(0, min(a[2], b[2]) - max(a[0], b[0])); iy = max(0, min(a[3], b[3]) - max(a[1], b[1])); i = ix * iy
    u = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - i
    return i / u if u > 0 else 0


def gt_boxes(e):
    w, h = e["width"], e["height"]
    out = {}
    for b in e["boxes"]:
        c = OI.get(b["cls"])
        if c: out.setdefault(c, []).append(((b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h), b["area"]))
    return out


def preds_yolo(iid, e): return [(c, bx) for c, s, bx in yolo[iid] if s >= 0.5 and c in CLOTHING]
def preds_v3(iid, e): return [(c, bx) for c, s, bx in v3[iid] if s >= (0.4 if c == "eyewear" else 0.5)]
def preds_clip(iid, e): return [(c, bx) for c, s, bx in clipc.get(iid, [])]


def evaluate(ids, methods):
    res = {m: {"옷": [0, 0], "소품": [0, 0]} for m in methods}
    for iid in ids:
        e = man[iid]; g = gt_boxes(e)
        for c, boxes in g.items():
            if not any(a >= 0.02 for _, a in boxes): continue
            grp = "옷" if c in CLOTHING else "소품"
            for m, f in methods.items():
                if f is None: continue
                if m == "이전 방식(YOLO)" and grp == "소품": continue
                pr = f(iid, e)
                res[m][grp][1] += 1
                res[m][grp][0] += any(pc == c and iou(pb, gb) >= 0.5 for pc, pb in pr for gb, _ in boxes)
    return res


def show(title, res):
    print(f"\n=== {title}")
    print(f"{'':20s}{'옷(위치까지)':>22s}{'소품(위치까지)':>22s}")
    for m, d in res.items():
        a, b = d["옷"], d["소품"]
        sa = f"{a[0]}/{a[1]} = {100 * a[0] / a[1]:.1f}%" if a[1] else "-"
        sb = f"{b[0]}/{b[1]} = {100 * b[0] / b[1]:.1f}%" if b[1] else "해당 없음"
        print(f"{m:20s}{sa:>22s}{sb:>22s}")


methods = {"이전 방식(YOLO)": preds_yolo, "v3 단독": preds_v3, "v3 + CLIP": preds_clip}
big = [e["id"] for e in man.values() if e["kind"] in ("clothing", "item")]
show(f"큰 시험: 옷/소품 사진 {len(big)}장", evaluate(big, methods))

if args.gemma and args.gemma.exists():
    key = json.loads(args.key.read_text(encoding="utf-8"))
    gem = json.loads(args.gemma.read_text(encoding="utf-8"))
    sample = [v["id"] for v in key.values() if v["kind"] in ("clothing", "item")]
    name_of = {v["id"]: n for n, v in key.items()}

    def preds_gemma(iid, e):
        w, h = e["width"], e["height"]
        out = []
        for it in gem[name_of[iid]]["items"]:
            y1, x1, y2, x2 = it["box"]
            out.append((it["label"], (x1 / 1000 * w, y1 / 1000 * h, x2 / 1000 * w, y2 / 1000 * h)))
        return out

    m2 = dict(methods); m2["Gemma"] = preds_gemma
    if args.claude and args.claude.exists():
        cla = json.loads(args.claude.read_text(encoding="utf-8"))

        def preds_claude(iid, e):
            w, h = e["width"], e["height"]
            return [(it["label"], (it["box"][1] / 1000 * w, it["box"][0] / 1000 * h, it["box"][3] / 1000 * w, it["box"][2] / 1000 * h)) for it in cla[name_of[iid]]["items"]]

        m2["Claude"] = preds_claude
    show(f"120장 표본: 옷/소품 사진 {len(sample)}장", evaluate(sample, m2))
