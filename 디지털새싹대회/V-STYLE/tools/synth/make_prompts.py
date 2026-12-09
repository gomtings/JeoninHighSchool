"""나노바나나(Gemini 이미지 생성)용 프롬프트를 조건 조합으로 만든다. 학습용 합성 이미지 시험(약한 소품 클래스 보강).
각 프롬프트 = [클래스 장면] + [구도] + [피사체 크기] + [조명] + [카메라 품질] + [배경] + [잘림/가려짐] + 공통 꼬리말.
결과: out/prompts_<클래스>.jsonl, .csv (id, kind, 조건 메타, prompt). 메타는 나중에 조건별 라벨 정확도/성능을 볼 때 쓴다.
사용법: python make_prompts.py --cls glove --n 300 --negatives 60 --seed 1"""
import argparse
import csv
import json
import random
from pathlib import Path

CLASSES = {
    "glove": {
        "subjects": ["a person wearing {c} gloves on both hands", "a person wearing a pair of {c} gloves holding a coffee cup", "a hand in a {c} glove holding a smartphone",
                     "a cyclist with {c} cycling gloves on the handlebars", "a person in winter clothes wearing {c} knitted gloves", "a pair of {c} leather gloves lying on a table",
                     "a worker in {c} work gloves holding a tool", "a child wearing {c} mittens playing in the snow", "one {c} glove dropped on the ground"],
        "colors": ["black", "gray", "brown", "red", "navy", "beige", "white", "green", "mustard"],
        "negatives": ["bare hands holding a coffee cup, no gloves", "hands in the pockets of a winter coat, no gloves visible", "a hand holding a phone, bare skin, no gloves",
                      "a person with bare hands and nail polish"],
    },
    "scarf": {
        "subjects": ["a person wearing a {c} scarf wrapped around the neck", "a person wearing a long {c} knitted scarf with a winter coat", "a woman with a {c} silk scarf tied at the neck",
                     "a {c} scarf draped over a chair", "a person with a {c} muffler walking outdoors", "a {c} patterned scarf tied on a handbag handle",
                     "a person wearing a {c} scarf over the head"],
        "colors": ["red", "gray", "beige", "navy", "plaid", "black", "green", "pink", "striped"],
        "negatives": ["a person in a coat with an open collar, no scarf", "a hoodie with the hood around the neck, no scarf", "a towel on the shoulder, not a scarf"],
    },
    "belt": {
        "subjects": ["a person wearing jeans with a {c} belt clearly visible at the waist", "a man in a shirt tucked into trousers with a {c} leather belt",
                     "a {c} belt around the waist of a dress", "a {c} belt lying coiled on a wooden table", "a person bending over, a {c} belt visible at the waist",
                     "a {c} belt hanging on a closet hook"],
        "colors": ["black", "brown", "tan", "navy", "white", "red", "woven fabric"],
        "negatives": ["a person in jeans with no belt, empty belt loops", "a person in a long sweater that covers the waist, no belt visible", "a leather strap of a bag, not a belt"],
    },
    "necklace": {
        "subjects": ["a person wearing a thin {c} chain necklace", "a woman wearing a {c} pendant necklace with a collared shirt", "a person wearing a {c} beaded necklace outdoors",
                     "a {c} necklace laid on a table", "a person wearing a layered {c} necklace and a t-shirt", "a man wearing a {c} chain necklace over a hoodie"],
        "colors": ["gold", "silver", "pearl", "black cord", "turquoise bead", "rose gold"],
        "negatives": ["a person's bare neck and collarbone, no jewelry", "a person with a headphone cord around the neck, not a necklace", "a lanyard with an ID card, not a necklace"],
    },
    "watch": {
        "subjects": ["a wrist wearing a {c} wristwatch while holding a coffee cup", "a person checking a {c} wristwatch", "a hand typing on a laptop with a {c} watch on the wrist",
                     "a {c} smartwatch on a wrist during exercise", "a {c} wristwatch lying on a table", "a person pulling a jacket sleeve up to show a {c} watch"],
        "colors": ["silver", "black", "gold", "brown leather-strap", "white", "green"],
        "negatives": ["a bare wrist, no watch", "a wrist with a thin bracelet, not a watch", "a hand holding a phone, no watch on the wrist"],
    },
}

COMPOSITIONS = ["eye-level frontal view", "slightly high angle looking down", "low angle from below", "three-quarter side view", "side profile", "view from behind",
                "over-the-shoulder shot", "first-person point of view", "overhead top-down view", "candid snapshot taken while walking", "mirror selfie", "tilted camera, dutch angle"]
