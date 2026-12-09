<?php
if (!defined('STYLE_API')) { http_response_code(403); exit; }

/**
 * 날씨 중계 (api.php?r=weather&lat=37.57&lon=126.98)
 *
 * 앱은 날씨 서버(기상청, Open-Meteo)에 직접 가지 않고 이 서버에 묻는다. 그래서 기상청 키가 앱(APK)에 들어가지 않는다.
 *
 *   1) 설치 ID와 하루 호출 한도(사용자별, IP별)를 확인한다.
 *   2) 같은 지역 칸의 값이 캐시에 있으면 그대로 돌려준다. 기상청 초단기예보는 한 시간에 한 번만 새로 나오므로,
 *      같은 발표 시각의 값은 모든 사용자가 함께 쓰고 다음 발표가 나올 때까지 서버를 다시 부르지 않는다.
 *   3) 없으면 기상청(한국, 키가 있을 때) -> Open-Meteo 순서로 받아 온다. 둘 다 실패하면 3시간 이내의 낡은 값을 쓴다.
 *   4) 날씨 상태는 clear | cloudy | rain | snow | fog | thunder 여섯 가지로 통일해서 돌려준다.
 *
 * 응답: {"ok":true,"temp":11,"condition":"cloudy","source":"kma","ageSec":412,"stale":false,"attribution":"출처: 기상청"}
 *
 * 개인정보: 좌표는 약 5km 단위로 뭉쳐서 쓰고 사용자별로 저장하지 않는다. 호출 기록에는 설치 ID와
 * 하루 단위로 바뀌는 IP 해시, 시각만 남긴다. 기상청 키는 config.php에만 둔다.
 */

const WEATHER_KMA_URL = 'https://apihub.kma.go.kr/api/typ02/openApi/VilageFcstInfoService_2.0/getUltraSrtFcst';
const WEATHER_OPEN_METEO_URL = 'https://api.open-meteo.com/v1/forecast';
const WEATHER_ATTRIBUTION = [
    'kma' => '출처: 기상청',
    'open_meteo' => 'Weather data by Open-Meteo.com (CC BY 4.0)',
];

/** 설정(config.php의 'weather')에 빠진 값은 기본값을 쓴다. 기상청 키가 없으면 Open-Meteo만 쓴다. */
function weatherConfig(): array
{
    $w = config()['weather'] ?? [];
    $w = is_array($w) ? $w : [];
    $upstream = is_array($w['upstream_day'] ?? null) ? $w['upstream_day'] : [];
    return [
        'kma_key' => (string)($w['kma_key'] ?? ''),
        'open_meteo_ttl' => (int)($w['open_meteo_ttl'] ?? 1800),
        'per_user_day' => (int)($w['per_user_day'] ?? 100),
        'per_ip_day' => (int)($w['per_ip_day'] ?? 1000),
        'stale_seconds' => (int)($w['stale_seconds'] ?? 10800),
        'upstream_day' => [
            'kma' => (int)($upstream['kma'] ?? 15000),
            'open_meteo' => (int)($upstream['open_meteo'] ?? 5000),
        ],
    ];
}

// ---------------------------------------------------------------------------------------------
// 순수 함수 (DB와 네트워크 없이 테스트한다)
// ---------------------------------------------------------------------------------------------

function weatherValidCoords($lat, $lon): bool
{
    return is_float($lat) && is_float($lon) && is_finite($lat) && is_finite($lon)
        && $lat >= -90.0 && $lat <= 90.0 && $lon >= -180.0 && $lon <= 180.0;
}

/** 0.05도(약 5km) 단위로 뭉친다. 정확한 위치는 서버가 알 필요가 없다. */
function weatherRoundCoord(float $v): float
{
    return round($v * 20) / 20;
}

/**
 * 위도·경도를 기상청 동네예보 격자 번호 [nx, ny]로 바꾼다(기상청 공개 람베르트 정각 원추 도법). 한국 밖이면 null.
 * 앱에 있던 같은 이름의 계산을 옮긴 것이다. 서울 [60,127], 부산 [98,76]으로 확인한다.
 */
