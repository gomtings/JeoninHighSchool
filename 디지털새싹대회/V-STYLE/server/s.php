<?php
/**
 * 코디 공유 페이지. 가족·지인이 문자로 받은 링크(s.php?t=토큰)를 열면 코디를 보고 의견을 남긴다. 로그인은 없다.
 * 쿠키나 세션을 쓰지 않아서(링크의 토큰이 유일한 열쇠) 다른 사이트가 대신 보내게 하는 공격(CSRF)이 성립하지 않는다.
 */
define('STYLE_API', true);
require __DIR__ . '/lib.php';
require __DIR__ . '/share.php';

// 주소(토큰)가 다른 곳에 새지 않게 하고, 검색에 잡히지 않게 하고, 외부 파일은 아무것도 불러오지 않는다
header('Referrer-Policy: no-referrer');
header('X-Robots-Tag: noindex, nofollow');
header('X-Content-Type-Options: nosniff');
header("Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; img-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'");
header('Cache-Control: no-store');
header('Content-Type: text/html; charset=utf-8');

$token = $_GET['t'] ?? '';
$share = shareValidToken($token) ? shareFindOpen($token) : null;
if ($share === null) {
    http_response_code(404);
    echo shareClosedPageHtml();
    exit;
}

// 코디 사진: 열린 링크의 토큰이 맞을 때만 내려 준다. 파일은 웹으로 직접 열리지 않는 폴더에 있다
if (($_GET['img'] ?? '') === '1') {
    $file = shareValidImageName($share['image'] ?? null) ? shareImageDir() . DIRECTORY_SEPARATOR . $share['image'] : '';
    if ($file === '' || !is_file($file)) {
        http_response_code(404);
        header('Content-Type: text/plain; charset=utf-8');
        exit;
    }
    header('Content-Type: image/jpeg');
    header('Content-Length: ' . filesize($file));
    header('Cache-Control: private, max-age=300');
    readfile($file);
    exit;
}

if (($_SERVER['REQUEST_METHOD'] ?? 'GET') === 'POST') {
    $error = shareSaveComment($share, $_POST, (string)($_SERVER['REMOTE_ADDR'] ?? ''));
    if ($error === null) {
        // 새로고침해도 같은 의견이 또 저장되지 않게 주소를 바꿔 이동한다
        header('Location: s.php?t=' . $token . '&sent=1', true, 303);
        exit;
    }
    http_response_code(422);
    echo shareFormPageHtml($share, $token, $error, false);
    exit;
}

echo shareFormPageHtml($share, $token, null, ($_GET['sent'] ?? '') === '1');