SIZES = [("large, the item fills about 30-50% of the frame", "large"), ("medium, the item fills about 10-20% of the frame", "medium"),
         ("small, the item is only about 2-5% of the frame, far from the camera", "small"), ("very small, the item is under 2% of the frame in a wide street scene", "tiny")]
SIZE_W = [0.2, 0.35, 0.3, 0.15]
LIGHTING = ["strong backlight with sun behind the subject and lens flare", "harsh midday sun with deep shadows", "dim indoor lighting", "evening golden hour, warm light",
            "night scene lit by street lamps", "overcast soft light", "mixed colored shop lighting", "fluorescent office light, slightly greenish", "flash photography with hard shadows",
            "window light with silhouette-like contrast"]
QUALITY = ["shot on an ordinary smartphone, slight motion blur", "smartphone photo with visible sensor noise and grain in the shadows", "slightly out of focus, handheld",
           "overexposed highlights, washed out", "underexposed and grainy", "JPEG compression artifacts, low resolution look", "wide-angle phone lens with slight distortion",
           "sharp phone photo, natural colors"]
BACKGROUNDS = ["a cluttered bedroom with clothes and bags around", "a busy subway platform with crowds", "a messy desk with papers and cups", "a crowded street market",
               "a cafe with many people and objects", "a park with trees and strangers in the background", "a cluttered closet", "a living room with furniture and toys",
               "a city sidewalk with traffic", "a school hallway with lockers and students", "a plain wall", "a kitchen counter with dishes"]
OCCLUSION = [("the item is partly cut off by the edge of the frame", "cropped"), ("the item is partly hidden behind another object or hand", "occluded"),
             ("the whole item is fully visible", "full"), ("the whole item is fully visible", "full"), ("the whole item is fully visible", "full")]
TAIL = ("Photographed with an ordinary smartphone camera by a non-professional, a casual unposed snapshot: phone-camera look, deep depth of field with no artificial background blur or bokeh, slightly imperfect framing, natural phone image processing. Not a studio, stock, or advertisement photo, not an illustration or 3D render. No text, no watermark, no logos, no borders, no collage. ")
TAIL_POS = "The target item must be a real, anatomically correct, clearly recognizable object of its type."


def build(cls, rng, negative=False):
    d = CLASSES[cls]
    comp = rng.choice(COMPOSITIONS)
    size, sk = rng.choices(SIZES, SIZE_W)[0]
    light = rng.choice(LIGHTING)
    q = rng.choice(QUALITY)
    bg = rng.choice(BACKGROUNDS)
    occ, ok = rng.choice(OCCLUSION)
    if negative:
        subj, color = rng.choice(d["negatives"]), ""
        body = f"{subj}. {comp}. {light}. {q}. Background: {bg}. Make sure there is NO {cls} anywhere in the image. "
        meta = dict(size="none", occlusion="none")
    else:
        color = rng.choice(d["colors"])
        subj = rng.choice(d["subjects"]).format(c=color)
        body = f"{subj}. {comp}. Item size: {size}. {light}. {q}. Background: {bg}. {occ[0].upper() + occ[1:]}. "
        meta = dict(size=sk, occlusion=ok)
    meta.update(comp=comp, light=light, quality=q, background=bg, color=color)
    return meta, body + TAIL + ('' if negative else TAIL_POS)


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--cls", required=True, choices=list(CLASSES))
    ap.add_argument("--n", type=int, default=300)
    ap.add_argument("--negatives", type=int, default=0, help="대상 소품이 없는 비슷한 장면(오탐 억제용) 수")
    ap.add_argument("--seed", type=int, default=1)
    ap.add_argument("--out", type=Path, default=Path(__file__).parent / "out")
    a = ap.parse_args()
    rng = random.Random(a.seed)
    a.out.mkdir(exist_ok=True)
    rows, seen = [], set()
    for neg, n in ((False, a.n), (True, a.negatives)):
        count = 0
        while count < n:
            meta, prompt = build(a.cls, rng, neg)
            if prompt in seen:
                continue
            seen.add(prompt)
            count += 1
            rows.append(dict(id=f"{a.cls}_{len(rows):04d}", cls=a.cls, kind="negative" if neg else "positive", prompt=prompt, **meta))
    (a.out / f"prompts_{a.cls}.jsonl").write_text("\n".join(json.dumps(r, ensure_ascii=False) for r in rows), encoding="utf-8")
    with open(a.out / f"prompts_{a.cls}.csv", "w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=list(rows[0]))
        w.writeheader()
        w.writerows(rows)
    print(f"{len(rows)}개 저장: {a.out}")
    for r in (rows[0], rows[-1]):
        print("\n" + r["id"], r["kind"], "\n" + r["prompt"])
