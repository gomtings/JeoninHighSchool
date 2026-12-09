"""개선한 앱(옷과 함께 소품 박스 최대 3개)을 파이썬으로 재현해 이전 앱 흐름과 같은 사진에서 비교한다.
앱 흐름: v3 검출 -> 옷은 CLIP 박스 확인/원피스·아우터 재판정 -> 프레임 판정(일반 물체 0.9 이상이면 옷 버림) -> 소품 박스(점수 순 최대 3개)를 CLIP이 종류 선택(0.6 이상, '없음' 제외).
  이전 앱: 옷이 보이면 소품을 내지 않고, 소품은 점수 최고 하나만.  새 앱: 옷이 보여도 소품 박스 최대 3개.
지표: (1) 재현율(사진, 항목 종류) 위치 무관 (2) 위치까지(같은 종류 박스 IoU 0.5 이상, 정답 박스 면적 2% 이상인 쌍) (3) 항목 없는 사진 오탐.
사용법: python new_app_eval.py --key llm_blind/key.json"""
import sys, re, json
from pathlib import Path
src = (Path(__file__).parent / "pipeline_variants.py").read_text(encoding="utf-8")
head = src[: src.index("def run(")]
g = {"__name__": "pv", "__file__": str(Path(__file__).parent / "pipeline_variants.py")}
exec(compile(head, "pipeline_variants_head", "exec"), g)
globals().update({k: v for k, v in g.items() if not k.startswith("__")})

MAXACC = 3


def predict(im, new):
    """-> [(class, box or None)]"""
    best = {}
    for c in im.clothing:
        notc, recat = im.garment(c)
        if notc >= 0.7: continue
        cat = recat or c; s, bx = im.clothing[c]
        if cat not in best or s > best[cat][0]: best[cat] = (s, bx)
    visible = {} if (best and im.frame()[1] >= 0.9) else best
    out = [(c, bx) for c, (s, bx) in visible.items()]
    if not new and visible: return out
    n = MAXACC if new else 1
    labels = set()
    if im.acc:
        for i in range(min(n, len(im.acc))):
            lab = im.accbox(i)[0]
            if lab in LABEL_TO_CLASS and lab not in labels:
                labels.add(lab); out.append((LABEL_TO_CLASS[lab], im.acc[i][2]))
    elif not visible:
        lab = im.frame()[0]
        if lab in LABEL_TO_CLASS: out.append((LABEL_TO_CLASS[lab], None))
    return out


def iou_(a, b): return iou(a, b)


def run_set(name, ids):
    imgs = [Img(i) for i in ids]
    R = {}
    for new in (False, True):
        pres = {"옷": [0, 0], "소품": [0, 0]}; pos = {"옷": [0, 0], "소품": [0, 0]}; neg = [0, 0]; claims = 0
        for im in imgs:
            e = man[im.id]; pr = predict(im, new)
            if e["kind"] in ("negative", "negative_hard"):
                neg[1] += 1; neg[0] += bool(pr); continue
            if e["kind"] not in ("clothing", "item"): continue
            gts = {}
            w, h = e["width"], e["height"]
            for b in e["boxes"]:
                c = OI.get(b["cls"])
                if c: gts.setdefault(c, []).append(((b["xmin"] * w, b["ymin"] * h, b["xmax"] * w, b["ymax"] * h), b["area"]))
            pc = {c for c, _ in pr}; claims += len(pc - set(gts))
            for c, bl in gts.items():
                grp = "옷" if c in CLOTHING else "소품"
                pres[grp][1] += 1; pres[grp][0] += c in pc
                if any(a >= 0.02 for _, a in bl):
                    pos[grp][1] += 1
                    pos[grp][0] += any(c2 == c and bx is not None and iou(bx, gb) >= 0.5 for c2, bx in pr for gb, _ in bl)
        R["new" if new else "old"] = {"pres": pres, "pos": pos, "neg": neg, "claims": claims}
    print(f"\n=== {name}: 사진 {len(ids)}장")
    for k, lab in (("old", "이전 앱 흐름"), ("new", "개선한 앱")):
        r = R[k]
        f = lambda d: f"{d[0]}/{d[1]}={100*d[0]/max(d[1],1):.1f}%"
        tp = [r['pos']['옷'][0] + r['pos']['소품'][0], r['pos']['옷'][1] + r['pos']['소품'][1]]
        tr = [r['pres']['옷'][0] + r['pres']['소품'][0], r['pres']['옷'][1] + r['pres']['소품'][1]]
        print(f"{lab}: 재현율 옷 {f(r['pres']['옷'])} 소품 {f(r['pres']['소품'])} 합 {f(tr)} | 위치까지 옷 {f(r['pos']['옷'])} 소품 {f(r['pos']['소품'])} 합 {f(tp)} | 빈 장면 오탐 {r['neg'][0]}/{r['neg'][1]} | 정답 외 주장 {r['claims']}", flush=True)
    return R

if __name__ == "__main__":
    out = {}
    out["A"] = run_set("A 블라인드 120장", sample_a)
    big = [e["id"] for e in man.values() if e["kind"] in ("clothing", "item", "negative", "negative_hard")]
    out["big"] = run_set("큰 시험(전체)", big)
    Path(__file__).with_name("new_app_eval_result.json").write_text(json.dumps(out, ensure_ascii=False), encoding="utf-8")