function weatherKmaGrid(float $lat, float $lon): ?array
{
    if ($lat < 32.5 || $lat > 39.5 || $lon < 123.5 || $lon > 132.5) return null;
    $degrad = M_PI / 180.0;
    $re = 6371.00877 / 5.0;
    $slat1 = 30.0 * $degrad;
    $slat2 = 60.0 * $degrad;
    $olon = 126.0 * $degrad;
    $olat = 38.0 * $degrad;

    $sn = tan(M_PI * 0.25 + $slat2 * 0.5) / tan(M_PI * 0.25 + $slat1 * 0.5);
    $sn = log(cos($slat1) / cos($slat2)) / log($sn);
    $sf = tan(M_PI * 0.25 + $slat1 * 0.5);
    $sf = pow($sf, $sn) * cos($slat1) / $sn;
    $ro = tan(M_PI * 0.25 + $olat * 0.5);
    $ro = $re * $sf / pow($ro, $sn);
    $ra = tan(M_PI * 0.25 + $lat * $degrad * 0.5);
    $ra = $re * $sf / pow($ra, $sn);
    $theta = $lon * $degrad - $olon;
    if ($theta > M_PI) $theta -= 2.0 * M_PI;
    if ($theta < -M_PI) $theta += 2.0 * M_PI;
    $theta *= $sn;

    return [
        (int)floor($ra * sin($theta) + 43.0 + 0.5),
        (int)floor($ro - $ra * cos($theta) + 136.0 + 0.5),
    ];
}

/** 캐시 칸 이름. 한국은 기상청 격자, 그 밖은 0.05도 단위 좌표. */
function weatherCellKey(float $lat, float $lon): string
{
    $grid = weatherKmaGrid($lat, $lon);
    if ($grid !== null) return 'g' . $grid[0] . '_' . $grid[1];
    return 'c' . (int)round($lat * 20) . '_' . (int)round($lon * 20);
}

/**
 * 초단기예보는 매시 30분 자료를 만들어 15분 뒤(45분)부터 받을 수 있다. $now에 받을 수 있는 가장 최근 발표를 돌려준다.
 * 'next_available'은 다음 발표를 받을 수 있게 되는 시각이다(이때까지 같은 값을 모두가 쓴다).
 * 예: 14시 50분 -> 14시 30분 발표, 다음 발표는 15시 45분부터. 14시 44분 -> 13시 30분 발표.
 */
function weatherKmaBase(int $now): array
{
    $t = $now - 900;
    $minute = (int)date('i', $t);
    $base = $minute >= 30
        ? mktime((int)date('G', $t), 30, 0, (int)date('n', $t), (int)date('j', $t), (int)date('Y', $t))
        : mktime((int)date('G', $t) - 1, 30, 0, (int)date('n', $t), (int)date('j', $t), (int)date('Y', $t));
    return [
        'date' => date('Ymd', $base),
        'time' => date('Hi', $base),
        'next_available' => $base + 3600 + 900,
    ];
}

/** 기상청 코드를 날씨 상태로. 강수형태(PTY) 0 없음, 1 비, 2 비/눈, 3 눈, 5 빗방울, 6 빗방울눈날림, 7 눈날림. 하늘상태(SKY) 1 맑음, 3 구름많음, 4 흐림. */
function weatherKmaCondition(?int $sky, ?int $pty, ?float $lightning): string
{
    if (($lightning ?? 0.0) > 0.0) return 'thunder';
    if ($pty === 1 || $pty === 2 || $pty === 5) return 'rain';
    if ($pty === 3 || $pty === 6 || $pty === 7) return 'snow';
    if ($sky === 1) return 'clear';
    return 'cloudy';
}

/** Open-Meteo(WMO) 날씨 코드를 날씨 상태로. */
function weatherWmoCondition(int $code): string
{
    if ($code === 0) return 'clear';
    if ($code >= 1 && $code <= 3) return 'cloudy';
    if ($code === 45 || $code === 48) return 'fog';
    if (in_array($code, [51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82], true)) return 'rain';
    if (in_array($code, [71, 73, 75, 77, 85, 86], true)) return 'snow';
    if (in_array($code, [95, 96, 99], true)) return 'thunder';
    return 'cloudy';
}

