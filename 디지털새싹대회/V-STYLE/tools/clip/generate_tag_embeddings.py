"""앱이 옷 이미지에 붙일 태그 후보의 텍스트 임베딩을 미리 계산해 JSON으로 저장한다.

앱에는 CLIP 이미지 인코더만 들어 있고(텍스트 인코더는 용량이 커서 제외), 옷 이미지 임베딩과 이 파일의
태그 임베딩의 코사인 유사도로 태그를 고른다. 태그 후보를 바꾸면 이 스크립트를 다시 실행하고, 만든 파일을 서버(Models 폴더)에 올린 뒤
ClipResources.kt의 크기와 SHA-256을 함께 고친다 (모델 파일과 임베딩 파일은 한 묶음이다).

사용법: python generate_tag_embeddings.py <text_model.onnx> <tokenizer.json> <태그_출력.json> [<품목_출력.json>]
  품목 출력(신발/가방/모자 분류용)을 주면 clip_item_embeddings.json도 함께 만든다.
  text_model.onnx / tokenizer.json: https://huggingface.co/Xenova/mobileclip_s2/tree/main
필요 패키지: onnxruntime, tokenizers, numpy
"""
import json
import sys

import numpy as np
import onnxruntime as ort
from tokenizers import Tokenizer

# 그룹 -> [(앱에 표시할 한글 태그, 영어 설명)]. MobileCLIP 텍스트 인코더는 영어 전용이다.
TAGS = {
    "pattern": [
        ("무지", "plain solid-colored without any pattern"),
        ("스트라이프", "striped"),
        ("체크", "plaid checkered"),
        ("꽃무늬", "floral print"),
        ("도트", "polka dot"),
        ("프린트/로고", "graphic print logo"),
    ],
    "material": [
        ("데님", "denim"),
        ("니트", "knitted"),
        ("가죽", "leather"),
        ("면", "cotton"),
        ("패딩", "puffer padded"),
        ("플리스", "fleece"),
        ("린넨", "linen"),
        ("코듀로이", "corduroy"),
        ("울/트위드", "wool tweed"),
    ],
    "style": [
        ("캐주얼", "casual"),
        ("포멀", "formal business"),
        ("스포티", "sporty athletic"),
        ("스트리트", "streetwear"),
        ("미니멀", "minimalist simple"),
        ("빈티지", "vintage retro"),
    ],
}
# 색 후보: (앱에 표시할 이름, 영어). 앱은 옷 이미지와 가장 가까운 색을 픽셀 판단의 보조 의견으로 쓴다.
# 오렌지/퍼플/핑크는 앱(ColorFusion)이 코디 규칙표의 큰 분류(브라운, 퍼플/핑크)로 바꿔 쓴다.
COLORS = [
    ("블랙", "black"),
    ("화이트", "white"),
    ("그레이", "gray"),
    ("브라운", "brown"),
    ("베이지", "beige"),
    ("오렌지", "orange"),
    ("레드", "red"),
    ("옐로우", "yellow"),
    ("그린", "green"),
    ("네이비", "navy blue"),
    ("블루", "bright blue"),
    ("퍼플", "purple"),
    ("핑크", "pink"),
]
# 신발/가방/모자 분류 후보: (표시 이름, 카테고리, 계절, 영어 설명). YOLO(DeepFashion2)가 옷을 못 찾을 때 쓴다.
ITEMS = [
    ("운동화", "신발", "사계절", "sneakers"),
    ("구두", "신발", "사계절", "closed-toe high heels, pumps or dress shoes"),
    ("부츠", "신발", "겨울/봄가을", "boots"),
    ("샌들/슬리퍼", "신발", "여름", "sandals, slippers or flip flops"),
    ("가방 (핸드백)", "액세서리", "사계절", "handbag"),
    ("가방 (백팩)", "액세서리", "사계절", "backpack"),
    ("모자", "액세서리", "사계절", "baseball cap or hat"),
    ("안경/선글라스", "액세서리", "사계절", "eyeglasses or sunglasses"),
    ("시계", "액세서리", "사계절", "wristwatch"),
    ("벨트", "액세서리", "사계절", "belt"),
    ("목걸이", "액세서리", "사계절", "necklace"),
    ("귀걸이", "액세서리", "사계절", "earrings"),
    ("목도리/스카프", "액세서리", "겨울", "scarf or muffler"),
    ("장갑", "액세서리", "겨울", "gloves"),
    ("비니", "액세서리", "겨울", "knit beanie"),
]
# 품목 사진에 맞춘 문구. 옷용 TEMPLATES("... clothing")는 신발/가방/액세서리에 어색해서 따로 둔다. 여러 문구의 평균을 쓴다.
ITEM_TEMPLATES = [
    "a photo of {}",
    "a product photo of {} on a white background",
    "a close-up photo of {}",
    "a photo of a person wearing {}",
    "a cutout image of {}",
    "{} held in a hand",
]
FURNITURE_PHRASE = "furniture such as a chair or table"
# "아무것도 아님" 후보: 이 중 하나가 가장 가까우면 품목이 아니라고 본다 (방, 바닥, 옷 등)
NOT_ITEMS = [
    "an empty room",
    "a floor or carpet",
    "a wall or ceiling",
    "a person face",
    FURNITURE_PHRASE,
    "a shirt or pants or jacket",
    "a landscape or building",
    "a hand",
    # 사람이 입고 있는 옷. 후드가 큰 후디가 백팩으로 보이는 오탐을 막는다. (품목 사진이 아니라 착용 장면이다)
    "a person wearing a hoodie or sweatshirt",
    "a person wearing a jacket or coat",
    "a person sitting at a desk",
    "a close-up of a person's upper body",
]
# 옷과 무관한 일반 물체/장면. 이 후보가 없으면 강아지, 병, 그릇 같은 것이 가장 비슷한 소품(부츠, 벨트 등)으로 분류된다.
# 완성된 장면 설명이라 품목용 템플릿(ITEM_TEMPLATES)으로 임베딩한다.
NOT_ITEMS_OBJECTS = [
    "a dog or cat or other animal",
    "a bottle or can or a cup of drink",
    "food on a plate",
    "a phone or tablet or computer or remote control",
    "a car or truck or motorcycle on a street",
    "a bowl or pot or kitchenware",
    "a tree or flowers or plants",
    "a waterfall or mountain or sea or sky",
    "a house or building or bridge",
    "a toy or tool or box or machine",
    "a book or paper or a poster with text",
    "a painting or drawing or illustration",
    "a musical instrument",
    "a bicycle or sports equipment",
    "a bird or fish or insect",
    "a close-up of a wooden table or floor surface",
]
TEMPLATES = [
    "a photo of {} clothing",
    "a product photo of {} clothes",
    "a cutout image of a {} garment",
]
# 옷 종류 재판정: YOLO(DeepFashion2)는 재킷/코트를 긴팔 상의로 자주 착각한다 (평가 세트에서 아우터 재현율 43%).
# 검출 상자를 잘라 "아우터 쪽인지 상의 쪽인지"를 CLIP으로 한 번 더 본다. 앱은 두 임베딩의 코사인 유사도로 판정한다 (tools/eval/crosscheck_clothing.py 와 같은 값).
GARMENT_OUTER = ["a jacket", "a coat", "a blazer", "a cardigan", "a puffer jacket", "a windbreaker", "a trench coat"]
GARMENT_TOP = ["a shirt", "a t-shirt", "a sweater", "a sweatshirt", "a hoodie", "a blouse", "a knit top"]
# 원피스: 검출기가 원피스/아우터로 찾은 박스를 CLIP이 다시 갈라 줄 때 쓴다 (코트형 원피스 등). tools/eval/dress_outer_clip_eval.py 로 평가.
GARMENT_DRESS = ["a dress", "a one-piece dress", "a long dress", "a mini dress"]
GARMENT_TEMPLATES = [
    "a photo of {}",
    "a product photo of {} on a white background",
    "a photo of a person wearing {}",
    "a cutout image of {}",
]
# 옷 세부 종류: 검출기는 상의/아우터/하의/원피스만 구분하므로, 오려 낸 옷을 CLIP으로 한 번 더 보고 앱의 세부 이름을 붙인다.
# (이름, 계절, 영어 설명들). 평가(tools/eval 의 시험): 하의 세 가지는 Open Images 정답으로 88%, 상의 반팔/긴팔은 Fashionpedia 소매 라벨로 90%였고,
# 확신도 0.7 이상만 쓰면 각각 90%(93% 적용), 96%(91% 적용)였다. 민소매는 평가 표본이 2개뿐이라 넣지 않았다.
SUBTYPES = {
    "top": [
        ("반팔 상의 / 티셔츠", "여름", ["a short-sleeve t-shirt", "a short sleeve shirt"]),
        ("긴팔 상의 / 셔츠", "봄/가을", ["a long-sleeve shirt", "a long sleeve sweater"]),
    ],
    "bottom": [
        ("반바지", "여름", ["shorts", "short pants"]),
        ("슬랙스 / 팬츠 / 청바지", "사계절", ["long pants", "trousers", "jeans"]),
        ("스커트", "사계절", ["a skirt", "a mini skirt", "a long skirt"]),
    ],
}
CONTEXT_LENGTH = 77

