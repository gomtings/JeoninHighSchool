<?php
if (!defined('STYLE_API')) { http_response_code(403); exit; }

/**
 * 코디 공유. 앱이 옷 목록으로 공유 링크를 만들면, 가족·지인이 링크(s.php)에서 로그인 없이 의견을 남긴다.
 *
 *   POST api.php?r=share_create  {summary}        링크 만들기 -> {id, token, url, expiresAt}
 *   POST api.php?r=share_image   (multipart: share_id, image=JPEG)  옷 사진(콜라주 1장) 붙이기. 공유마다 한 번만
 *   GET  api.php?r=share_inbox                    내 공유와 받은 의견 -> {newCount, shares:[...]}
 *   POST api.php?r=share_seen    {share_id?}      받은 의견을 확인했다고 표시 (share_id 없으면 전부)
 *   POST api.php?r=share_revoke  {share_id}       링크 닫기
 *   POST api.php?r=share_hide    {comment_id}     받은 의견 숨기기
 *
 * 안전 원칙: 링크는 128비트 무작위 토큰이라 추측할 수 없고, 기한(기본 7일)이 지나거나 주인이 닫으면 열리지 않는다.
 * 사진은 옷 사진 콜라주 1장까지만 올린다(앱에서 사용자가 끌 수 있다). 사진은 웹으로 직접 열리지 않는 폴더(share_uploads)에 두고,
 * 링크의 토큰이 맞을 때만 s.php가 내려 준다. 링크를 닫거나 기한이 지나면 파일도 지운다. 전화번호는 서버가 모른다. 의견을 남기는 쪽에는 개인정보를 묻지 않는다.
 * 서버에 mbstring이 없어도 동작하도록 mb_* 함수를 쓰지 않는다.
 */

/** 공유 설정. config.php에 'share' 항목이 없어도 기본값으로 동작한다. */
function shareConfig(): array
{
    $given = is_file(__DIR__ . '/config.php') ? (config()['share'] ?? []) : [];
    return array_replace([
        'base_url' => '',          // 비우면 요청 주소에서 알아낸다. 프록시 뒤라면 직접 적는다 (예: https://example.com/style)
        'days' => 7,               // 링크가 열려 있는 날 수
        'per_user_day' => 20,      // 한 사람이 하루에 만들 수 있는 링크 수
        'per_share_comments' => 30, // 링크 하나에 달 수 있는 의견 수
        'per_ip_day' => 40,        // IP 하나가 하루에 남길 수 있는 의견 수
        'image_dir' => '',         // 공유 사진 폴더. 비우면 이 폴더의 share_uploads. 웹으로 열리면 안 되므로 가능하면 웹 루트 밖에 둔다
    ], is_array($given) ? $given : []);
}

const SHARE_REACTIONS = [
    'good' => '잘 어울려요',
    'change' => '다른 옷이 좋겠어요',
    'unsure' => '잘 모르겠어요',
];

/** 공유 사진을 두는 폴더(웹으로 직접 열리지 않게 막아 두는 것을 권한다. samples 참고). */
function shareImageDir(): string
{
    $dir = trim((string)shareConfig()['image_dir']);
    return rtrim($dir !== '' ? $dir : __DIR__ . '/share_uploads', '/\\');
}

/** 서버가 만든 사진 이름 형식(무작위 32자리 + .jpg)인지. 경로를 끼워 넣는 값을 막는다. */
function shareValidImageName(mixed $name): bool
{
    return is_string($name) && preg_match('/^[0-9a-f]{32}\.jpg$/', $name) === 1;
}

function shareDeleteImage(?string $name): void
{
    if (shareValidImageName($name)) @unlink(shareImageDir() . DIRECTORY_SEPARATOR . $name);
}

function shareNewToken(): string
{
    return bin2hex(random_bytes(16));
}

function shareValidToken(mixed $token): bool
{
    return is_string($token) && preg_match('/^[0-9a-f]{32}$/', $token) === 1;
}

function shareExpiresAt(int $now, int $days): string
{
    return date('Y-m-d H:i:s', $now + max(1, $days) * 86400);
}