/** 기상청 초단기예보 응답에서 가장 이른 예보 시각의 기온·날씨 상태를 읽는다. 오류 응답이면 null. */
function weatherParseKma(string $json): ?array
{
    $data = json_decode($json, true);
    $response = is_array($data) ? ($data['response'] ?? null) : null;
    if (!is_array($response) || (string)($response['header']['resultCode'] ?? '') !== '00') return null;
    $items = $response['body']['items']['item'] ?? null;
    if (!is_array($items)) return null;

    $byTime = [];
    foreach ($items as $it) {
        if (!is_array($it) || !isset($it['fcstDate'], $it['fcstTime'], $it['category'], $it['fcstValue'])) continue;
        $byTime[$it['fcstDate'] . $it['fcstTime']][(string)$it['category']] = (string)$it['fcstValue'];
    }
    ksort($byTime);
    foreach ($byTime as $values) {
        if (!isset($values['T1H']) || !is_numeric($values['T1H'])) continue;
        return [
            'temp' => (int)$values['T1H'],
            'cond' => weatherKmaCondition(
                isset($values['SKY']) && is_numeric($values['SKY']) ? (int)$values['SKY'] : null,
                isset($values['PTY']) && is_numeric($values['PTY']) ? (int)$values['PTY'] : null,
                isset($values['LGT']) && is_numeric($values['LGT']) ? (float)$values['LGT'] : null
            ),
        ];
    }
    return null;
}

/** Open-Meteo 응답(current_weather)에서 기온과 날씨 상태를 읽는다. 형식이 다르면 null. */
function weatherParseOpenMeteo(string $json): ?array
{
    $data = json_decode($json, true);
    $cw = is_array($data) ? ($data['current_weather'] ?? null) : null;
    if (!is_array($cw) || !isset($cw['temperature'], $cw['weathercode']) || !is_numeric($cw['temperature']) || !is_numeric($cw['weathercode'])) {
        return null;
    }
    return ['temp' => (int)$cw['temperature'], 'cond' => weatherWmoCondition((int)$cw['weathercode'])];
}

/** 이 값을 언제까지 다시 부르지 않고 쓸 수 있나. 기상청은 다음 발표가 나올 때까지(최대 1시간), Open-Meteo는 $ttl초. */
function weatherExpiresAt(string $source, int $fetchedAt, int $nextAvailable, int $ttl): int
{
    if ($source === 'kma') return max($fetchedAt + 60, min($nextAvailable, $fetchedAt + 3600));
    return $fetchedAt + max(60, $ttl);
}

function weatherIpHash(string $ip, int $now): string
{
    // 하루가 지나면 같은 IP도 다른 값이 되어, 날짜를 넘어서 추적할 수 없다
    return substr(hash_hmac('sha256', $ip, 'v-style-weather-' . date('Y-m-d', $now)), 0, 16);
}

/** 캐시 한 줄을 앱에 내려줄 응답으로. $stale이면 새로 받지 못해 낡은 값을 쓴 것이다. */
function weatherBody(array $row, bool $stale, int $now): array
{
    return [
        'ok' => true,
        'temp' => (int)$row['temp'],
        'condition' => (string)$row['cond'],
        'source' => (string)$row['source'],
        'ageSec' => max(0, $now - (int)$row['fetched_at']),
        'stale' => $stale,
        'attribution' => WEATHER_ATTRIBUTION[(string)$row['source']] ?? '',
    ];
}

// ---------------------------------------------------------------------------------------------
// 네트워크
// ---------------------------------------------------------------------------------------------

/**
 * 이번 요청에서 제공처 호출이 실패하거나 건너뛴 이유 모음. 주소와 키는 넣지 않는다.
 * config.php에 'debug' => true일 때만 502 응답의 detail로 나간다(확인이 끝나면 꺼야 한다).
 */
