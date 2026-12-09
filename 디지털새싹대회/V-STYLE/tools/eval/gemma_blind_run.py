"""Gemma 4 E2B(앱과 같은 gemma-4-E2B-it.litertlm)를 LiteRT-LM Python 으로 돌려, llm_blind_eval.py make 가 만든 블라인드 사진 폴더에
"이 사진에 13개 항목 중 무엇이 보이는가"를 묻고 답 파일(`img_001 top bottom` 형식)과 사진별 시간을 저장한다. 채점은 llm_blind_eval.py score.
litert-lm 은 Python 3.10에서 경고가 나온다(곧 지원 종료). 가상환경에 설치해서 쓴다: python -m venv v && v/Scripts/pip install litert-lm
사용법: python gemma_blind_run.py --model gemma-4-E2B-it.litertlm --images <폴더> --out answers_gemma.txt [--limit N]"""
import argparse, json, re, sys, time
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
import litert_lm

NAMES = ["top", "outer", "bottom", "dress", "shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove"]
PROMPT = (
    "Look at this photo and list which of these clothing items and accessories are visible. "
    "Items: top (shirt, t-shirt, sweater, hoodie, blouse), outer (jacket, coat, blazer, cardigan, vest), "
    "bottom (pants, jeans, shorts, skirt), dress (one-piece dress), shoes, bag, hat (hat, cap), eyewear (glasses, sunglasses), "
    "watch (wristwatch), belt, necklace, scarf, glove. "
    "Answer with only a JSON array of item names from this list, for example [\"top\", \"bottom\", \"shoes\"]. "
    "If none of these items is visible, answer []."
)

ap = argparse.ArgumentParser()
ap.add_argument("--model", required=True)
ap.add_argument("--images", type=Path, required=True)
ap.add_argument("--out", type=Path, required=True)
ap.add_argument("--limit", type=int, default=0)
ap.add_argument("--threads", type=int, default=None)
args = ap.parse_args()

t0 = time.perf_counter()
engine = litert_lm.Engine(
    args.model,
    backend=litert_lm.Backend.CPU(thread_count=args.threads) if args.threads else litert_lm.Backend.CPU(),
    vision_backend=litert_lm.Backend.CPU(),
    max_num_images=1,
    max_num_tokens=2048,
)
print(f"엔진 준비 {time.perf_counter() - t0:.1f}초", flush=True)

files = sorted(args.images.glob("img_*.jpg"))
if args.limit:
    files = files[: args.limit]
lines, times, raw_log = [], [], []
for i, f in enumerate(files, 1):
    t = time.perf_counter()
    conv = engine.create_conversation(max_output_tokens=96)
    try:
        msg = litert_lm.Message.user([litert_lm.Content.ImageFile(str(f.resolve())), litert_lm.Content.Text(PROMPT)])
        reply = conv.send_message(msg)
    finally:
        conv.close()
    dt = time.perf_counter() - t
    text = json.dumps(reply, ensure_ascii=False) if not isinstance(reply, str) else reply
    m = re.search(r"\[[^\]]*\]", text.replace("\\\"", "\""))
    items = []
    if m:
        try:
            items = [x for x in json.loads(m.group(0)) if x in NAMES]
        except Exception:
            items = [x for x in re.findall(r"[a-z]+", m.group(0)) if x in NAMES]
    lines.append(f"{f.stem} " + (" ".join(dict.fromkeys(items)) if items else "none"))
    times.append(dt)
    raw_log.append({"image": f.name, "seconds": round(dt, 2), "reply": text[:300]})
    print(f"[{i}/{len(files)}] {f.name} {dt:.1f}s -> {lines[-1].split(' ', 1)[1]}   (raw: {text[:80]!r})", flush=True)
    args.out.write_text("\n".join(lines) + "\n", encoding="utf-8")
args.out.with_suffix(".log.json").write_text(json.dumps(raw_log, ensure_ascii=False, indent=1), encoding="utf-8")
if times:
    s = sorted(times)
    print(f"완료: {len(times)}장, 평균 {sum(times) / len(times):.1f}초, 중앙값 {s[len(s) // 2]:.1f}초, 최대 {s[-1]:.1f}초")
