<?php
if (!defined('STYLE_API')) { http_response_code(403); exit; }

date_default_timezone_set('Asia/Seoul');

/** 설정 (config.php). 없으면 서버 오류로 응답한다. */
function config(): array
{
    static $config = null;
    if ($config === null) {
        $file = __DIR__ . '/config.php';
        if (!is_file($file)) {
            fail(500, 'server_error', '서버 설정이 아직 되어 있지 않습니다.');
        }
        $config = require $file;
    }
    return $config;
}

function db(): PDO
{
    static $pdo = null;
    if ($pdo === null) {
        $c = config()['db'];
        try {
            $pdo = new PDO($c['dsn'], $c['user'], $c['pass'], [
                PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
                PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
                PDO::ATTR_EMULATE_PREPARES => false,
            ]);
        } catch (PDOException $e) {
            error_log('DB connect failed: ' . $e->getMessage());
            fail(500, 'server_error', '서버에 문제가 생겼습니다. 잠시 뒤에 다시 시도해 주세요.');
        }
    }
    return $pdo;
}

/** 현재 한국 표준시(KST) 시각 */
function nowKst(): string
{
    return date('Y-m-d H:i:s');
}

/** 하위 호환용 (한국 표준시 반환) */
function nowUtc(): string
{
    return nowKst();
}

function respond(int $status, array $body)
{
    http_response_code($status);
    header('Content-Type: application/json; charset=utf-8');
    header('Cache-Control: no-store');
    echo json_encode($body, JSON_UNESCAPED_UNICODE);
    exit;
}

/** 거절 응답. message는 앱이 그대로 읽어 줄 수 있는 문장으로 쓴다. */
function fail(int $status, string $code, string $message, string $detail = '')
{
    $body = ['ok' => false, 'code' => $code, 'message' => $message];
    // 진단용. config.php에 'debug' => true를 켰을 때만 원인을 응답에 담는다 (확인이 끝나면 꺼야 한다)
    if ($detail !== '' && debugEnabled()) {
        $body['detail'] = $detail;
    }
    respond($status, $body);
}

function debugEnabled(): bool
{
    $file = __DIR__ . '/config.php';
    return is_file($file) && (config()['debug'] ?? false) === true;
}

function jsonBody(): array
{
    $raw = file_get_contents('php://input', false, null, 0, 8193);
    if ($raw === false || $raw === '' || strlen($raw) > 8192) {
        fail(400, 'invalid', '요청 내용이 올바르지 않습니다.', 'body length=' . ($raw === false ? 'false' : strlen($raw)));
    }
    $data = json_decode($raw, true);
    if (!is_array($data)) {
        fail(400, 'invalid', '요청 내용이 올바르지 않습니다.', 'json: ' . json_last_error_msg() . ', first bytes=' . bin2hex(substr($raw, 0, 24)));
    }
    return $data;
}

/** X-Install-Id 헤더의 설치 ID. 형식이 UUID가 아니면 거절한다. */
function installId(): string
{
    $id = strtolower($_SERVER['HTTP_X_INSTALL_ID'] ?? '');
    if (!preg_match('/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/', $id)) {
        fail(401, 'no_identity', '앱을 다시 실행한 뒤 시도해 주세요.');
    }
    return $id;
}

function requireUser(): array
{
    $stmt = db()->prepare('SELECT id, nickname, created_at, strike_score, restricted_until FROM users WHERE id = ?');
    $stmt->execute([installId()]);
    $user = $stmt->fetch();
    if (!$user) {
        fail(401, 'not_registered', '앱을 다시 실행한 뒤 시도해 주세요.');
    }
    return $user;
}

