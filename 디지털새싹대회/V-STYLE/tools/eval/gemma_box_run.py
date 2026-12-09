"""Gemma 4 E2B(앱과 같은 .litertlm)에게 사진 속 옷/소품의 위치(박스)까지 말하게 하고, 위치까지 맞았는지 채점할 수 있는 결과를 저장한다.
프롬프트: 13개 항목 이름과 함께 [{"label": ..., "box_2d": [ymin, xmin, ymax, xmax]}] 형식(0~1000으로 정규화한 좌표)으로 답하게 한다.
사용법: python gemma_box_run.py --model gemma-4-E2B-it.litertlm --images <블라인드 폴더> --out boxes_gemma.json [--limit N]"""
import argparse, json, re, sys, time
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
import litert_lm

NAMES = ["top", "outer", "bottom", "dress", "shoes", "bag", "hat", "eyewear", "watch", "belt", "necklace", "scarf", "glove"]
PROMPT = (
    "Detect every clothing item and accessory in this photo. Use only these labels: "
    "top (shirt, t-shirt, sweater, hoodie, blouse), outer (jacket, coat, blazer, cardigan, vest), bottom (pants, jeans, shorts, skirt), "
    "dress (one-piece dress), shoes, bag, hat (hat, cap), eyewear (glasses, sunglasses), watch (wristwatch), belt, necklace, scarf, glove. "
    "Answer with only a JSON array. Each element is {\"label\": <one of the labels>, \"box_2d\": [ymin, xmin, ymax, xmax]} "
    "with coordinates normalized to 0-1000 relative to the image size. If none of these items is visible, answer []."
)

ap = argparse.ArgumentParser()
ap.add_argument("--model", required=True)
ap.add_argument("--images", type=Path, required=True)
ap.add_argument("--out", type=Path, required=True)
ap.add_argument("--limit", type=int, default=0)
args = ap.parse_args()

engine = litert_lm.Engine(args.model, backend=litert_lm.Backend.CPU(), vision_backend=litert_lm.Backend.CPU(), max_num_images=1, max_num_tokens=2048)
files = sorted(args.images.glob("img_*.jpg"))
if args.limit:
    files = files[: args.limit]
out = {}
times = []
for i, f in enumerate(files, 1):
    t = time.perf_counter()
    conv = engine.create_conversation(max_output_tokens=400)
    try:
        reply = conv.send_message(litert_lm.Message.user([litert_lm.Content.ImageFile(str(f.resolve())), litert_lm.Content.Text(PROMPT)]))
    finally:
        conv.close()
    dt = time.perf_counter() - t; times.append(dt)
    text = reply if isinstance(reply, str) else json.dumps(reply, ensure_ascii=False)
    # 답 본문(assistant 메시지의 text)만 꺼낸다
    try:
        body = reply["content"][0]["text"] if isinstance(reply, dict) else text
    except Exception:
        body = text
    items = []
    m = re.search(r"\[.*\]", body, re.S)
    if m:
        try:
            for el in json.loads(m.group(0)):
                lab = el.get("label"); box = el.get("box_2d")
                if lab in NAMES and isinstance(box, list) and len(box) == 4:
                    items.append({"label": lab, "box": [float(v) for v in box]})
        except Exception:
            pass
    out[f.name] = {"items": items, "seconds": round(dt, 2), "raw": body[:600]}
    print(f"[{i}/{len(files)}] {f.name} {dt:.1f}s items={[(x['label'], [int(v) for v in x['box']]) for x in items][:4]}", flush=True)
    args.out.write_text(json.dumps(out, ensure_ascii=False, indent=1), encoding="utf-8")
if times:
    print(f"완료: {len(times)}장, 평균 {sum(times) / len(times):.1f}초")
