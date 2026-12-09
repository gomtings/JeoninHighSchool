<?php
/**
 * V-STYLE 커뮤니티 API (PHP 8.0+, MySQL)
 *
 *   POST api.php?r=register   {nickname}               처음 한 번 닉네임 등록 (앱이 자동으로 호출)
 *   GET  api.php?r=posts      [&before_id=N]           피드
 *   POST api.php?r=post       {content}                글쓰기
 *   POST api.php?r=comment    {post_id, content}       댓글
 *   POST api.php?r=report     {type: post|comment, id} 신고
 *   POST api.php?r=voice_upload  (multipart: consent=1, kind=wake|other, text, audio=WAV)  호출어 학습용 녹음 올리기
 *   GET  api.php?r=voice_stats                         내가 올린 녹음 수
 *   POST api.php?r=voice_delete                        내가 올린 녹음 모두 지우기
 *   POST api.php?r=tag_request   {tag_type, quantity, recipient_name, phone, address, memo, consent}  QR·NFC 태그 신청
 *   GET  api.php?r=tag_requests                        내 태그 신청 내역
 *   GET  api.php?r=weather    &lat=37.57&lon=126.98    날씨 중계 (기상청 -> Open-Meteo). 자세한 내용은 weather.php
 *   POST api.php?r=share_create {summary}              코디 공유 링크 만들기. share_inbox/share_seen/share_revoke/share_hide는 share.php
 *
 * 모든 요청에 X-Install-Id 헤더(앱이 만든 랜덤 UUID)가 필요하다. 로그인·비밀번호는 없다.
 * 성공은 {"ok":true,...}, 거절은 {"ok":false,"code":"...","message":"읽어 줄 수 있는 문장"}.
 * 응답에 다른 사용자의 설치 ID는 절대 넣지 않는다 (닉네임과 "내 것인지(mine)"만 내려보낸다).
 */
define('STYLE_API', true);
require __DIR__ . '/lib.php';
require __DIR__ . '/voice.php';
require __DIR__ . '/weather.php';
require __DIR__ . '/share.php';

try {
    $route = $_GET['r'] ?? '';
    $method = $_SERVER['REQUEST_METHOD'];

    switch ($route) {
        case 'register':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleRegister();
        case 'posts':
            if ($method !== 'GET') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleListPosts();
        case 'post':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleCreatePost();
        case 'comment':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleCreateComment();
        case 'vote':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleVotePost();
        case 'report':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleReport();
        case 'strike':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleStrike();
        case 'voice_upload':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleVoiceUpload();
        case 'voice_stats':
            if ($method !== 'GET') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleVoiceStats();
        case 'voice_delete':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleVoiceDelete();
        case 'tag_request':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleCreateTagRequest();
        case 'tag_requests':
            if ($method !== 'GET') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleListTagRequests();
        case 'weather':
            if ($method !== 'GET') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleWeather();
        case 'share_create':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleShareCreate();
        case 'share_image':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleShareImage();
        case 'share_inbox':
            if ($method !== 'GET') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleShareInbox();
        case 'share_seen':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleShareSeen();
        case 'share_revoke':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleShareRevoke();
        case 'share_hide':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleShareHide();
        case 'voice_admin_export':
            if ($method !== 'GET') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleVoiceAdminExport();
        case 'voice_admin_download':
            if ($method !== 'POST') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleVoiceAdminDownload();
        case 'voice_admin_file':
            if ($method !== 'GET') fail(405, 'invalid', '허용되지 않는 요청입니다.');
            handleVoiceAdminFile();
        case 'env':
            handleEnv();
        default:
            fail(404, 'invalid', '없는 요청입니다.');
    }
} catch (Throwable $e) {
    error_log('api error: ' . $e->getMessage());
    fail(500, 'server_error', '서버에 문제가 생겼습니다. 잠시 뒤에 다시 시도해 주세요.', get_class($e) . ': ' . $e->getMessage());
}