/** 한국 시각으로 "11월 3일 오후 2시 30분" 같은 문장 */
function koreanTime(string $timeStr): string
{
    $dt = new DateTime($timeStr, new DateTimeZone('Asia/Seoul'));
    $hour = (int)$dt->format('G');
    $ampm = $hour < 12 ? '오전' : '오후';
    $h12 = $hour % 12 === 0 ? 12 : $hour % 12;
    return sprintf('%d월 %d일 %s %d시 %d분', (int)$dt->format('n'), (int)$dt->format('j'), $ampm, $h12, (int)$dt->format('i'));
}

function restrictionMessage(string $until): string
{
    return '부적절한 표현 때문에 ' . koreanTime($until) . '까지 글과 댓글을 쓸 수 없습니다. 보기와 신고는 계속 쓸 수 있습니다.';
}

/** 제한 중이면 이유와 풀리는 시각을 알려 주며 거절한다 */
function requireNotRestricted(array $user): void
{
    if ($user['restricted_until'] !== null && $user['restricted_until'] > nowUtc()) {
        fail(403, 'restricted', restrictionMessage($user['restricted_until']));
    }
}

/** 최근 24시간 작성량 제한. 가입 직후 계정은 더 낮은 한도를 쓴다. $kind: post | comment */
function requireWithinRate(array $user, string $kind): void
{
    $cfg = config();
    $limits = $cfg['limits'];
    $isNew = strtotime($user['created_at']) > time() - $limits['new_account_hours'] * 3600;
    $max = ($isNew ? $limits['new'] : $limits['full'])[$kind];
    $table = $kind === 'post' ? 'posts' : 'comments';
    $stmt = db()->prepare("SELECT COUNT(*) FROM $table WHERE user_id = ? AND created_at > ?");
    $stmt->execute([$user['id'], date('Y-m-d H:i:s', time() - 86400)]);
    if ((int)$stmt->fetchColumn() >= $max) {
        $what = $kind === 'post' ? '글' : '댓글';
        $why = $isNew ? '처음 가입한 날에는 ' : '';
        fail(429, 'rate_limit', "{$why}하루에 쓸 수 있는 {$what} 수를 모두 썼습니다. 내일 다시 써 주세요.");
    }
}

/** UTF-8 글자 수. 올바른 UTF-8이 아니면 -1. (서버에 mbstring 확장이 없어도 동작하도록 preg로 센다) */
function textLength(string $text): int
{
    if (!preg_match('//u', $text)) return -1;
    return (int)preg_match_all('/./su', $text);
}

// ---------------------------------------------------------------------------------------------------------------------
// 사진 업로드
// 올라온 파일은 그대로 저장하지 않는다. 진짜 이미지인지 확인하고 픽셀로 디코딩한 뒤, 새 JPEG로 다시 인코딩해서 저장한다.
// 그래서 EXIF(위치·기기 정보)와 이미지 안에 숨긴 코드는 남지 않고, 저장되는 파일은 항상 서버가 만든 .jpg뿐이다.
// ---------------------------------------------------------------------------------------------------------------------

/** 디코딩할 수 있는 최대 픽셀 수. GD는 픽셀당 4바이트를 쓰므로 12MP면 약 48MB다. 작은 파일에 큰 크기를 적어 메모리를 먹이는 파일을 막는다. */
const IMAGE_MAX_PIXELS = 12000000;

/** 사진 관련 설정. config.php에 'images' 항목이 없어도 아래 기본값으로 동작한다. */
function imageSettings(): array
{
    $c = config()['images'] ?? [];
    return [
        'dir' => rtrim($c['dir'] ?? __DIR__ . '/uploads', '/\\'),
        'url_path' => rtrim($c['url_path'] ?? 'uploads', '/') . '/',   // api.php 폴더 기준 주소
        'max_upload_bytes' => (int)($c['max_upload_bytes'] ?? 3 * 1024 * 1024),
        'max_side' => (int)($c['max_side'] ?? 1280),
        'jpeg_quality' => (int)($c['jpeg_quality'] ?? 85),
        'min_account_hours' => (int)($c['min_account_hours'] ?? 24),   // 가입 후 이 시간이 지나야 사진을 올릴 수 있다
        'per_day' => (int)($c['per_day'] ?? 5),
    ];
}