function weatherFailures(?string $add = null): array
{
    static $list = [];
    if ($add !== null) $list[] = $add;
    return $list;
}

/** 글자 수로 자른다. mbstring 확장이 없는 서버에서도 동작하도록 정규식을 쓴다. */
function weatherCut(string $text, int $max): string
{
    return preg_match('/^.{0,' . $max . '}/us', $text, $m) === 1 ? $m[0] : substr($text, 0, $max);
}

/** 기상청·Open-Meteo 응답 JSON의 결과 코드. 오류 이유를 알려 주려는 용도다. */
function weatherKmaResultCode(string $json): string
{
    $data = json_decode($json, true);
    if (!is_array($data)) return 'JSON 아님';
    $code = $data['response']['header']['resultCode'] ?? null;
    if ($code !== null) return 'resultCode=' . $code;
    $status = $data['result']['status'] ?? null;
    return $status !== null ? 'status=' . $status . ' ' . weatherCut((string)($data['result']['message'] ?? ''), 60) : '알 수 없는 형식';
}

/** 200이면 본문, 아니면 null. 주소에 기상청 키가 있으므로 주소는 로그에 남기지 않는다. */
function weatherHttpGet(string $url, string $label): ?string
{
    $body = false;
    $code = 0;
    $err = '';
    if (function_exists('curl_init')) {
        $ch = curl_init($url);
        curl_setopt_array($ch, [
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_CONNECTTIMEOUT => 4,
            CURLOPT_TIMEOUT => 8,
            CURLOPT_SSL_VERIFYPEER => true,
            CURLOPT_SSL_VERIFYHOST => 2,
            CURLOPT_USERAGENT => 'v-style-weather-relay/1.0',
        ]);
        $body = curl_exec($ch);
        $code = (int)curl_getinfo($ch, CURLINFO_HTTP_CODE);
        $err = curl_error($ch);
        curl_close($ch);
    } else {
        $err = '(curl 확장 없음, file_get_contents 사용)';
        $ctx = stream_context_create(['http' => ['timeout' => 8, 'ignore_errors' => true, 'header' => "User-Agent: v-style-weather-relay/1.0\r\n"]]);
        $body = @file_get_contents($url, false, $ctx);
        if ($body !== false && isset($http_response_header[0]) && preg_match('/\s(\d{3})\s/', $http_response_header[0], $m)) {
            $code = (int)$m[1];
        }
    }
    if ($body === false || $code !== 200) {
        error_log("weather upstream failed: $label http=$code");
        $why = "$label http=$code" . ($err !== '' ? ' err=' . weatherCut($err, 120) : '');
        // 응답은 왔는데 200이 아닌 경우(키 미승인 403 등) 본문의 결과 코드도 함께 남긴다
        if (is_string($body) && $body !== '') $why .= ' ' . weatherKmaResultCode($body);
        weatherFailures($why);
        return null;
    }
    return (string)$body;
}

function weatherFetchKma(array $grid, string $key, int $now): ?array
{
    $base = weatherKmaBase($now);
    $url = WEATHER_KMA_URL . '?' . http_build_query([
        'pageNo' => 1, 'numOfRows' => 100, 'dataType' => 'JSON',
        'base_date' => $base['date'], 'base_time' => $base['time'],
        'nx' => $grid[0], 'ny' => $grid[1], 'authKey' => $key,
    ]);
    $body = weatherHttpGet($url, 'kma');
    $parsed = $body === null ? null : weatherParseKma($body);
    if ($parsed === null) {
        if ($body !== null) weatherFailures('kma 응답을 해석하지 못함 ' . weatherKmaResultCode($body));
        return null;
    }
    return [
        'source' => 'kma', 'temp' => $parsed['temp'], 'cond' => $parsed['cond'],
        'fetched_at' => $now,
        'expires_at' => weatherExpiresAt('kma', $now, $base['next_available'], 0),
    ];
}