/** 의견을 남긴 사람의 이름을 다듬는다. 제어 문자를 지우고 20자까지만 쓴다. 비었으면 "가족·지인". */
function shareCleanName(mixed $raw): string
{
    $text = is_string($raw) ? preg_replace('/[\p{Cc}\p{Cf}]/u', '', $raw) : '';
    $text = trim((string)$text);
    if ($text === '' || textLength($text) < 0) return '가족·지인';
    return preg_match('/^.{1,20}/su', $text, $m) === 1 ? trim($m[0]) : '가족·지인';
}

/** 의견 글을 다듬는다(앞뒤 공백 제거, 제어 문자 제거, 줄바꿈은 남김). 잘못된 UTF-8이면 null. */
function shareCleanComment(mixed $raw): ?string
{
    if (!is_string($raw) || textLength($raw) < 0) return null;
    $text = preg_replace('/[^\P{Cc}\n]/u', '', str_replace("\r\n", "\n", $raw));
    return trim((string)$text);
}

/** 하루 단위로 바뀌는 IP 해시. 날짜가 지나면 같은 IP도 다른 값이 되어 오래 추적할 수 없다. */
function shareIpHash(string $ip, int $now): string
{
    return substr(hash_hmac('sha256', $ip, 'v-style-share-' . date('Y-m-d', $now)), 0, 16);
}

/** 공유 페이지(s.php)의 주소. 설정이 있으면 그것을, 없으면 지금 요청의 주소를 쓴다. */
function shareBaseUrl(): string
{
    $configured = trim((string)shareConfig()['base_url']);
    if ($configured !== '') return rtrim($configured, '/');
    $https = (!empty($_SERVER['HTTPS']) && $_SERVER['HTTPS'] !== 'off') || (($_SERVER['HTTP_X_FORWARDED_PROTO'] ?? '') === 'https');
    $host = preg_replace('/[^A-Za-z0-9.\-:\[\]]/', '', (string)($_SERVER['HTTP_HOST'] ?? ''));
    $dir = rtrim(str_replace('\\', '/', dirname((string)($_SERVER['SCRIPT_NAME'] ?? ''))), '/');
    return ($https ? 'https://' : 'http://') . $host . $dir;
}

function shareUrl(string $token): string
{
    return shareBaseUrl() . '/s.php?t=' . $token;
}

/** 토큰으로 열려 있는 공유 한 건. 없거나 기한이 지났거나 닫혔으면 null. */
function shareFindOpen(string $token): ?array
{
    if (!shareValidToken($token)) return null;
    $stmt = db()->prepare('SELECT id, user_id, summary, image, created_at, expires_at FROM shares WHERE token = ? AND revoked = 0 AND expires_at > ?');
    $stmt->execute([$token, nowKst()]);
    $row = $stmt->fetch();
    return $row ?: null;
}

/** 기한이 지난 지 오래된 공유와 의견을 가끔 지운다. */
function shareCleanup(): void
{
    $cutoff = date('Y-m-d H:i:s', time() - 7 * 86400);
    $pdo = db();
    $old = $pdo->prepare('SELECT image FROM shares WHERE expires_at < ? AND image IS NOT NULL');
    $old->execute([$cutoff]);
    foreach ($old->fetchAll() as $row) shareDeleteImage($row['image']);
    $pdo->prepare('DELETE c FROM share_comments c JOIN shares s ON s.id = c.share_id WHERE s.expires_at < ?')->execute([$cutoff]);
    $pdo->prepare('DELETE FROM shares WHERE expires_at < ?')->execute([$cutoff]);
}

// ---------------------------------------------------------------------------------------------
// 앱용 API
// ---------------------------------------------------------------------------------------------