function handleRegister()
{
    $id = installId();
    $nickname = trim((string)(jsonBody()['nickname'] ?? ''));
    $length = textLength($nickname);
    if ($length < 2 || $length > 30 || profanityPenalty($nickname) > 0) {
        fail(400, 'invalid', '닉네임을 확인해 주세요.');
    }
    // 이미 있으면 그대로 두고, 저장된 닉네임을 돌려준다 (재설치 후 복원된 ID로 다시 등록해도 안전하다)
    db()->prepare('INSERT IGNORE INTO users (id, nickname, created_at) VALUES (?, ?, ?)')
        ->execute([$id, $nickname, nowUtc()]);
    $stmt = db()->prepare('SELECT nickname FROM users WHERE id = ?');
    $stmt->execute([$id]);
    respond(200, ['ok' => true, 'nickname' => $stmt->fetchColumn()]);
}

function allowedPostSituations(): array
{
    return ['등교/출근', '데이트', '운동', '일상'];
}

function normalizePostSituation($raw): ?string
{
    if (!is_string($raw)) return null;
    $value = trim($raw);
    if ($value === '') return null;
    if (!in_array($value, allowedPostSituations(), true)) {
        fail(400, 'invalid', '올바른 상황을 선택해 주세요.');
    }
    return $value;
}

/** 004_post_outfit.sql 마이그레이션 적용 전에도 500 오류 없이 동작하도록 컬럼 존재 여부를 한 번만 확인한다. */
function postHasOutfitColumns(): bool
{
    static $ready = null;
    if ($ready !== null) return $ready;
    $stmt = db()->query("SHOW COLUMNS FROM posts LIKE 'situation'");
    $ready = $stmt !== false && $stmt->fetch() !== false;
    return $ready;
}

/** 005_post_poll.sql 마이그레이션 적용 전에도 500 오류 없이 동작하도록 투표 컬럼/테이블 존재 여부를 한 번만 확인한다. */
function postHasPollColumns(): bool
{
    static $ready = null;
    if ($ready !== null) return $ready;
    $col = db()->query("SHOW COLUMNS FROM posts LIKE 'poll_a'");
    $tbl = db()->query("SHOW TABLES LIKE 'post_votes'");
    $ready = $col !== false && $col->fetch() !== false && $tbl !== false && $tbl->fetch() !== false;
    return $ready;
}

function fetchPollStats(array $postIds, string $viewerId): array
{
    if (!$postIds) return [];
    $stats = [];
    foreach ($postIds as $pid) {
        $stats[(int)$pid] = ['count_a' => 0, 'count_b' => 0, 'my_choice' => null];
    }
    $marks = implode(',', array_fill(0, count($postIds), '?'));
    $cs = db()->prepare(
        "SELECT post_id, choice, COUNT(*) AS cnt FROM post_votes WHERE post_id IN ($marks) GROUP BY post_id, choice"
    );
    $cs->execute($postIds);
    foreach ($cs->fetchAll() as $row) {
        $pid = (int)$row['post_id'];
        if ($row['choice'] === 'A') $stats[$pid]['count_a'] = (int)$row['cnt'];
        if ($row['choice'] === 'B') $stats[$pid]['count_b'] = (int)$row['cnt'];
    }
    $ms = db()->prepare("SELECT post_id, choice FROM post_votes WHERE user_id = ? AND post_id IN ($marks)");
    $ms->execute(array_merge([$viewerId], $postIds));
    foreach ($ms->fetchAll() as $row) {
        $pid = (int)$row['post_id'];
        $stats[$pid]['my_choice'] = $row['choice'];
    }
    return $stats;
}