function weatherFetchOpenMeteo(float $lat, float $lon, int $now, int $ttl): ?array
{
    $url = WEATHER_OPEN_METEO_URL . '?' . http_build_query([
        'latitude' => $lat, 'longitude' => $lon, 'current_weather' => 'true',
    ]);
    $body = weatherHttpGet($url, 'open_meteo');
    $parsed = $body === null ? null : weatherParseOpenMeteo($body);
    if ($parsed === null) {
        if ($body !== null) weatherFailures('open_meteo 응답을 해석하지 못함');
        return null;
    }
    return [
        'source' => 'open_meteo', 'temp' => $parsed['temp'], 'cond' => $parsed['cond'],
        'fetched_at' => $now,
        'expires_at' => weatherExpiresAt('open_meteo', $now, 0, $ttl),
    ];
}

// ---------------------------------------------------------------------------------------------
// 데이터베이스
// ---------------------------------------------------------------------------------------------

function weatherCacheGet(string $key): ?array
{
    $stmt = db()->prepare('SELECT cell_key, source, temp, cond, fetched_at, expires_at FROM weather_cache WHERE cell_key = ?');
    $stmt->execute([$key]);
    $row = $stmt->fetch();
    return $row ?: null;
}

function weatherCachePut(string $key, array $row): void
{
    db()->prepare(
        'INSERT INTO weather_cache (cell_key, source, temp, cond, fetched_at, expires_at) VALUES (?, ?, ?, ?, ?, ?)
         ON DUPLICATE KEY UPDATE source = VALUES(source), temp = VALUES(temp), cond = VALUES(cond),
                                 fetched_at = VALUES(fetched_at), expires_at = VALUES(expires_at)'
    )->execute([$key, $row['source'], $row['temp'], $row['cond'], $row['fetched_at'], $row['expires_at']]);
}

/** 최근 24시간 호출 횟수 제한(사용자별, IP별). 통과하면 이번 호출을 기록한다. */
function weatherRequireWithinRate(array $user, string $ipHash, int $now, array $cfg): void
{
    $since = $now - 86400;
    $stmt = db()->prepare('SELECT COUNT(*) FROM weather_calls WHERE user_id = ? AND created_at > ?');
    $stmt->execute([$user['id'], $since]);
    $byUser = (int)$stmt->fetchColumn();
    $stmt = db()->prepare('SELECT COUNT(*) FROM weather_calls WHERE ip_hash = ? AND created_at > ?');
    $stmt->execute([$ipHash, $since]);
    $byIp = (int)$stmt->fetchColumn();
    if ($byUser >= $cfg['per_user_day'] || $byIp >= $cfg['per_ip_day']) {
        fail(429, 'rate_limit', '오늘 날씨를 불러올 수 있는 횟수를 모두 썼어요. 잠시 뒤에 다시 시도해 주세요.');
    }
    db()->prepare('INSERT INTO weather_calls (user_id, ip_hash, created_at) VALUES (?, ?, ?)')
        ->execute([$user['id'], $ipHash, $now]);
    // 오래된 기록은 가끔 한 번씩 지운다 (요청 100번에 한 번 꼴)
    if (mt_rand(1, 100) === 1) {
        db()->prepare('DELETE FROM weather_calls WHERE created_at < ?')->execute([$now - 172800]);
    }
}

/** 제공처의 하루 한도 안이면 이번 호출을 세고 true. 한도를 넘었으면 false (서버를 부르지 않는다). */
function weatherUpstreamAllow(string $provider, int $cap, int $now): bool
{
    $day = date('Y-m-d', $now);
    db()->prepare('INSERT INTO weather_upstream (day, provider, calls) VALUES (?, ?, 1) ON DUPLICATE KEY UPDATE calls = calls + 1')
        ->execute([$day, $provider]);
    $stmt = db()->prepare('SELECT calls FROM weather_upstream WHERE day = ? AND provider = ?');
    $stmt->execute([$day, $provider]);
    return (int)$stmt->fetchColumn() <= $cap;
}

