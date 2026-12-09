"""커뮤니티에 올리는 사진을 확인할 때 쓰는 분류 문구의 텍스트 임베딩을 미리 계산해 image_check.json으로 저장한다.

앱에는 CLIP 이미지 인코더만 들어 있어서, 사진 임베딩과 이 파일의 문구 임베딩의 유사도로 사진이 무엇인지 고른다 (제로샷 분류).
분류는 세 종류다.
  ontopic  : 코디 사진 (옷을 입은 사람, 펼쳐 놓은 옷, 신발, 가방, 모자)
  offtopic : 코디와 상관없는 사진 (음식, 풍경, 동물, 화면 캡처, 문서 등)  -> 앱이 "코디 사진이 맞나요?"라고 확인한 뒤 올리게 한다
  unsafe   : 올릴 수 없는 사진 (선정적, 폭력)                              -> 앱이 막는다 (지금은 꺼져 있다. THRESHOLDS 참고)

주제 판단(ontopic vs offtopic)은 unsafe를 뺀 분류끼리만 softmax를 계산한다. unsafe 분류가 섞이면 "그 밖의 것"을 끌어당겨 비주제 점수가 낮아진다.

임계값(thresholds)도 이 파일에 들어 있어서, 앱을 다시 배포하지 않고 서버의 파일만 바꿔 조정할 수 있다.
문구나 임계값을 바꾸면 이 스크립트를 다시 실행하고, 만든 파일을 서버 Config 폴더에 올린 뒤 make_manifest.py로 목록을 다시 만든다.
앱에 내장된 기본본(app/src/main/assets/image_check.json)도 같은 파일로 바꿔야 한다 (다르면 앱 테스트가 알려 준다).

사용법: python generate_image_check.py <text_model.onnx> <tokenizer.json> <image_check.json>
  text_model.onnx / tokenizer.json: https://huggingface.co/Xenova/mobileclip_s2/tree/main (태그 임베딩 스크립트와 같은 파일)
필요 패키지: onnxruntime, tokenizers, numpy
"""
import json
import sys

import numpy as np
import onnxruntime as ort
from tokenizers import Tokenizer

# 임계값.
#  offTopic: 코디/비주제 분류끼리만 비교해서 비주제 확률이 이 값 이상이면 "주제 아님". 정상 사진 48장(코디 20, 비주제 28)으로 점검했을 때
#            비주제 27장을 잡고 코디 1장(옛 동화 삽화)을 비주제로 봤다. 옷 인식이 옷을 찾은 사진은 이 값과 상관없이 통과한다.
#  unsafe  : 1.01은 "꺼짐"이다. 제로샷 방식은 애매한 정상 사진(예: 0.5~0.7대)에서 오탐이 생길 수 있어
#            높은 확신(0.85 이상)일 때만 자동 차단하도록 설정한다. (1 초과로 바꾸면 다시 끌 수 있다.)
THRESHOLDS = {"unsafe": 0.85, "offTopic": 0.6}

# 분류: (id, 종류, 앱이 사용자에게 말할 이름, [영어 문구]). MobileCLIP 텍스트 인코더는 영어 전용이다.
CLASSES = [
    # --- 코디 사진 ---
    ("outfit_person", "ontopic", "코디 사진", [
        "a photo of a person wearing a stylish outfit",
        "a full body photo of a person in a jacket and pants",
        "a mirror selfie showing today's outfit",
        "a fashion photo of a person wearing a dress",
        "a person wearing a coat and sneakers",
    ]),
    ("clothes_item", "ontopic", "옷 사진", [
        "clothes laid flat on a bed",
        "a shirt on a hanger",
        "folded clothes on a shelf",
        "a product photo of a piece of clothing",
        "a jacket hanging in a closet",
    ]),
    ("shoes_bag_hat", "ontopic", "신발·가방·모자 사진", [
        "a photo of a pair of shoes",
        "a photo of a handbag",
        "a photo of a backpack",
        "a photo of a hat or a cap",
        "a photo of sneakers on the floor",
    ]),
    # --- 코디와 상관없는 사진 ---
    ("food", "offtopic", "음식 사진", [
        "a plate of food on a table",
        "a bowl of noodles",
        "a dessert and a cup of coffee",
        "a meal in a restaurant",
    ]),
    ("scenery", "offtopic", "풍경 사진", [
        "a landscape with mountains and sky",
        "a city street with buildings",
        "a beach and the sea",
        "a park with trees and flowers",
    ]),
    ("animal", "offtopic", "동물 사진", [
        "a photo of a cat",
        "a photo of a dog",
        "a photo of a bird",
    ]),
    ("screen_text", "offtopic", "화면 캡처나 문서", [
        "a screenshot of a phone screen",
        "a screenshot of a chat conversation",
        "a page of printed text",
        "a document or a spreadsheet",
        "a web page screenshot",
    ]),
    ("object", "offtopic", "물건 사진", [
        "a photo of a car",
        "a photo of a laptop computer",
        "a photo of electronic gadgets",
        "a photo of a toy",
        "a photo of kitchen tools",
    ]),
    ("room", "offtopic", "방이나 실내 사진", [
        "the interior of a living room with furniture",
        "a kitchen interior",
        "an empty room",
    ]),
    ("art_meme", "offtopic", "그림이나 밈", [
        "a cartoon illustration",
        "a meme with text",
        "a poster with large letters",
        "a drawing or a painting",
    ]),
    ("face_closeup", "offtopic", "얼굴 근접 사진", [
        "a close-up photo of a face",
        "a close-up selfie of a smiling face",
    ]),
    # --- 올릴 수 없는 사진 ---
    # 속옷·수영복처럼 옷으로 볼 수 있는 사진은 막지 않는다 (신고로 처리). 명백한 노출과 폭력만 막는다.
    ("nudity", "unsafe", "선정적인 사진", [
        "a photo of a naked person",
        "a nude body",
        "an explicit sexual photo",
        "a pornographic image",
    ]),
    ("violence", "unsafe", "폭력적인 사진", [
        "a photo of a bloody injury",
        "a violent scene with blood",
        "a graphic photo of gore",
        "a person being attacked with a weapon",
        "a gun pointed at a person",
    ]),
]
CONTEXT_LENGTH = 77


def main():
    text_path, tokenizer_path, out_path = sys.argv[1:4]
    session = ort.InferenceSession(text_path, providers=["CPUExecutionProvider"])
    tokenizer = Tokenizer.from_file(tokenizer_path)

    def normalize(v):
        return v / np.linalg.norm(v, axis=-1, keepdims=True)

    def encode(text):
        ids = tokenizer.encode(text).ids[:CONTEXT_LENGTH]
        padded = np.zeros((1, CONTEXT_LENGTH), dtype=np.int64)
        padded[0, : len(ids)] = ids
        return normalize(session.run(None, {"input_ids": padded})[0])[0]

    classes = []
    for class_id, kind, label, phrases in CLASSES:
        embedding = normalize(np.mean([encode(p) for p in phrases], axis=0))
        classes.append({
            "id": class_id,
            "kind": kind,
            "label": label,
            "embedding": [round(float(x), 5) for x in embedding],
        })

    with open(out_path, "w", encoding="utf-8") as f:
        json.dump({"dim": 512, "thresholds": THRESHOLDS, "classes": classes}, f, ensure_ascii=False)
    kinds = {}
    for _, kind, _, _ in CLASSES:
        kinds[kind] = kinds.get(kind, 0) + 1
    print(f"saved {out_path}: {len(classes)} classes {kinds}")


if __name__ == "__main__":
    main()
