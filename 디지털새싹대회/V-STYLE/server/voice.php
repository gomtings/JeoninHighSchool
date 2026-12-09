<?php
if (!defined('STYLE_API')) { http_response_code(403); exit; }

// ---------------------------------------------------------------------------------------------------------------------
// 호출어 학습용 목소리 기부
// 사용자가 설정의 "호출어 학습 돕기"에서 직접 동의하고 녹음한 짧은 음성(WAV)만 받는다. 앱이 몰래 녹음해서 보내는 경로는 없다.
// 받은 파일은 웹에서 열리지 않는 폴더에 무작위 이름으로 저장하고, 누가 올렸는지는 설치 ID(익명)로만 안다.
// 사용자는 언제든 자기가 올린 녹음을 모두 지울 수 있다 (r=voice_delete).
// ---------------------------------------------------------------------------------------------------------------------

const VOICE_WAKE_TEXT = '헤이 스타일';
const VOICE_KINDS = ['wake', 'other'];     // wake: 호출어를 말한 녹음, other: 호출어가 아닌 문장을 읽은 녹음
const VOICE_SAMPLE_RATE = 16000;

// 기본 녹음 한도 상수 (상단에서 수치 변경이 용이하도록 상수로 관리, config.php에서 재정의 가능)
const VOICE_DEFAULT_PER_DAY = 140;        // 하루 녹음 한도 (개)
const VOICE_DEFAULT_PER_USER = 500;       // 1인당 누적 녹음 한도 (개)

/** 음성 기부 설정. config.php에 'voice' 항목이 없어도 아래 기본값으로 동작한다. */
function voiceSettings(): array
{
    $c = config()['voice'] ?? [];
    return [
        'dir' => rtrim($c['dir'] ?? __DIR__ . '/voice_uploads', '/\\'),
        'max_bytes' => (int)($c['max_bytes'] ?? 200 * 1024),   // 4초 16kHz 16bit 모노가 약 128KB
        'min_ms' => (int)($c['min_ms'] ?? 300),
        'max_ms' => (int)($c['max_ms'] ?? 4000),
        'min_peak' => (int)($c['min_peak'] ?? 600),            // 이보다 작으면 거의 무음이라 받지 않는다 (16bit 최대 32767)
        'per_day' => (int)($c['per_day'] ?? VOICE_DEFAULT_PER_DAY),
        'per_user' => (int)($c['per_user'] ?? VOICE_DEFAULT_PER_USER),
        'min_account_hours' => (int)($c['min_account_hours'] ?? 0),
    ];
}

/**
 * WAV 파일을 검사한다. PCM 16bit, 모노, 16kHz만 받는다.
 * 돌려주는 값: ['ms' => 길이, 'peak' => 가장 큰 소리] 또는 ['error' => 이유]. 이유는 invalid | format
 */
