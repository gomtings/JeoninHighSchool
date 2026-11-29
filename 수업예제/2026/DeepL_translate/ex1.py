"""
=================================================
* Project      :  DeepL API EX
* Description  : DeepL  API 를 활용한 번역기 앱
* Author       : Lee Sang Woo
* Date         : 2024-07-23
* Version      : 1.0 
===================* History *===================
*  2023-04-20 init 최초 생성...
"""
import requests
import json
import requests
import json
Message = str(input("번역할 문자열을 입력해 주세요 : "))
url_for_deepl = 'https://api-free.deepl.com/v2/translate'
auth_key = 'e1b522e9-a002-4e67-a88e-2c20b099f31c:fx'
headers = {'Authorization': f'DeepL-Auth-Key {auth_key}'}
params = {'text' : Message, 'source_lang' : 'KO', "target_lang": 'EN' }
result = requests.post(url_for_deepl, headers=headers, data=params, verify=True)
if result.status_code == 200:
    print("요청이 성공적으로 처리되었습니다.")
    response_body = result.json()
    text = response_body['translations'][0]['text']
    detected = response_body['translations'][0]['detected_source_language']
    print(f'번역할 언어({detected}) : {Message} -> 번역 결과 : {text} ')
else:
    print(f"요청 처리에 실패했습니다. 상태 코드: {result.status_code}")

#{'translations': [{'detected_source_language': 'KO', 'text': 'hello'}]}