text_path, tokenizer_path, out_path = sys.argv[1:4]
items_out_path = sys.argv[4] if len(sys.argv) > 4 else None
session = ort.InferenceSession(text_path, providers=["CPUExecutionProvider"])
tokenizer = Tokenizer.from_file(tokenizer_path)


def normalize(v):
    return v / np.linalg.norm(v, axis=-1, keepdims=True)


def encode(text):
    ids = tokenizer.encode(text).ids[:CONTEXT_LENGTH]
    padded = np.zeros((1, CONTEXT_LENGTH), dtype=np.int64)
    padded[0, : len(ids)] = ids
    return normalize(session.run(None, {"input_ids": padded})[0])[0]


groups = {}
for group, tags in TAGS.items():
    entries = []
    for korean, english in tags:
        embedding = normalize(np.mean([encode(t.format(english)) for t in TEMPLATES], axis=0))
        entries.append({"label": korean, "embedding": [round(float(x), 5) for x in embedding]})
    groups[group] = entries

# 색은 groups 밖의 "colors"에 둔다. 예전 앱은 이 키를 몰라서 무시하고, 색 이름이 태그로 붙지 않는다.
colors = [
    {"label": korean, "embedding": [round(float(x), 5) for x in normalize(np.mean([encode(t.format(english)) for t in TEMPLATES], axis=0))]}
    for korean, english in COLORS
]