/** 이 서버의 GD가 읽을 수 있는 이미지 형식 (IMAGETYPE_* => 읽는 함수 이름) */
function imageLoaders(): array
{
    $loaders = [];
    if (function_exists('imagecreatefromjpeg')) $loaders[IMAGETYPE_JPEG] = 'imagecreatefromjpeg';
    if (function_exists('imagecreatefrompng')) $loaders[IMAGETYPE_PNG] = 'imagecreatefrompng';
    if (function_exists('imagecreatefromwebp')) $loaders[IMAGETYPE_WEBP] = 'imagecreatefromwebp';
    return $loaders;
}

/**
 * 이미지 파일을 읽어 긴 변이 $maxSide 이하인 새 JPEG로 다시 인코딩한다. 투명한 부분은 흰색으로 채운다.
 * 돌려주는 값: [JPEG 바이트, ''] 또는 [null, 이유]. 이유는 unavailable | invalid | unsupported | too_big
 */
function reencodeImage(string $path, int $maxSide, int $quality): array
{
    if (!function_exists('imagecreatetruecolor') || !function_exists('imagejpeg')) {
        return [null, 'unavailable'];
    }
    $info = @getimagesize($path);
    if ($info === false) {
        return [null, 'invalid'];
    }
    [$width, $height, $type] = $info;
    $loader = imageLoaders()[$type] ?? null;
    if ($loader === null) {
        return [null, 'unsupported'];
    }
    if ($width < 1 || $height < 1 || $width * $height > IMAGE_MAX_PIXELS) {
        return [null, 'too_big'];
    }
    $source = @$loader($path);
    if ($source === false) {
        return [null, 'invalid'];
    }

    $scale = min(1.0, $maxSide / max($width, $height));
    $newWidth = max(1, (int)round($width * $scale));
    $newHeight = max(1, (int)round($height * $scale));
    $canvas = imagecreatetruecolor($newWidth, $newHeight);
    imagefill($canvas, 0, 0, imagecolorallocate($canvas, 255, 255, 255));
    imagecopyresampled($canvas, $source, 0, 0, 0, 0, $newWidth, $newHeight, $width, $height);
    imageinterlace($canvas, true);

    ob_start();
    imagejpeg($canvas, null, max(30, min(95, $quality)));
    $bytes = ob_get_clean();
    return ($bytes === false || $bytes === '') ? [null, 'invalid'] : [$bytes, ''];
}