function handleListPosts()
{
    $user = requireUser();
    $before = isset($_GET['before_id']) ? (int)$_GET['before_id'] : 0;
    $limit = min(max((int)($_GET['limit'] ?? 20), 1), 50);
    $situation = isset($_GET['situation']) ? normalizePostSituation($_GET['situation']) : null;
    $hasOutfitCols = postHasOutfitColumns();
    $hasPollCols = postHasPollColumns();

    $cols = ['p.id', 'p.content', 'p.image', 'p.image_alt', 'p.user_id', 'u.nickname'];
    if ($hasOutfitCols) {
        $cols[] = 'p.situation';
        $cols[] = 'p.outfit_summary';
    }
    if ($hasPollCols) {
        $cols[] = 'p.poll_a';
        $cols[] = 'p.poll_b';
    }
    $selectCols = implode(', ', $cols);

    $where = ['p.hidden = 0'];
    $params = [];
    if ($before > 0) {
        $where[] = 'p.id < ?';
        $params[] = $before;
    }
    if ($hasOutfitCols && $situation !== null) {
        $where[] = 'p.situation = ?';
        $params[] = $situation;
    }

    $sql = "SELECT $selectCols FROM posts p JOIN users u ON u.id = p.user_id WHERE "
        . implode(' AND ', $where) . ' ORDER BY p.id DESC LIMIT ' . $limit;
    $stmt = db()->prepare($sql);
    $stmt->execute($params);
    $rows = $stmt->fetchAll();

    $commentsByPost = [];
    $pollStats = [];
    if ($rows) {
        $ids = array_column($rows, 'id');
        $marks = implode(',', array_fill(0, count($ids), '?'));
        $cs = db()->prepare(
            "SELECT c.id, c.post_id, c.content, c.user_id, u.nickname FROM comments c JOIN users u ON u.id = c.user_id
             WHERE c.hidden = 0 AND c.post_id IN ($marks) ORDER BY c.id ASC"
        );
        $cs->execute($ids);
        foreach ($cs->fetchAll() as $c) {
            $commentsByPost[$c['post_id']][] = commentJson($c, $user['id']);
        }
        if ($hasPollCols) {
            $pollIds = array_values(array_column(
                array_filter($rows, fn($r) => !empty($r['poll_a']) && !empty($r['poll_b'])),
                'id'
            ));
            $pollStats = fetchPollStats($pollIds, $user['id']);
        }
    }

    $posts = array_map(function ($r) use ($commentsByPost, $pollStats, $user) {
        $pid = (int)$r['id'];
        $pollA = $r['poll_a'] ?? null;
        $pollB = $r['poll_b'] ?? null;
        $poll = ($pollA !== null && $pollA !== '' && $pollB !== null && $pollB !== '')
            ? [
                'a' => $pollA,
                'b' => $pollB,
                'count_a' => $pollStats[$pid]['count_a'] ?? 0,
                'count_b' => $pollStats[$pid]['count_b'] ?? 0,
                'my_choice' => $pollStats[$pid]['my_choice'] ?? null,
            ]
            : null;
        return [
            'id' => $pid,
            'nickname' => $r['nickname'],
            'content' => $r['content'],
            'image_url' => imageUrl($r['image']),
            'image_alt' => $r['image_alt'],
            'situation' => $r['situation'] ?? null,
            'outfit_summary' => $r['outfit_summary'] ?? null,
            'poll' => $poll,
            'mine' => $r['user_id'] === $user['id'],
            'comments' => $commentsByPost[$r['id']] ?? [],
        ];
    }, $rows);
    respond(200, [
        'ok' => true,
        'posts' => $posts,
        'penalty' => userPenaltyPayload($user),
    ]);
}

/**
 * 온디바이스 비속어 필터가 변형 욕설을 차단했을 때 서버 DB(strike_score, restricted_until)에도 벌점을 동기화한다.
 */
function handleStrike()
{
    $user = requireUser();
    $body = jsonBody();
    $rawPenalty = round((float)($body['penalty'] ?? 0.0), 1);
    if (!in_array($rawPenalty, [1.0, 1.5], true)) {
        fail(400, 'invalid', '올바른 벌점 요청이 아닙니다.');
    }
    [$score, $until] = addStrike($user['id'], $rawPenalty);
    $updatedUser = [
        'strike_score' => $score,
        'restricted_until' => $until ?? ($user['restricted_until'] ?? null),
    ];
    respond(200, [
        'ok' => true,
        'penalty' => userPenaltyPayload($updatedUser),
    ]);
}

function commentJson(array $row, string $viewerId): array
{
    return [
        'id' => (int)$row['id'],
        'nickname' => $row['nickname'],
        'content' => $row['content'],
        'mine' => $row['user_id'] === $viewerId,
    ];
}

/**
 * 글쓰기. 글만 올릴 때는 JSON({content}), 사진과 함께 올릴 때는 multipart/form-data(content, image, image_alt)로 받는다.
 */