function ensureVoiceLifetimeTable(): void
{
    static $ensured = false;
    if ($ensured) return;
    try {
        db()->exec("CREATE TABLE IF NOT EXISTS voice_lifetime (
            user_id CHAR(36) NOT NULL PRIMARY KEY,
            total_uploaded INT UNSIGNED NOT NULL DEFAULT 0,
            updated_at DATETIME NOT NULL,
            CONSTRAINT fk_voice_lifetime_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
    } catch (Throwable $e) {
    }
    $ensured = true;
}

function getVoiceLifetimeTotal(string $userId): int
{
    ensureVoiceLifetimeTable();
    try {
        $stmt = db()->prepare('SELECT total_uploaded FROM voice_lifetime WHERE user_id = ?');
        $stmt->execute([$userId]);
        $val = $stmt->fetchColumn();
        return $val !== false ? (int)$val : 0;
    } catch (Throwable $e) {
        return 0;
    }
}

function recordVoiceContribution(string $userId): void
{
    ensureVoiceLifetimeTable();
    try {
        db()->prepare('INSERT INTO voice_lifetime (user_id, total_uploaded, updated_at) VALUES (?, 1, ?)
                       ON DUPLICATE KEY UPDATE total_uploaded = total_uploaded + 1, updated_at = VALUES(updated_at)')
            ->execute([$userId, nowUtc()]);
    } catch (Throwable $e) {
    }
}

function inspectWav(string $bytes): array
{
    $length = strlen($bytes);
    if ($length < 44 || substr($bytes, 0, 4) !== 'RIFF' || substr($bytes, 8, 4) !== 'WAVE') {
        return ['error' => 'invalid'];
    }
    $fmt = null;
    $data = null;
    $pos = 12;
    while ($pos + 8 <= $length) {
        $id = substr($bytes, $pos, 4);
        $size = unpack('V', substr($bytes, $pos + 4, 4))[1];
        $body = $pos + 8;
        if ($id === 'fmt ' && $size >= 16 && $body + 16 <= $length) {
            $fmt = unpack('vformat/vchannels/Vrate/Vbyterate/valign/vbits', substr($bytes, $body, 16));
        } elseif ($id === 'data') {
            // 크기가 실제보다 크게 적힌 파일은 있는 만큼만 읽는다
            $data = substr($bytes, $body, min($size, $length - $body));
            break;
        }
        $pos = $body + $size + ($size % 2);
    }
    if ($fmt === null || $data === null) {
        return ['error' => 'invalid'];
    }
    if ($fmt['format'] !== 1 || $fmt['channels'] !== 1 || $fmt['rate'] !== VOICE_SAMPLE_RATE || $fmt['bits'] !== 16) {
        return ['error' => 'format'];
    }
    $count = intdiv(strlen($data), 2);
    if ($count < 1) {
        return ['error' => 'invalid'];
    }
    $peak = 0;
    foreach (unpack('v*', substr($data, 0, $count * 2)) as $u) {
        $s = $u >= 32768 ? $u - 65536 : $u;
        $peak = max($peak, abs($s));
    }
    return ['ms' => intdiv($count * 1000, VOICE_SAMPLE_RATE), 'peak' => $peak];
}

function handleVoiceUpload()
{
    $user = requireUser();
    $s = voiceSettings();

    if (($_POST['consent'] ?? '') !== '1') {
        fail(400, 'consent_required', '녹음을 올리려면 먼저 동의해 주세요.');
    }
    $kind = (string)($_POST['kind'] ?? '');
    if (!in_array($kind, VOICE_KINDS, true)) {
        fail(400, 'invalid', '녹음 종류를 확인해 주세요.');
    }
    if ($kind === 'wake') {
        $text = VOICE_WAKE_TEXT;
    } else {
        $text = trim((string)($_POST['text'] ?? ''));
        $length = textLength($text);
        if ($length < 2 || $length > 60) {
            fail(400, 'invalid', '읽은 문장을 확인해 주세요.');
        }
    }

    $file = $_FILES['audio'] ?? null;
    $error = $file['error'] ?? UPLOAD_ERR_NO_FILE;
    if ($error === UPLOAD_ERR_INI_SIZE || $error === UPLOAD_ERR_FORM_SIZE) {
        fail(413, 'audio_too_large', '녹음 용량이 너무 큽니다. 더 짧게 다시 녹음해 주세요.');
    }
    $tmp = (string)($file['tmp_name'] ?? '');
    if ($error !== UPLOAD_ERR_OK || !is_uploaded_file($tmp)) {
        fail(400, 'audio_invalid', '녹음을 올리지 못했습니다. 다시 시도해 주세요.', 'upload error ' . $error);
    }
    if ((int)($file['size'] ?? 0) > $s['max_bytes']) {
        fail(413, 'audio_too_large', '녹음 용량이 너무 큽니다. 더 짧게 다시 녹음해 주세요.');
    }
    $bytes = (string)file_get_contents($tmp);

    $info = inspectWav($bytes);
    if (isset($info['error'])) {
        fail(400, 'audio_invalid', '녹음 형식이 올바르지 않습니다. 앱을 최신으로 바꾼 뒤 다시 시도해 주세요.', 'wav: ' . $info['error']);
    }
    if ($info['ms'] < $s['min_ms'] || $info['ms'] > $s['max_ms']) {
        fail(400, 'audio_length', '녹음 길이가 맞지 않습니다. 호출어만 짧게 말해 다시 녹음해 주세요.');
    }
    if ($info['peak'] < $s['min_peak']) {
        fail(400, 'audio_quiet', '소리가 너무 작게 녹음되었습니다. 조금 더 크게 말해 다시 녹음해 주세요.');
    }

    if (strtotime($user['created_at']) > time() - $s['min_account_hours'] * 3600) {
        fail(403, 'new_account', '처음 가입한 직후에는 올릴 수 없습니다. 잠시 뒤에 다시 시도해 주세요.');
    }
    $count = db()->prepare('SELECT COUNT(*) FROM voice_samples WHERE user_id = ? AND created_at > ?');
    $count->execute([$user['id'], date('Y-m-d H:i:s', time() - 86400)]);
    if ((int)$count->fetchColumn() >= $s['per_day']) {
        fail(429, 'rate_limit', '오늘 올릴 수 있는 녹음을 모두 올렸습니다. 도와주셔서 고맙습니다. 내일 다시 올려 주세요.');
    }
    $currentSamples = db()->prepare('SELECT COUNT(*) FROM voice_samples WHERE user_id = ?');
    $currentSamples->execute([$user['id']]);
    $currentCount = (int)$currentSamples->fetchColumn();
    $lifetimeCount = getVoiceLifetimeTotal($user['id']);
    $effectiveTotal = max($currentCount, $lifetimeCount);
    if ($s['per_user'] > 0 && $effectiveTotal >= $s['per_user']) {
        fail(429, 'rate_limit', '충분히 도와주셔서 더 이상 받지 않습니다. 고맙습니다.');
    }

    if (!is_dir($s['dir']) && !@mkdir($s['dir'], 0755, true) && !is_dir($s['dir'])) {
        fail(500, 'server_error', '서버에 문제가 생겼습니다. 잠시 뒤에 다시 시도해 주세요.', 'cannot create ' . $s['dir']);
    }
    // 파일 이름은 서버가 정한 무작위 값 + .wav뿐이다 (원래 이름은 쓰지 않는다)
    $name = bin2hex(random_bytes(16)) . '.wav';
    if (@file_put_contents($s['dir'] . DIRECTORY_SEPARATOR . $name, $bytes, LOCK_EX) === false) {
        fail(500, 'server_error', '서버에 문제가 생겼습니다. 잠시 뒤에 다시 시도해 주세요.', 'cannot write to ' . $s['dir']);
    }
    try {
        db()->prepare('INSERT INTO voice_samples (user_id, kind, text, file, duration_ms, created_at) VALUES (?, ?, ?, ?, ?, ?)')
            ->execute([$user['id'], $kind, $text, $name, $info['ms'], nowUtc()]);
        recordVoiceContribution($user['id']);
    } catch (Throwable $e) {
        deleteStoredVoice($name);
        throw $e;
    }
    respond(200, ['ok' => true] + voiceCounts($user['id']));
}

function handleVoiceStats()
{
    $user = requireUser();
    respond(200, ['ok' => true] + voiceCounts($user['id']));
}

/** 내가 올린 녹음을 모두 지운다 (파일과 기록). */
function handleVoiceDelete()
{
    $user = requireUser();
    $stmt = db()->prepare('SELECT file FROM voice_samples WHERE user_id = ?');
    $stmt->execute([$user['id']]);
    $files = $stmt->fetchAll(PDO::FETCH_COLUMN);
    foreach ($files as $file) {
        deleteStoredVoice((string)$file);
    }
    db()->prepare('DELETE FROM voice_samples WHERE user_id = ?')->execute([$user['id']]);
    respond(200, ['ok' => true, 'deleted' => count($files)] + voiceCounts($user['id']));
}

/** 내가 올린 녹음 수. wake: 호출어, other: 그 밖의 문장 */
function voiceCounts(string $userId): array
{
    $stmt = db()->prepare('SELECT kind, COUNT(*) AS n FROM voice_samples WHERE user_id = ? GROUP BY kind');
    $stmt->execute([$userId]);
    $counts = ['wake' => 0, 'other' => 0];
    foreach ($stmt->fetchAll() as $row) {
        $counts[$row['kind']] = (int)$row['n'];
    }
    $currentTotal = $counts['wake'] + $counts['other'];
    $lifetimeTotal = getVoiceLifetimeTotal($userId);
    $effectiveTotal = max($currentTotal, $lifetimeTotal);

    $s = voiceSettings();
    $todayStmt = db()->prepare('SELECT COUNT(*) FROM voice_samples WHERE user_id = ? AND created_at > ?');
    $todayStmt->execute([$userId, date('Y-m-d H:i:s', time() - 86400)]);
    $today = (int)$todayStmt->fetchColumn();

    $canUpload = true;
    $limitMessage = null;

    if ($s['per_user'] > 0 && $effectiveTotal >= $s['per_user']) {
        $canUpload = false;
        $limitMessage = '충분히 도와주셔서 더 이상 받지 않습니다. 고맙습니다!';
    } elseif ($s['per_day'] > 0 && $today >= $s['per_day']) {
        $canUpload = false;
        $limitMessage = '오늘 참여할 수 있는 녹음 한도에 도달했습니다. 도와주셔서 감사합니다. 내일 다시 참여해 주세요!';
    }

    return [
        'wake' => $counts['wake'],
        'other' => $counts['other'],
        'today' => $today,
        'can_upload' => $canUpload,
        'limit_message' => $limitMessage,
    ];
}

function deleteStoredVoice(string $name): void
{
    // 우리가 만든 이름 형식일 때만 지운다 (경로를 끼워 넣는 값 방지)
    if (preg_match('/^[0-9a-f]{32}\.wav$/', $name)) {
        @unlink(voiceSettings()['dir'] . DIRECTORY_SEPARATOR . $name);
    }
}

/** 점검용: voice_samples 표가 있고 읽을 수 있는지 */
function voiceTableExists(): bool
{
    try {
        db()->query('SELECT 1 FROM voice_samples LIMIT 1');
        return true;
    } catch (Throwable $e) {
        return false;
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// 관리자 전용 데이터 동기화 (호출어 모델 추가 학습용)
// ---------------------------------------------------------------------------------------------------------------------

/** 관리자 토큰 검사 (HTTP 헤더 X-Admin-Token 또는 쿼리스트링 token) */
function requireVoiceAdmin(): void
{
    $token = config()['voice']['admin_token'] ?? '';
    if (!is_string($token) || strlen($token) < 16) {
        fail(403, 'admin_disabled', '서버에 음성 관리자 토큰이 설정되어 있지 않습니다.');
    }
    $clientToken = $_SERVER['HTTP_X_ADMIN_TOKEN'] ?? $_GET['token'] ?? '';
    if (!is_string($clientToken) || !hash_equals($token, $clientToken)) {
        fail(403, 'forbidden', '관리자 권한이 없습니다.');
    }
}

/** DB의 전체 음성 메타데이터 목록 내보내기 (JSON) */
function handleVoiceAdminExport(): void
{
    requireVoiceAdmin();
    $stmt = db()->query('SELECT id, user_id, kind, text, file, duration_ms, created_at FROM voice_samples ORDER BY id ASC');
    $rows = $stmt->fetchAll();

    respond(200, [
        'ok' => true,
        'total' => count($rows),
        'samples' => $rows,
    ]);
}

/** 요청된 음성 파일들을 즉석에서 Zip으로 압축하여 일괄 다운로드 */
function handleVoiceAdminDownload(): void
{
    requireVoiceAdmin();
    $s = voiceSettings();
    $dir = $s['dir'];

    $raw = file_get_contents('php://input');
    $data = json_decode($raw, true);
    $files = $data['files'] ?? $_POST['files'] ?? [];
    if (!is_array($files) || empty($files)) {
        fail(400, 'invalid', '다운로드할 파일 목록이 지정되지 않았습니다.');
    }

    if (!class_exists('ZipArchive')) {
        fail(500, 'zip_not_supported', '서버 PHP에 ZipArchive 확장이 활성화되어 있지 않습니다. 개별 파일 다운로드를 이용해 주세요.');
    }

    $zipFile = tempnam(sys_get_temp_dir(), 'vsync_');
    $zip = new ZipArchive();
    if ($zip->open($zipFile, ZipArchive::CREATE | ZipArchive::OVERWRITE) !== true) {
        fail(500, 'zip_error', '임시 Zip 파일을 생성하지 못했습니다.');
    }

    $added = 0;
    foreach ($files as $name) {
        if (!is_string($name)) continue;
        $clean = basename($name);
        // 보안 검사: 32자리 16진수 + .wav 규격만 허용 (경로 탈출 절대 차단)
        if (!preg_match('/^[0-9a-f]{32}\.wav$/i', $clean)) continue;

        $fullPath = $dir . DIRECTORY_SEPARATOR . $clean;
        if (is_file($fullPath)) {
            $zip->addFile($fullPath, $clean);
            $added++;
        }
    }
    $zip->close();

    if ($added === 0) {
        @unlink($zipFile);
        fail(404, 'not_found', '요청한 음성 파일이 서버 디스크에 존재하지 않습니다.');
    }

    header('Content-Type: application/zip');
    header('Content-Disposition: attachment; filename="voice_sync_' . date('Ymd_His') . '.zip"');
    header('Content-Length: ' . filesize($zipFile));
    header('Pragma: no-cache');
    header('Expires: 0');
    readfile($zipFile);
    @unlink($zipFile);
    exit;
}

/** 단일 음성 파일 개별 다운로드 (Zip 미지원 환경 백업용) */
function handleVoiceAdminFile(): void
{
    requireVoiceAdmin();
    $name = basename((string)($_GET['file'] ?? ''));
    if (!preg_match('/^[0-9a-f]{32}\.wav$/i', $name)) {
        fail(400, 'invalid', '올바른 음성 파일 이름 형식이 아닙니다.');
    }
    $path = voiceSettings()['dir'] . DIRECTORY_SEPARATOR . $name;
    if (!is_file($path)) {
        fail(404, 'not_found', '음성 파일이 서버에 없습니다.');
    }

    header('Content-Type: audio/wav');
    header('Content-Length: ' . filesize($path));
    header('Cache-Control: private, max-age=86400');
    readfile($path);
    exit;
}