/** 같은 칸을 동시에 새로 받지 않도록 잠근다. 잠금을 못 얻어도(미지원 등) 계속 진행한다. */
function weatherLock(string $key): bool
{
    try {
        $stmt = db()->prepare('SELECT GET_LOCK(?, 5)');
        $stmt->execute(['vstyle_weather_' . $key]);
        return (int)$stmt->fetchColumn() === 1;
    } catch (Throwable $e) {
        return false;
    }
}

function weatherUnlock(string $key): void
{
    try {
        $stmt = db()->prepare('SELECT RELEASE_LOCK(?)');
        $stmt->execute(['vstyle_weather_' . $key]);
    } catch (Throwable $e) {
        // 연결이 끝나면 잠금은 저절로 풀린다
    }
}

// ---------------------------------------------------------------------------------------------
// 요청 처리
// ---------------------------------------------------------------------------------------------

/** 한국 좌표이고 기상청 키가 있으면 기상청, 안 되면 Open-Meteo. 둘 다 안 되면 null. */
function weatherFetchFromProviders(float $lat, float $lon, int $now, array $cfg): ?array
{
    $grid = weatherKmaGrid($lat, $lon);
    if ($grid === null) {
        weatherFailures('kma 건너뜀: 한국 밖 좌표');
    } elseif ($cfg['kma_key'] === '') {
        weatherFailures('kma 건너뜀: config.php의 weather.kma_key가 비어 있음');
    } elseif (!weatherUpstreamAllow('kma', $cfg['upstream_day']['kma'], $now)) {
        weatherFailures('kma 건너뜀: 하루 호출 상한 초과');
    } else {
        $row = weatherFetchKma($grid, $cfg['kma_key'], $now);
        if ($row !== null) return $row;
    }
    if (weatherUpstreamAllow('open_meteo', $cfg['upstream_day']['open_meteo'], $now)) {
        return weatherFetchOpenMeteo($lat, $lon, $now, $cfg['open_meteo_ttl']);
    }
    weatherFailures('open_meteo 건너뜀: 하루 호출 상한 초과');
    return null;
}

function handleWeather(): void
{
    $user = requireUser();
    $lat = filter_var($_GET['lat'] ?? null, FILTER_VALIDATE_FLOAT);
    $lon = filter_var($_GET['lon'] ?? null, FILTER_VALIDATE_FLOAT);
    if (!weatherValidCoords($lat, $lon)) {
        fail(400, 'invalid', '위치를 확인해 주세요.');
    }
    $lat = weatherRoundCoord($lat);
    $lon = weatherRoundCoord($lon);

    $cfg = weatherConfig();
    $now = time();
    weatherRequireWithinRate($user, weatherIpHash((string)($_SERVER['REMOTE_ADDR'] ?? ''), $now), $now, $cfg);

    $key = weatherCellKey($lat, $lon);
    $cached = weatherCacheGet($key);
    if ($cached !== null && (int)$cached['expires_at'] > $now) {
        respond(200, weatherBody($cached, false, $now));
    }

    $locked = weatherLock($key);
    $fresh = null;
    $body = null;
    try {
        // 잠금을 기다리는 사이 다른 요청이 새로 채웠을 수 있다
        $again = weatherCacheGet($key);
        if ($again !== null && (int)$again['expires_at'] > $now) {
            $body = weatherBody($again, false, $now);
        } else {
            $fresh = weatherFetchFromProviders($lat, $lon, $now, $cfg);
            if ($fresh !== null) {
                weatherCachePut($key, $fresh);
                $body = weatherBody($fresh, false, $now);
            }
        }
    } finally {
        if ($locked) weatherUnlock($key);
    }
    if ($body !== null) respond(200, $body);

    // 새로 받지 못했으면 3시간 이내의 낡은 값이라도 쓴다
    if ($cached !== null && $now - (int)$cached['fetched_at'] < $cfg['stale_seconds']) {
        respond(200, weatherBody($cached, true, $now));
    }
    fail(502, 'upstream', '날씨를 지금은 가져올 수 없어요. 잠시 뒤에 다시 시도해 주세요.', implode(' | ', weatherFailures()));
}