function handleCreatePost()
{
    $user = requireUser();
    requireNotRestricted($user);

    $isMultipart = stripos($_SERVER['CONTENT_TYPE'] ?? '', 'multipart/form-data') === 0;
    if ($isMultipart) {
        $rawContent = $_POST['content'] ?? null;
        $rawAlt = $_POST['image_alt'] ?? '';
        $rawSituation = $_POST['situation'] ?? '';
        $rawOutfitSummary = $_POST['outfit_summary'] ?? '';
        $rawPollA = $_POST['poll_a'] ?? '';
        $rawPollB = $_POST['poll_b'] ?? '';
        $file = $_FILES['image'] ?? null;
        if ($file !== null && ($file['error'] ?? UPLOAD_ERR_NO_FILE) === UPLOAD_ERR_NO_FILE) {
            $file = null;
        }
    } else {
        $body = jsonBody();
        $rawContent = $body['content'] ?? null;
        $rawAlt = '';
        $rawSituation = $body['situation'] ?? '';
        $rawOutfitSummary = $body['outfit_summary'] ?? '';
        $rawPollA = $body['poll_a'] ?? '';
        $rawPollB = $body['poll_b'] ?? '';
        $file = null;
    }

    $content = checkContent($user, $rawContent, 1000);
    $alt = null;
    if ($file !== null && is_string($rawAlt) && trim($rawAlt) !== '') {
        $alt = checkContent($user, $rawAlt, 300);
    }
    $situation = normalizePostSituation($rawSituation);
    $outfitSummary = null;
    if (is_string($rawOutfitSummary) && trim($rawOutfitSummary) !== '') {
        $outfitSummary = checkContent($user, $rawOutfitSummary, 200);
    }
    $hasPollInputA = is_string($rawPollA) && trim($rawPollA) !== '';
    $hasPollInputB = is_string($rawPollB) && trim($rawPollB) !== '';
    if ($hasPollInputA !== $hasPollInputB) {
        fail(400, 'invalid', '투표 선택지 1번과 2번을 모두 입력해 주세요.');
    }
    $pollA = $hasPollInputA ? checkContent($user, $rawPollA, 120) : null;
    $pollB = $hasPollInputB ? checkContent($user, $rawPollB, 120) : null;
    requireWithinRate($user, 'post');

    $hasOutfitCols = postHasOutfitColumns();
    $hasPollCols = postHasPollColumns();
    $image = $file !== null ? saveUploadedImage($file, $user) : null;
    try {
        if ($hasOutfitCols && $hasPollCols) {
            db()->prepare('INSERT INTO posts (user_id, content, image, image_alt, situation, outfit_summary, poll_a, poll_b, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)')
                ->execute([$user['id'], $content, $image, $alt, $situation, $outfitSummary, $pollA, $pollB, nowUtc()]);
        } elseif ($hasOutfitCols) {
            db()->prepare('INSERT INTO posts (user_id, content, image, image_alt, situation, outfit_summary, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)')
                ->execute([$user['id'], $content, $image, $alt, $situation, $outfitSummary, nowUtc()]);
        } else {
            db()->prepare('INSERT INTO posts (user_id, content, image, image_alt, created_at) VALUES (?, ?, ?, ?, ?)')
                ->execute([$user['id'], $content, $image, $alt, nowUtc()]);
        }
    } catch (Throwable $e) {
        if ($image !== null) deleteStoredImage($image);
        throw $e;
    }
    $pollOut = ($hasPollCols && $pollA !== null && $pollB !== null)
        ? ['a' => $pollA, 'b' => $pollB, 'count_a' => 0, 'count_b' => 0, 'my_choice' => null]
        : null;
    respond(200, ['ok' => true, 'post' => [
        'id' => (int)db()->lastInsertId(),
        'nickname' => $user['nickname'],
        'content' => $content,
        'image_url' => imageUrl($image),
        'image_alt' => $alt,
        'situation' => $hasOutfitCols ? $situation : null,
        'outfit_summary' => $hasOutfitCols ? $outfitSummary : null,
        'poll' => $pollOut,
        'mine' => true,
        'comments' => [],
    ]]);
}