function handleShareCreate(): void
{
    $user = requireUser();
    $summary = shareCleanComment(jsonBody()['summary'] ?? null);
    $length = $summary === null ? -1 : textLength($summary);
    if ($length < 1 || $length > 500) {
        fail(400, 'invalid', '공유할 코디 내용을 확인해 주세요.');
    }
    $cfg = shareConfig();
    $stmt = db()->prepare('SELECT COUNT(*) FROM shares WHERE user_id = ? AND created_at > ?');
    $stmt->execute([$user['id'], date('Y-m-d H:i:s', time() - 86400)]);
    if ((int)$stmt->fetchColumn() >= (int)$cfg['per_user_day']) {
        fail(429, 'rate_limit', '오늘 만들 수 있는 공유 링크를 모두 썼어요. 내일 다시 시도해 주세요.');
    }
    $now = time();
    $token = shareNewToken();
    $expires = shareExpiresAt($now, (int)$cfg['days']);
    $pdo = db();
    $pdo->prepare('INSERT INTO shares (token, user_id, summary, created_at, expires_at) VALUES (?, ?, ?, ?, ?)')
        ->execute([$token, $user['id'], $summary, date('Y-m-d H:i:s', $now), $expires]);
    $id = (int)$pdo->lastInsertId();
    if (random_int(1, 50) === 1) shareCleanup();
    respond(200, ['ok' => true, 'id' => $id, 'token' => $token, 'url' => shareUrl($token), 'expiresAt' => $expires]);
}

/** 공유에 옷 사진(콜라주) 한 장을 붙인다. 다시 읽어 새 JPEG로 만들므로 위치 정보(EXIF)와 숨긴 코드는 남지 않는다. 공유마다 한 번만 된다. */
function handleShareImage(): void
{
    $user = requireUser();
    $shareId = (int)($_POST['share_id'] ?? 0);
    $stmt = db()->prepare('SELECT id, image FROM shares WHERE id = ? AND user_id = ? AND revoked = 0 AND expires_at > ?');
    $stmt->execute([$shareId, $user['id'], nowKst()]);
    $share = $stmt->fetch();
    if (!$share) fail(404, 'not_found', '공유를 찾을 수 없어요.');
    if ($share['image'] !== null) fail(409, 'invalid', '이 공유에는 이미 사진이 있어요.');

    $file = $_FILES['image'] ?? null;
    $s = imageSettings();
    if (!is_array($file) || ($file['error'] ?? UPLOAD_ERR_NO_FILE) !== UPLOAD_ERR_OK) {
        $tooBig = is_array($file) && in_array($file['error'] ?? 0, [UPLOAD_ERR_INI_SIZE, UPLOAD_ERR_FORM_SIZE], true);
        $tooBig ? fail(413, 'image_too_large', '사진 용량이 너무 커요.') : fail(400, 'image_invalid', '사진을 올리지 못했어요.');
    }
    $tmp = (string)($file['tmp_name'] ?? '');
    if (!is_uploaded_file($tmp)) fail(400, 'image_invalid', '사진을 올리지 못했어요.');
    if ((int)($file['size'] ?? 0) > $s['max_upload_bytes']) fail(413, 'image_too_large', '사진 용량이 너무 커요.');

    [$bytes, $reason] = reencodeImage($tmp, $s['max_side'], $s['jpeg_quality']);
    if ($bytes === null) {
        fail($reason === 'unavailable' ? 503 : 400, 'image_' . $reason, '사진을 쓸 수 없어요.', 'reencode: ' . $reason);
    }
    $dir = shareImageDir();
    if (!is_dir($dir) && !@mkdir($dir, 0755, true) && !is_dir($dir)) {
        fail(500, 'server_error', '서버에 문제가 생겼습니다. 잠시 뒤에 다시 시도해 주세요.', 'cannot create share image dir');
    }
    $name = bin2hex(random_bytes(16)) . '.jpg';
    if (@file_put_contents($dir . DIRECTORY_SEPARATOR . $name, $bytes, LOCK_EX) === false) {
        fail(500, 'server_error', '서버에 문제가 생겼습니다. 잠시 뒤에 다시 시도해 주세요.', 'cannot write share image');
    }
    db()->prepare('UPDATE shares SET image = ? WHERE id = ?')->execute([$name, $share['id']]);
    respond(200, ['ok' => true]);
}