/** 올라온 사진을 검사하고 저장한다. 저장한 파일 이름을 돌려주고, 올릴 수 없으면 이유를 알려 주며 거절한다. */
function saveUploadedImage(array $file, array $user): string
{
    $s = imageSettings();

    $error = $file['error'] ?? UPLOAD_ERR_NO_FILE;
    if ($error === UPLOAD_ERR_INI_SIZE || $error === UPLOAD_ERR_FORM_SIZE) {
        fail(413, 'image_too_large', '사진 용량이 너무 큽니다. 더 작은 사진으로 올려 주세요.');
    }
    if ($error !== UPLOAD_ERR_OK) {
        fail(400, 'image_invalid', '사진을 올리지 못했습니다. 다시 시도해 주세요.', 'upload error ' . $error);
    }
    $tmp = (string)($file['tmp_name'] ?? '');
    if (!is_uploaded_file($tmp)) {
        fail(400, 'image_invalid', '사진을 올리지 못했습니다. 다시 시도해 주세요.', 'not an uploaded file');
    }
    if ((int)($file['size'] ?? 0) > $s['max_upload_bytes']) {
        fail(413, 'image_too_large', '사진 용량이 너무 큽니다. 더 작은 사진으로 올려 주세요.');
    }

    // 가입 직후 계정은 사진을 올릴 수 없다 (새 계정을 여러 개 만들어 사진을 퍼뜨리는 것을 막는다)
    if (strtotime($user['created_at']) > time() - $s['min_account_hours'] * 3600) {
        fail(403, 'image_new_account', '처음 가입한 날에는 사진을 올릴 수 없습니다. 글은 바로 쓸 수 있고, 사진은 내일부터 올릴 수 있어요.');
    }
    $count = db()->prepare('SELECT COUNT(*) FROM posts WHERE user_id = ? AND image IS NOT NULL AND created_at > ?');
    $count->execute([$user['id'], date('Y-m-d H:i:s', time() - 86400)]);
    if ((int)$count->fetchColumn() >= $s['per_day']) {
        fail(429, 'rate_limit', '하루에 올릴 수 있는 사진 수를 모두 썼습니다. 내일 다시 올려 주세요.');
    }

    [$bytes, $reason] = reencodeImage($tmp, $s['max_side'], $s['jpeg_quality']);
    if ($bytes === null) {
        $messages = [
            'unavailable' => [503, '지금은 사진을 올릴 수 없습니다. 글만 올려 주세요.'],
            'unsupported' => [400, 'JPEG, PNG, WEBP 사진만 올릴 수 있습니다.'],
            'too_big' => [413, '사진의 가로세로 크기가 너무 큽니다. 더 작은 사진으로 올려 주세요.'],
            'invalid' => [400, '사진을 읽을 수 없습니다. 다른 사진으로 올려 주세요.'],
        ];
        [$status, $message] = $messages[$reason] ?? $messages['invalid'];
        fail($status, 'image_' . $reason, $message, 'reencode: ' . $reason);
    }

    // 파일 이름은 서버가 정한 무작위 값 + .jpg뿐이다 (원래 이름·확장자는 쓰지 않는다)
    if (!is_dir($s['dir']) && !@mkdir($s['dir'], 0755, true) && !is_dir($s['dir'])) {
        fail(500, 'server_error', '서버에 문제가 생겼습니다. 잠시 뒤에 다시 시도해 주세요.', 'cannot create ' . $s['dir']);
    }
    $name = bin2hex(random_bytes(16)) . '.jpg';
    if (@file_put_contents($s['dir'] . DIRECTORY_SEPARATOR . $name, $bytes, LOCK_EX) === false) {
        fail(500, 'server_error', '서버에 문제가 생겼습니다. 잠시 뒤에 다시 시도해 주세요.', 'cannot write to ' . $s['dir']);
    }
    return $name;
}

/** 저장된 사진 파일 이름을 앱이 쓸 주소(api.php 폴더 기준)로 바꾼다. 사진이 없으면 null. */
function imageUrl(?string $name): ?string
{
    return $name === null || $name === '' ? null : imageSettings()['url_path'] . $name;
}

function deleteStoredImage(string $name): void
{
    // 우리가 만든 이름 형식일 때만 지운다 (경로를 끼워 넣는 값 방지)
    if (preg_match('/^[0-9a-f]{32}\.jpg$/', $name)) {
        @unlink(imageSettings()['dir'] . DIRECTORY_SEPARATOR . $name);
    }
}

/** 정상 문맥에서 쓰이는 단어 (금지어 오탐 방지 화이트리스트 - 앱 ProfanityFilter.kt와 동일) */
function maskProfanityWhitelist(string $text): string
{
    static $whitelist = [
        '시발점', '시발역', '시발유',
        '개나리', '개살구', '개미', '개발', '개혁', '개인', '개성', '개구리', '개선', '개방', '개최',
        '보좌관', '보조배터리', '보조지갑',
        '성기능', '변신', '병사',
        'classic', 'sunglasses', 'glasses', 'glass', 'class', 'grass', 'pass', 'passion',
        'assistant', 'associate', 'cocktail', 'peacock', 'title', 'assume', 'hello', 'bass',
    ];
    foreach ($whitelist as $word) {
        $text = str_ireplace($word, ' ', $text);
    }
    return $text;
}