function handleVotePost()
{
    $user = requireUser();
    requireNotRestricted($user);
    if (!postHasPollColumns()) {
        fail(503, 'unavailable', '투표 기능이 아직 준비되지 않았습니다.');
    }
    $body = jsonBody();
    $postId = (int)($body['post_id'] ?? 0);
    $choice = strtoupper(trim((string)($body['choice'] ?? '')));
    if ($postId <= 0 || !in_array($choice, ['A', 'B'], true)) {
        fail(400, 'invalid', '올바른 투표 항목을 선택해 주세요.');
    }

    $stmt = db()->prepare('SELECT poll_a, poll_b FROM posts WHERE id = ? AND hidden = 0');
    $stmt->execute([$postId]);
    $post = $stmt->fetch();
    if (!$post || empty($post['poll_a']) || empty($post['poll_b'])) {
        fail(404, 'not_found', '투표할 수 없는 게시물입니다.');
    }

    db()->prepare(
        'INSERT INTO post_votes (post_id, user_id, choice, created_at) VALUES (?, ?, ?, ?)
         ON DUPLICATE KEY UPDATE choice = VALUES(choice), created_at = VALUES(created_at)'
    )->execute([$postId, $user['id'], $choice, nowUtc()]);

    $stats = fetchPollStats([$postId], $user['id'])[$postId] ?? ['count_a' => 0, 'count_b' => 0, 'my_choice' => $choice];
    respond(200, ['ok' => true, 'poll' => [
        'a' => $post['poll_a'],
        'b' => $post['poll_b'],
        'count_a' => $stats['count_a'],
        'count_b' => $stats['count_b'],
        'my_choice' => $stats['my_choice'],
    ]]);
}

function handleCreateComment()
{
    $user = requireUser();
    requireNotRestricted($user);
    $body = jsonBody();
    $postId = (int)($body['post_id'] ?? 0);
    $content = checkContent($user, $body['content'] ?? null, 500);
    requireWithinRate($user, 'comment');

    $exists = db()->prepare('SELECT 1 FROM posts WHERE id = ? AND hidden = 0');
    $exists->execute([$postId]);
    if (!$exists->fetchColumn()) {
        fail(404, 'not_found', '이미 없어진 게시물입니다.');
    }

    db()->prepare('INSERT INTO comments (post_id, user_id, content, created_at) VALUES (?, ?, ?, ?)')
        ->execute([$postId, $user['id'], $content, nowUtc()]);
    respond(200, ['ok' => true, 'comment' => commentJson([
        'id' => db()->lastInsertId(),
        'content' => $content,
        'nickname' => $user['nickname'],
        'user_id' => $user['id'],
    ], $user['id'])]);
}

function handleReport()
{
    $user = requireUser();
    $body = jsonBody();
    $type = $body['type'] ?? '';
    $targetId = (int)($body['id'] ?? 0);
    if (!in_array($type, ['post', 'comment'], true) || $targetId <= 0) {
        fail(400, 'invalid', '신고할 대상을 확인해 주세요.');
    }
    $table = $type === 'post' ? 'posts' : 'comments';

    $stmt = db()->prepare("SELECT user_id, hidden FROM $table WHERE id = ?");
    $stmt->execute([$targetId]);
    $target = $stmt->fetch();
    if (!$target) {
        fail(404, 'not_found', '이미 없어진 내용입니다.');
    }
    if ($target['user_id'] === $user['id']) {
        fail(400, 'invalid', '내가 쓴 글은 신고할 수 없습니다.');
    }

    // 같은 사람의 중복 신고는 1건으로 센다
    db()->prepare('INSERT IGNORE INTO reports (target_type, target_id, reporter_id, created_at) VALUES (?, ?, ?, ?)')
        ->execute([$type, $targetId, $user['id'], nowUtc()]);

    // 숨김 판단에는 가입 후 일정 시간이 지난 계정의 신고만 센다 (새 계정을 여러 개 만들어 남의 글을 숨기는 것을 막는다)
    $count = db()->prepare(
        'SELECT COUNT(*) FROM reports r JOIN users u ON u.id = r.reporter_id
         WHERE r.target_type = ? AND r.target_id = ? AND u.created_at < ?'
    );
    $count->execute([$type, $targetId, date('Y-m-d H:i:s', time() - (int)config()['limits']['new_account_hours'] * 3600)]);
    if ((int)$target['hidden'] === 0 && (int)$count->fetchColumn() >= (int)config()['report_hide_threshold']) {
        db()->prepare("UPDATE $table SET hidden = 1 WHERE id = ?")->execute([$targetId]);
        addStrike($target['user_id'], 1.0);
    }
    respond(200, ['ok' => true]);
}