function handleShareInbox(): void
{
    $user = requireUser();
    $since = date('Y-m-d H:i:s', time() - 14 * 86400);
    $stmt = db()->prepare('SELECT id, summary, created_at, expires_at FROM shares WHERE user_id = ? AND revoked = 0 AND created_at > ? ORDER BY id DESC LIMIT 10');
    $stmt->execute([$user['id'], $since]);
    $shares = [];
    $newCount = 0;
    $open = nowKst();
    foreach ($stmt->fetchAll() as $share) {
        $c = db()->prepare('SELECT id, name, reaction, content, created_at, seen FROM share_comments WHERE share_id = ? AND hidden = 0 ORDER BY id DESC LIMIT 50');
        $c->execute([$share['id']]);
        $comments = [];
        foreach ($c->fetchAll() as $row) {
            $isNew = (int)$row['seen'] === 0;
            if ($isNew) $newCount++;
            $reaction = SHARE_REACTIONS[$row['reaction'] ?? ''] ?? null;
            $comments[] = [
                'id' => (int)$row['id'],
                'name' => (string)$row['name'],
                'reaction' => $reaction,
                'content' => (string)$row['content'],
                'createdAt' => (string)$row['created_at'],
                'isNew' => $isNew,
            ];
        }
        $shares[] = [
            'id' => (int)$share['id'],
            'summary' => (string)$share['summary'],
            'createdAt' => (string)$share['created_at'],
            'expiresAt' => (string)$share['expires_at'],
            'isOpen' => $share['expires_at'] > $open,
            'comments' => $comments,
        ];
    }
    respond(200, ['ok' => true, 'newCount' => $newCount, 'shares' => $shares]);
}

function handleShareSeen(): void
{
    $user = requireUser();
    $body = jsonBody();
    $shareId = isset($body['share_id']) ? (int)$body['share_id'] : 0;
    $sql = 'UPDATE share_comments c JOIN shares s ON s.id = c.share_id SET c.seen = 1 WHERE s.user_id = ?';
    $args = [$user['id']];
    if ($shareId > 0) {
        $sql .= ' AND s.id = ?';
        $args[] = $shareId;
    }
    db()->prepare($sql)->execute($args);
    respond(200, ['ok' => true]);
}

function handleShareRevoke(): void
{
    $user = requireUser();
    $shareId = (int)(jsonBody()['share_id'] ?? 0);
    $stmt = db()->prepare('SELECT image FROM shares WHERE id = ? AND user_id = ?');
    $stmt->execute([$shareId, $user['id']]);
    $row = $stmt->fetch();
    if ($row) {
        shareDeleteImage($row['image']);
        db()->prepare('UPDATE shares SET revoked = 1, image = NULL WHERE id = ? AND user_id = ?')->execute([$shareId, $user['id']]);
    }
    respond(200, ['ok' => true]);
}

function handleShareHide(): void
{
    $user = requireUser();
    $commentId = (int)(jsonBody()['comment_id'] ?? 0);
    db()->prepare('UPDATE share_comments c JOIN shares s ON s.id = c.share_id SET c.hidden = 1 WHERE c.id = ? AND s.user_id = ?')
        ->execute([$commentId, $user['id']]);
    respond(200, ['ok' => true]);
}

// ---------------------------------------------------------------------------------------------
// 가족·지인용 페이지 (s.php)
// ---------------------------------------------------------------------------------------------

/**
 * 의견 저장. 성공하면 null, 거절 사유가 있으면 화면에 보여 줄 문장을 돌려준다.
 * $post는 $_POST 그대로. 도배 방지: 링크당 의견 수, IP당 하루 의견 수, 숨은 입력칸(자동 입력 프로그램 걸러내기).
 */