/** 공백·기호를 지우고 소문자로 맞춘다 (우회 표기 대비). 한글은 대소문자가 없어 영문만 바뀐다. */
function normalizeText(string $text): string
{
    $text = strtolower($text);
    return preg_replace('/[\s~!@#$%^&*()_+\-=\[\]{};\':"\\\\|,.<>\/?]/u', '', $text) ?? $text;
}

/** 비속어면 경고 점수(1.0 또는 1.5), 아니면 0 */
function profanityPenalty(string $text): float
{
    static $lists = null;
    $lists ??= require __DIR__ . '/profanity.php';
    $clean = normalizeText(maskProfanityWhitelist($text));
    foreach ($lists['immediate'] as $phrase) {
        if (strpos($clean, $phrase) !== false) return 1.5;
    }
    foreach ($lists['general'] as $word) {
        if (strpos($clean, $word) !== false) return 1.0;
    }
    return 0.0;
}

/** 사용자의 현재 누적 벌점 및 이용 제한 해제 시각(epoch ms) */
function userPenaltyPayload(array $user): array
{
    $score = round((float)($user['strike_score'] ?? 0.0), 1);
    $untilStr = $user['restricted_until'] ?? null;
    $untilMs = 0;
    if (is_string($untilStr) && $untilStr !== '' && $untilStr > nowUtc()) {
        $dt = new DateTime($untilStr, new DateTimeZone('Asia/Seoul'));
        $untilMs = $dt->getTimestamp() * 1000;
    }
    return [
        'strike_score' => $score,
        'restricted_until_ms' => $untilMs,
    ];
}

/**
 * 경고를 더한다. 3점이 되면 제한을 걸고 점수는 0으로 돌린다.
 * 돌려주는 값: [현재 점수, 제한이 걸렸으면 풀리는 시각(UTC) 아니면 null]
 */
function addStrike(string $userId, float $penalty): array
{
    $pdo = db();
    $pdo->beginTransaction();
    try {
        $stmt = $pdo->prepare('SELECT strike_score FROM users WHERE id = ? FOR UPDATE');
        $stmt->execute([$userId]);
        $score = round((float)$stmt->fetchColumn() + $penalty, 1);
        $until = null;
        if ($score >= 3.0) {
            $until = date('Y-m-d H:i:s', time() + (int)config()['restriction_hours'] * 3600);
            $score = 0.0;
        }
        $pdo->prepare('UPDATE users SET strike_score = ?, restricted_until = COALESCE(?, restricted_until) WHERE id = ?')
            ->execute([$score, $until, $userId]);
        $pdo->commit();
        return [$score, $until];
    } catch (Throwable $e) {
        $pdo->rollBack();
        throw $e;
    }
}

/** 글·댓글 내용을 검사한다. 비속어면 경고를 더하고 거절한다. 통과하면 다듬은 내용을 돌려준다. */
function checkContent(array $user, mixed $value, int $maxLength): string
{
    $text = is_string($value) ? trim($value) : '';
    $length = textLength($text);
    if ($length < 1 || $length > $maxLength) {
        fail(400, 'invalid', "내용은 1자 이상 {$maxLength}자 이하로 써 주세요.");
    }
    $penalty = profanityPenalty($text);
    if ($penalty > 0) {
        [$score, $until] = addStrike($user['id'], $penalty);
        if ($until !== null) {
            fail(403, 'restricted', restrictionMessage($until));
        }
        fail(422, 'profanity', sprintf('부적절한 표현이 있어 등록하지 않았습니다. 경고 %s점 쌓였고, 3점이 되면 하루 동안 글쓰기가 제한됩니다.', rtrim(rtrim(number_format($score, 1), '0'), '.')));
    }
    return $text;
}