function ensureTagRequestsTable(): void
{
    static $ensured = false;
    if ($ensured) return;
    try {
        db()->exec("CREATE TABLE IF NOT EXISTS tag_requests (
            id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
            user_id CHAR(36) NOT NULL,
            tag_type ENUM('qr','nfc','both') NOT NULL,
            quantity TINYINT UNSIGNED NOT NULL,
            recipient_name VARCHAR(60) NOT NULL,
            phone VARCHAR(30) NOT NULL,
            address VARCHAR(300) NOT NULL,
            memo VARCHAR(200) NOT NULL DEFAULT '',
            items_json MEDIUMTEXT NULL,
            status ENUM('pending','shipped','cancelled') NOT NULL DEFAULT 'pending',
            created_at DATETIME NOT NULL,
            INDEX idx_tag_user (user_id, created_at),
            CONSTRAINT fk_tag_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
        $col = db()->query("SHOW COLUMNS FROM tag_requests LIKE 'items_json'")->fetch();
        if (!$col) {
            db()->exec("ALTER TABLE tag_requests ADD COLUMN items_json MEDIUMTEXT NULL AFTER memo");
        }
    } catch (Throwable $e) {
    }
    $ensured = true;
}

function handleCreateTagRequest()
{
    $user = requireUser();
    requireNotRestricted($user);
    ensureTagRequestsTable();
    $body = jsonBody();

    if (($body['consent'] ?? false) !== true) {
        fail(400, 'consent_required', '배송 및 사전 태그 등록을 위한 정보 수집·이용에 동의해 주세요.');
    }

    $tagType = (string)($body['tag_type'] ?? '');
    if (!in_array($tagType, ['qr', 'nfc', 'both'], true)) {
        fail(400, 'invalid', '태그 종류(QR, NFC, 세트)를 올바르게 선택해 주세요.');
    }

    $rawItems = $body['items'] ?? null;
    if (!is_array($rawItems) || count($rawItems) < 1 || count($rawItems) > 50) {
        fail(400, 'invalid', '태그로 만들 옷 목록을 1벌 이상 50벌 이하로 선택해 주세요.');
    }

    $sanitizedItems = [];
    $seenIds = [];
    foreach ($rawItems as $entry) {
        if (!is_array($entry)) {
            fail(400, 'invalid', '옷 목록 형식이 올바르지 않습니다.');
        }
        $itemId = filter_var($entry['id'] ?? null, FILTER_VALIDATE_INT);
        if ($itemId === false || $itemId <= 0) {
            fail(400, 'invalid', '옷 식별 번호가 올바르지 않습니다.');
        }
        if (isset($seenIds[$itemId])) {
            continue;
        }
        $seenIds[$itemId] = true;
        $label = trim((string)($entry['label'] ?? ''));
        $labelLen = textLength($label);
        if ($labelLen < 1 || $labelLen > 80) {
            fail(400, 'invalid', '옷 이름 길이가 올바르지 않습니다.');
        }
        $category = trim((string)($entry['category'] ?? ''));
        $catLen = textLength($category);
        if ($catLen < 1 || $catLen > 20) {
            fail(400, 'invalid', '옷 종류 형식이 올바르지 않습니다.');
        }
        $sanitizedItems[] = [
            'id' => (int)$itemId,
            'uri' => 'vstyle://item/' . (int)$itemId,
            'category' => $category,
            'label' => $label,
        ];
    }
    if (count($sanitizedItems) < 1) {
        fail(400, 'invalid', '태그로 만들 옷을 1벌 이상 선택해 주세요.');
    }
    $quantity = count($sanitizedItems);

    $recipient = trim((string)($body['recipient_name'] ?? ''));
    $recipientLen = textLength($recipient);
    if ($recipientLen < 1 || $recipientLen > 60) {
        fail(400, 'invalid', '수령인 이름을 1자 이상 60자 이하로 입력해 주세요.');
    }

    $phone = trim((string)($body['phone'] ?? ''));
    if (!preg_match('/^[0-9+\-\s()]{7,25}$/', $phone)) {
        fail(400, 'invalid', '연락처 형식을 확인해 주세요.');
    }

    $address = trim((string)($body['address'] ?? ''));
    $addressLen = textLength($address);
    if ($addressLen < 5 || $addressLen > 300) {
        fail(400, 'invalid', '배송 주소를 5자 이상 300자 이하로 입력해 주세요.');
    }

    $memo = trim((string)($body['memo'] ?? ''));
    $memoLen = textLength($memo);
    if ($memoLen < 0 || $memoLen > 200) {
        fail(400, 'invalid', '요청 메모는 200자 이하로 입력해 주세요.');
    }
    if ($memo !== '' && profanityPenalty($memo) > 0) {
        fail(422, 'profanity', '요청 메모에 부적절한 표현이 있습니다.');
    }

    $maxPerDay = (int)(config()['limits']['tag_request'] ?? 3);
    $countStmt = db()->prepare('SELECT COUNT(*) FROM tag_requests WHERE user_id = ? AND created_at > ?');
    $countStmt->execute([$user['id'], date('Y-m-d H:i:s', time() - 86400)]);
    if ((int)$countStmt->fetchColumn() >= $maxPerDay) {
        fail(429, 'rate_limit', '하루에 신청할 수 있는 태그 요청 횟수를 모두 썼습니다. 내일 다시 신청해 주세요.');
    }

    $itemsJson = json_encode($sanitizedItems, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    if ($itemsJson === false) {
        fail(500, 'server_error', '옷 목록을 저장하지 못했습니다.');
    }

    $createdAt = nowUtc();
    db()->prepare(
        'INSERT INTO tag_requests (user_id, tag_type, quantity, recipient_name, phone, address, memo, items_json, status, created_at)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)'
    )->execute([$user['id'], $tagType, $quantity, $recipient, $phone, $address, $memo, $itemsJson, 'pending', $createdAt]);

    respond(200, [
        'ok' => true,
        'request' => [
            'id' => (int)db()->lastInsertId(),
            'tag_type' => $tagType,
            'quantity' => $quantity,
            'status' => 'pending',
            'created_at' => $createdAt,
        ],
    ]);
}

function handleListTagRequests()
{
    $user = requireUser();
    ensureTagRequestsTable();
    $stmt = db()->prepare(
        'SELECT id, tag_type, quantity, status, created_at
         FROM tag_requests
         WHERE user_id = ?
         ORDER BY id DESC
         LIMIT 20'
    );
    $stmt->execute([$user['id']]);
    $items = array_map(fn($r) => [
        'id' => (int)$r['id'],
        'tag_type' => $r['tag_type'],
        'quantity' => (int)$r['quantity'],
        'status' => $r['status'],
        'created_at' => $r['created_at'],
    ], $stmt->fetchAll());
    respond(200, ['ok' => true, 'requests' => $items]);
}

/** 서버 환경 점검. config.php의 'debug'가 켜져 있을 때만 응답한다. 사진 업로드가 되는지 확인할 때 쓴다. */
function handleEnv()
{
    if (!debugEnabled()) {
        fail(404, 'invalid', '없는 요청입니다.');
    }
    $s = imageSettings();
    $gd = function_exists('gd_info') ? gd_info() : [];
    respond(200, [
        'ok' => true,
        'php' => PHP_VERSION,
        'extensions' => [
            'gd' => extension_loaded('gd'),
            'mbstring' => extension_loaded('mbstring'),
            'pdo_mysql' => extension_loaded('pdo_mysql'),
        ],
        'gd' => [
            'jpeg' => (bool)($gd['JPEG Support'] ?? false),
            'png' => (bool)($gd['PNG Support'] ?? false),
            'webp' => (bool)($gd['WebP Support'] ?? false),
        ],
        'uploads' => [
            'file_uploads' => (bool)ini_get('file_uploads'),
            'upload_max_filesize' => ini_get('upload_max_filesize'),
            'post_max_size' => ini_get('post_max_size'),
            'memory_limit' => ini_get('memory_limit'),
            'dir' => $s['dir'],
            'dir_exists' => is_dir($s['dir']),
            'dir_writable' => is_dir($s['dir']) ? is_writable($s['dir']) : is_writable(dirname($s['dir'])),
        ],
        'voice' => [
            'dir' => voiceSettings()['dir'],
            'dir_exists' => is_dir(voiceSettings()['dir']),
            'dir_writable' => is_dir(voiceSettings()['dir']) ? is_writable(voiceSettings()['dir']) : is_writable(dirname(voiceSettings()['dir'])),
            'table_exists' => voiceTableExists(),
        ],
    ]);
}