function shareSaveComment(array $share, array $post, string $ip): ?string
{
    // 사람이 볼 수 없게 숨긴 칸이 채워져 있으면 자동 입력으로 보고, 저장하지 않고 성공한 것처럼 넘긴다
    if (($post['website'] ?? '') !== '') return null;

    $reaction = $post['reaction'] ?? '';
    $reaction = is_string($reaction) && isset(SHARE_REACTIONS[$reaction]) ? $reaction : null;
    $content = shareCleanComment($post['content'] ?? '');
    if ($content === null) return '입력한 내용을 읽을 수 없어요. 다시 써 주세요.';
    $length = textLength($content);
    if ($length > 200) return '의견은 200자 이하로 써 주세요.';
    if ($reaction === null && $length < 1) return '마음에 드는 항목을 고르거나 한마디를 적어 주세요.';
    $name = shareCleanName($post['name'] ?? '');
    if (profanityPenalty($content) > 0 || profanityPenalty($name) > 0) {
        return '부적절한 표현이 있어 보내지 않았어요. 다른 말로 바꿔 써 주세요.';
    }

    $cfg = shareConfig();
    $now = time();
    $ipHash = shareIpHash($ip, $now);
    $stmt = db()->prepare('SELECT COUNT(*) FROM share_comments WHERE share_id = ?');
    $stmt->execute([$share['id']]);
    if ((int)$stmt->fetchColumn() >= (int)$cfg['per_share_comments']) return '이 링크로 받을 수 있는 의견을 모두 받았어요.';
    $stmt = db()->prepare('SELECT COUNT(*) FROM share_comments WHERE ip_hash = ? AND created_at > ?');
    $stmt->execute([$ipHash, date('Y-m-d H:i:s', $now - 86400)]);
    if ((int)$stmt->fetchColumn() >= (int)$cfg['per_ip_day']) return '오늘 보낼 수 있는 의견을 모두 보냈어요. 내일 다시 보내 주세요.';

    db()->prepare('INSERT INTO share_comments (share_id, name, reaction, content, ip_hash, created_at) VALUES (?, ?, ?, ?, ?, ?)')
        ->execute([$share['id'], $name, $reaction, $content, $ipHash, date('Y-m-d H:i:s', $now)]);
    return null;
}

function shareH(string $text): string
{
    return htmlspecialchars($text, ENT_QUOTES | ENT_SUBSTITUTE, 'UTF-8');
}

/**
 * 코디 요약("• 상의: 흰색 셔츠" 줄들)을 [분류, 이름] 목록으로 나눈다. 분류가 없는 줄은 분류를 빈 글로 둔다. 최대 12줄.
 * 서버가 아는 형식은 앱이 만든 것뿐이지만, 어떤 글이 와도 깨지지 않게 한다.
 */
function shareSummaryRows(string $summary): array
{
    $rows = [];
    foreach (preg_split('/\R/u', $summary) ?: [] as $line) {
        $line = trim((string)preg_replace('/^[\s•\-*]+/u', '', $line));
        if ($line === '') continue;
        $pos = strpos($line, ':');
        $rows[] = $pos === false ? ['', $line] : [trim(substr($line, 0, $pos)), trim(substr($line, $pos + 1))];
        if (count($rows) >= 12) break;
    }
    return $rows;
}

