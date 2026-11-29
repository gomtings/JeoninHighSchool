"""
=================================================
* Project      :  DeepL Library EX
* Description  : DeepL  Library 활용
* Author       : Lee Sang Woo
* Date         : 2024-07-25
* Version      : 1.0 
===================* History *===================
*  2023-04-20 init 최초 생성...
"""
import deepl
import json

Message = str(input("번역할 문자열을 입력해 주세요 : "))
auth_key = "e1b522e9-a002-4e67-a88e-2c20b099f31c:fx"
translator = deepl.Translator(auth_key)
try:
    result = translator.translate_text(Message, source_lang=None, target_lang="EN-US")
    text = result.text # 번역 결과
    detected = result.detected_source_lang # 감지된 언어.
    print(f'번역할 언어({detected}) : {Message} -> 번역 결과 : {text} ')
except deepl.DeepLException as e:
    print(f"요청 처리에 실패했습니다: {e}")

#{'translations': [{'detected_source_language': 'KO', 'text': 'hello'}]}