with open(out_path, "w", encoding="utf-8") as f:
    json.dump({"dim": 512, "groups": groups, "colors": colors}, f, ensure_ascii=False)
print(f"saved {out_path}: {sum(len(v) for v in groups.values())} tags + {len(colors)} colors")

if items_out_path:
    def embed_group(phrases, templates):
        v = normalize(np.mean([encode(t.format(p)) for p in phrases for t in templates], axis=0))
        return [round(float(x), 5) for x in v]

    def embed_phrase(phrase, templates):
        return [round(float(x), 5) for x in normalize(np.mean([encode(t.format(phrase)) for t in templates], axis=0))]

    entries = [
        {"label": label, "category": category, "season": season, "none": False, "embedding": embed_phrase(english, ITEM_TEMPLATES)}
        for label, category, season, english in ITEMS
    ]
    # "아무것도 아님" 문구는 이미 완성된 장면 설명이라 옷용 템플릿을 그대로 쓴다 (기존 보정값 유지)
    # "furniture": 의자/탁자. 옷 박스를 잘라서 이 후보와 "object" 후보에 확률이 몰리면 그 박스는 옷이 아닌 것으로 본다 (앱의 박스별 물체 거르기).
    # 프레임 전체에는 쓰지 않는다 (책상 위에 놓은 옷 사진까지 버리게 된다). 옛 앱은 이 키를 무시한다.
    entries += [
        {"label": "", "category": "", "season": "", "none": True, "embedding": embed_phrase(p, TEMPLATES), **({"furniture": True} if p == FURNITURE_PHRASE else {})}
        for p in NOT_ITEMS
    ]
    # "object": 옷이 아닌 일반 물체/자연 사진. 앱은 이것이 확실하면 YOLO의 옷 검출도 오탐으로 본다. 옛 앱은 이 키를 무시한다.
    entries += [
        {"label": "", "category": "", "season": "", "none": True, "object": True, "embedding": embed_phrase(p, ITEM_TEMPLATES)}
        for p in NOT_ITEMS_OBJECTS
    ]
    garments = {
        "outer": embed_group(GARMENT_OUTER, GARMENT_TEMPLATES),
        "top": embed_group(GARMENT_TOP, GARMENT_TEMPLATES),
        "dress": embed_group(GARMENT_DRESS, GARMENT_TEMPLATES),
    }
    subtypes = {
        group: [{"label": label, "season": season, "embedding": embed_group(phrases, GARMENT_TEMPLATES)} for label, season, phrases in entries_]
        for group, entries_ in SUBTYPES.items()
    }
    with open(items_out_path, "w", encoding="utf-8") as f:
        json.dump({"dim": 512, "items": entries, "garments": garments, "subtypes": subtypes}, f, ensure_ascii=False)
    print(f"saved {items_out_path}: {len(ITEMS)} items + {len(NOT_ITEMS)} + {len(NOT_ITEMS_OBJECTS)} not-item prompts")