/** 페이지 스타일. 큰 글씨·높은 대비·눈에 띄는 포커스를 지키면서 카드형으로 꾸민다. 밝은/어두운 화면을 따른다. */
function shareCss(): string
{
    return <<<'CSS'
:root{color-scheme:light dark;--bg:#f6f7fb;--card:#fff;--fg:#14161f;--muted:#5a6072;--line:#dfe3ee;--accent:#4f46e5;--accent-2:#7c3aed;--accent-fg:#fff;--soft:#eef0ff;--ok:#0f7b3f;--ok-bg:#e8f7ee;--err:#b42318;--err-bg:#fdecea;--shadow:0 1px 2px rgba(20,22,31,.06),0 8px 24px rgba(20,22,31,.08)}
@media (prefers-color-scheme:dark){:root{--bg:#0e1017;--card:#171a24;--fg:#f2f4fa;--muted:#aab0c3;--line:#2b3042;--accent:#8b8cff;--accent-2:#b18cff;--accent-fg:#0b0c14;--soft:#232647;--ok:#7bd88f;--ok-bg:#12281b;--err:#ffb4ab;--err-bg:#3a1714;--shadow:0 1px 2px rgba(0,0,0,.4),0 8px 24px rgba(0,0,0,.35)}}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--fg);font:18px/1.6 system-ui,-apple-system,"Segoe UI","Noto Sans KR","Malgun Gothic",sans-serif;-webkit-text-size-adjust:100%}
main{max-width:30rem;margin:0 auto;padding:1.25rem 1rem 3rem}
.brand{display:flex;align-items:center;gap:.6rem;font-weight:800;letter-spacing:.02em;margin:.25rem 0 1.25rem}
.logo{display:grid;place-items:center;width:2.25rem;height:2.25rem;border-radius:.75rem;background:linear-gradient(135deg,var(--accent),var(--accent-2));color:var(--accent-fg);font-weight:900}
h1{font-size:1.75rem;line-height:1.25;margin:0 0 .5rem;letter-spacing:-.01em}
.lead{margin:0 0 1.25rem;color:var(--muted)}
.card{background:var(--card);border:1px solid var(--line);border-radius:1.25rem;box-shadow:var(--shadow);overflow:hidden;margin:0 0 1rem}
.pad{padding:1.1rem 1.1rem 1.25rem}
.photo{display:block;width:100%;aspect-ratio:1/1;object-fit:cover;background:var(--soft)}
.items{list-style:none;margin:0;padding:.35rem 1.1rem .6rem}
.items li{display:flex;align-items:center;gap:.75rem;padding:.7rem 0;border-top:1px solid var(--line)}
.items li:first-child{border-top:0}
.cat{flex:none;min-width:3.6rem;text-align:center;font-size:.8rem;font-weight:700;color:var(--accent);background:var(--soft);padding:.2rem .6rem;border-radius:999px}
.name{font-weight:600}
fieldset{border:0;margin:0 0 1.1rem;padding:0}
legend{font-weight:800;font-size:1.05rem;margin-bottom:.6rem;padding:0}
.choice{display:block;position:relative;margin:.5rem 0}
.sr{position:absolute;opacity:0;width:1px;height:1px}
.box{display:flex;align-items:center;gap:.75rem;min-height:3.4rem;padding:.7rem 1rem;border:2px solid var(--line);border-radius:1rem;background:var(--card);font-weight:600;transition:border-color .15s,background .15s}
.emo{font-size:1.4rem;line-height:1}
.sr:checked + .box{border-color:var(--accent);background:var(--soft)}
.sr:checked + .box::after{content:"✓";margin-left:auto;color:var(--accent);font-weight:900}
.sr:focus-visible + .box,.field:focus-visible,button:focus-visible{outline:3px solid var(--accent);outline-offset:2px}
label.t{display:block;font-weight:800;margin:0 0 .4rem}
.tag{font-weight:600;font-size:.8rem;color:var(--muted);margin-left:.35rem}
.field{width:100%;font:inherit;color:inherit;background:var(--card);border:2px solid var(--line);border-radius:1rem;padding:.75rem .9rem}
textarea.field{min-height:6.5rem;resize:vertical}
.group{margin:0 0 1rem}
button{width:100%;min-height:3.5rem;border:0;border-radius:1rem;font:inherit;font-weight:800;font-size:1.05rem;color:var(--accent-fg);background:linear-gradient(135deg,var(--accent),var(--accent-2));cursor:pointer}
button:active{transform:translateY(1px)}
.hp{position:absolute;left:-9999px;height:0;overflow:hidden}
.note{color:var(--muted);font-size:.875rem;margin:1rem .25rem 0}
.msg{display:flex;gap:.6rem;align-items:flex-start;border-radius:1rem;padding:.85rem 1rem;margin:0 0 1rem;font-weight:700}
.msg.ok{background:var(--ok-bg);color:var(--ok)}
.msg.err{background:var(--err-bg);color:var(--err)}
.center{text-align:center;padding:2.5rem 1.25rem}
.bigicon{display:grid;place-items:center;width:4rem;height:4rem;margin:0 auto 1rem;border-radius:1.25rem;background:var(--soft);font-size:2rem}
@media (prefers-reduced-motion:reduce){*{transition:none!important}}
CSS;
}

/** 페이지 공통 뼈대. 외부 파일을 쓰지 않고 한 장에 담는다. 큰 글씨, 높은 대비, 키보드·화면 읽기 프로그램 대응. */
function shareHtmlPage(string $title, string $bodyHtml): string
{
    return '<!doctype html><html lang="ko"><head><meta charset="utf-8">'
        . '<meta name="viewport" content="width=device-width, initial-scale=1">'
        . '<meta name="robots" content="noindex,nofollow">'
        . '<title>' . shareH($title) . '</title><style>' . shareCss() . '</style></head><body><main>'
        . '<div class="brand"><span class="logo" aria-hidden="true">V</span><span>V-STYLE</span></div>'
        . $bodyHtml . '</main></body></html>';
}

/** 링크가 닫혔을 때(없는 토큰, 기한 지남, 주인이 닫음)의 안내. 이유를 구분해 알려 주지 않는다. */
function shareClosedPageHtml(): string
{
    return shareHtmlPage('닫힌 링크', '<div class="card center"><div class="bigicon" aria-hidden="true">🔒</div>'
        . '<h1>이 링크는 닫혔어요</h1>'
        . '<p class="lead">의견을 받는 기한이 지났거나, 보낸 분이 링크를 닫았어요.<br>필요하면 보낸 분께 새 링크를 부탁해 보세요.</p></div>');
}

function shareFormPageHtml(array $share, string $token, ?string $error, bool $sent): string
{
    $until = shareH(date('n월 j일', strtotime((string)$share['expires_at'])));

    $banner = '';
    if ($sent) {
        $banner = '<div class="msg ok" role="status"><span aria-hidden="true">✅</span><span>의견을 보냈어요. 고맙습니다! 더 하고 싶은 말이 있으면 한 번 더 보내도 돼요.</span></div>';
    }
    if ($error !== null) {
        $banner = '<div class="msg err" role="alert"><span aria-hidden="true">⚠️</span><span>' . shareH($error) . '</span></div>';
    }

    $photo = '';
    if (shareValidImageName($share['image'] ?? null)) {
        $photo = '<img class="photo" src="s.php?t=' . $token . '&amp;img=1" alt="코디에 쓰인 옷 사진 모음">';
    }
    $items = '';
    foreach (shareSummaryRows((string)$share['summary']) as [$category, $name]) {
        $items .= '<li>' . ($category !== '' ? '<span class="cat">' . shareH($category) . '</span>' : '')
            . '<span class="name">' . shareH($name) . '</span></li>';
    }
    $outfit = '<section class="card" aria-label="코디">' . $photo . ($items !== '' ? '<ul class="items">' . $items . '</ul>' : '') . '</section>';

    $emoji = ['good' => '😊', 'change' => '🔄', 'unsure' => '🤔'];
    $options = '';
    foreach (SHARE_REACTIONS as $key => $label) {
        $options .= '<label class="choice"><input class="sr" type="radio" name="reaction" value="' . shareH($key) . '">'
            . '<span class="box"><span class="emo" aria-hidden="true">' . ($emoji[$key] ?? '') . '</span><span>' . shareH($label) . '</span></span></label>';
    }

    $form = '<form class="card pad" method="post" action="s.php?t=' . $token . '">'
        . '<fieldset><legend>어떻게 보여요?</legend>' . $options . '</fieldset>'
        . '<div class="group"><label class="t" for="content">한마디<span class="tag">선택</span></label>'
        . '<textarea class="field" id="content" name="content" maxlength="200" placeholder="예: 바지 색이 조금 어두워요"></textarea></div>'
        . '<div class="group"><label class="t" for="name">이름<span class="tag">선택</span></label>'
        . '<input class="field" id="name" name="name" type="text" maxlength="20" autocomplete="off" placeholder="예: 엄마"></div>'
        . '<div class="hp" aria-hidden="true"><label>비워 두세요 <input type="text" name="website" tabindex="-1" autocomplete="off"></label></div>'
        . '<button type="submit">의견 보내기</button></form>';

    $body = '<h1>오늘 입을 코디, 어때요?</h1>'
        . '<p class="lead">V-STYLE 앱을 쓰는 분이 코디에 대한 의견을 부탁했어요.</p>'
        . $outfit . $banner . $form
        . '<p class="note">이 링크는 ' . $until . '까지 열려 있어요. 보내신 의견은 코디를 올린 분만 볼 수 있고, 전화번호나 개인정보는 묻지 않아요.</p>';
    return shareHtmlPage('코디 의견 남기기', $body);
}
