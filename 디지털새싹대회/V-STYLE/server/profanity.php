<?php
// 비속어 사전. 앱도 같은 사전을 쓴다 (앱에 내장된 app/src/main/assets/profanity.json은 이 파일과 같아야 하며, 다르면 앱 테스트가 실패한다).
// 서버는 ../Config/profanity.json이 있으면 그것을 먼저 읽는다. 그 파일은 앱이 resources.json을 통해 자동으로 내려받는 사전이라,
// 한 파일만 올리면 서버와 앱이 같은 사전을 쓴다. 없으면 이 폴더의 profanity.json을 쓴다.
// index.html의 목록을 옮겨 왔고, 숫자 '18' 단독은 "18도", "18일" 같은 정상 문장을 막아서 뺐다.
//   general   : 경고 1.0점
//   immediate : 경고 1.5점 (공백·기호를 지운 문장에서 찾는다)
if (!defined('STYLE_API')) { http_response_code(403); exit; }

$data = null;
foreach ([__DIR__ . '/../Config/profanity.json', __DIR__ . '/profanity.json'] as $path) {
    $decoded = is_file($path) ? json_decode((string)@file_get_contents($path), true) : null;
    if (is_array($decoded) && !empty($decoded['general']) && isset($decoded['immediate'])) {
        $data = $decoded;
        break;
    }
}
if ($data === null) {
    throw new RuntimeException('profanity.json을 읽을 수 없습니다.');
}
return ['general' => $data['general'], 'immediate' => $data['immediate']];
