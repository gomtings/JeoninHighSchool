<?php
/**
 * 서버 순수 함수 테스트 (DB 없이 돈다). 사용법: php server/tests/run.php
 * 사진 보안 로직(reencodeImage)은 위장 파일, EXIF, 용량 폭탄 같은 입력까지 확인한다. GD 확장이 필요하다.
 */
define('STYLE_API', true);
require __DIR__ . '/../lib.php';
require __DIR__ . '/../voice.php';
require __DIR__ . '/../weather.php';
require __DIR__ . '/../share.php';

$passed = 0;
$failed = 0;

function check(string $name, bool $ok, string $detail = ''): void
{
    global $passed, $failed;
    if ($ok) {
        $passed++;
        echo "  통과  $name\n";
    } else {
        $failed++;
        echo "  실패  $name" . ($detail !== '' ? " ($detail)" : '') . "\n";
    }
}

function jpegBytes($image, int $quality = 90): string
{
    ob_start();
    imagejpeg($image, null, $quality);
    return (string)ob_get_clean();
}

function pngBytes($image): string
{
    ob_start();
    imagepng($image);
    return (string)ob_get_clean();
}

function tempFile(string $bytes): string
{
    $path = tempnam(sys_get_temp_dir(), 'vstyle_');
    file_put_contents($path, $bytes);
    return $path;
}

function reencoded(string $bytes, int $maxSide = 1280, int $quality = 85): array
{
    $path = tempFile($bytes);
    $result = reencodeImage($path, $maxSide, $quality);
    unlink($path);
    return $result;
}

echo "텍스트\n";
check('한글 글자 수(mbstring 없이)', textLength('가나다') === 3);
check('영문과 섞인 글자 수', textLength('abc가나') === 5);
check('빈 문자열', textLength('') === 0);
check('잘못된 UTF-8은 -1', textLength("\xff\xfe") === -1);

echo "비속어\n";
check('비속어는 1점', profanityPenalty('이 옷 시발 별로네') === 1.0);
check('띄어 써도 걸림', profanityPenalty('시 발') === 1.0);
check('기호를 끼워도 걸림', profanityPenalty('시.발') === 1.0);
check('초성 표현도 걸림', profanityPenalty('ㅅㅂ') === 1.0);
check('즉시 차단 표현은 1.5점', profanityPenalty('아직도 이런 옷을 입냐?') === 1.5);
check('18도가 들어간 정상 문장 통과', profanityPenalty('오늘은 18도라 가디건이면 충분해요') === 0.0);
check('정상 문장 통과', profanityPenalty('트렌치코트가 정말 잘 어울려요') === 0.0);
check('화이트리스트 정상 단어(개나리, 시발점, sunglasses) 통과', profanityPenalty('개나리색 코트와 sunglasses가 새로운 시발점이네요') === 0.0);
$samplePenalty = userPenaltyPayload(['strike_score' => 1.5, 'restricted_until' => null]);
check('벌점 페이로드 변환', $samplePenalty['strike_score'] === 1.5 && $samplePenalty['restricted_until_ms'] === 0);

echo "시각 표시\n";
check('한국 시각 문장', koreanTime('2026-11-03 05:30:00') === '11월 3일 오후 2시 30분', koreanTime('2026-11-03 05:30:00'));

echo "사진 다시 인코딩\n";
$photo = imagecreatetruecolor(3000, 2000);
imagefill($photo, 0, 0, imagecolorallocate($photo, 200, 100, 50));
[$out, $why] = reencoded(jpegBytes($photo));
$size = $out !== null ? getimagesizefromstring($out) : false;
check('큰 JPEG는 긴 변 1280 이하로 줄어든다', $out !== null && $size[0] === 1280 && $size[1] === 853, $why . ' ' . ($size ? "{$size[0]}x{$size[1]}" : ''));
check('결과는 JPEG', $size !== false && $size[2] === IMAGETYPE_JPEG);

$small = imagecreatetruecolor(200, 100);
imagefill($small, 0, 0, imagecolorallocate($small, 10, 20, 30));
[$out] = reencoded(jpegBytes($small));
$size = $out !== null ? getimagesizefromstring($out) : false;
check('작은 사진은 키우지 않는다', $out !== null && $size[0] === 200 && $size[1] === 100);

$alpha = imagecreatetruecolor(50, 50);
imagealphablending($alpha, false);
imagesavealpha($alpha, true);
imagefill($alpha, 0, 0, imagecolorallocatealpha($alpha, 0, 0, 0, 127));   // 완전 투명
[$out, $why] = reencoded(pngBytes($alpha));
$px = null;
if ($out !== null) {
    $decoded = imagecreatefromstring($out);
    $rgb = imagecolorat($decoded, 25, 25);
    $px = [($rgb >> 16) & 255, ($rgb >> 8) & 255, $rgb & 255];
}
check('투명한 PNG는 흰 바탕으로 채운다', $px !== null && min($px) >= 250, $why . ' ' . json_encode($px));

// EXIF(위치·기기 정보)가 들어 있는 JPEG를 직접 만든다
$base = jpegBytes($small);
$exifPayload = "Exif\0\0" . 'GPS 37.5665,126.9780 PRIVATE-DEVICE-INFO';
$withExif = substr($base, 0, 2) . "\xFF\xE1" . pack('n', strlen($exifPayload) + 2) . $exifPayload . substr($base, 2);
check('(준비) 원본에는 EXIF가 들어 있다', strpos($withExif, 'PRIVATE-DEVICE-INFO') !== false);
[$out] = reencoded($withExif);
check('EXIF가 지워진다', $out !== null && strpos($out, 'PRIVATE-DEVICE-INFO') === false && strpos($out, 'Exif') === false);

// 이미지 뒤에 PHP 코드를 붙인 위장 파일
$code = "<?php echo 'pwned'; system(\$_GET['c']); ?>";
[$out] = reencoded($base . $code);
check('이미지 뒤에 붙인 PHP 코드는 남지 않는다', $out !== null && strpos($out, '<?php') === false && strpos($out, 'pwned') === false);

// 이미지 안의 주석 영역에 숨긴 코드
$comment = substr($base, 0, 2) . "\xFF\xFE" . pack('n', strlen($code) + 2) . $code . substr($base, 2);
[$out] = reencoded($comment);
check('JPEG 주석 영역에 숨긴 코드는 남지 않는다', $out !== null && strpos($out, '<?php') === false);

[$out, $why] = reencoded("이건 사진이 아니라 글자 파일입니다 <?php echo 1; ?>");
check('이미지가 아닌 파일은 거절', $out === null && $why === 'invalid', (string)$why);

[$out, $why] = reencoded('');
check('빈 파일은 거절', $out === null && $why === 'invalid', (string)$why);

// 작은 파일에 아주 큰 크기를 적은 PNG (용량 폭탄)
$chunk = function (string $type, string $data): string {
    return pack('N', strlen($data)) . $type . $data . pack('N', crc32($type . $data));
};
$bomb = "\x89PNG\r\n\x1a\n"
    . $chunk('IHDR', pack('NNCCCCC', 30000, 30000, 8, 2, 0, 0, 0))
    . $chunk('IDAT', gzcompress(str_repeat("\0", 64)))
    . $chunk('IEND', '');
[$out, $why] = reencoded($bomb);
check('크기만 큰 PNG(용량 폭탄)는 디코딩 전에 거절', $out === null && $why === 'too_big', (string)$why);

if (function_exists('imagegif')) {
    ob_start();
    imagegif($small);
    $gif = (string)ob_get_clean();
    [$out, $why] = reencoded($gif);
    check('허용하지 않는 형식(GIF)은 거절', $out === null && $why === 'unsupported', (string)$why);
}

if (function_exists('imagewebp') && function_exists('imagecreatefromwebp')) {
    ob_start();
    imagewebp($small);
    [$out, $why] = reencoded((string)ob_get_clean());
    check('WEBP도 JPEG로 바꿔 저장', $out !== null && getimagesizefromstring($out)[2] === IMAGETYPE_JPEG, (string)$why);
}

[$out, $why] = reencoded(substr($base, 0, intdiv(strlen($base), 2)));
check('중간에 잘린 파일도 오류 없이 처리(거절하거나 읽은 만큼만 변환)', $out === null || getimagesizefromstring($out) !== false);


// ---- 호출어 학습용 녹음(WAV) 검사 ----
function wavBytes(int $rate, int $channels, int $bits, array $samples): string
{
    $data = '';
    foreach ($samples as $v) {
        $data .= pack('v', $v < 0 ? $v + 65536 : $v);
    }
    $fmt = pack('vvVVvv', 1, $channels, $rate, $rate * $channels * intdiv($bits, 8), $channels * intdiv($bits, 8), $bits);
    return 'RIFF' . pack('V', 36 + strlen($data)) . 'WAVE' . 'fmt ' . pack('V', 16) . $fmt . 'data' . pack('V', strlen($data)) . $data;
}

$tone = [];
for ($i = 0; $i < 16000; $i++) {
    $tone[] = (int)round(8000 * sin($i / 10));
}
$info = inspectWav(wavBytes(16000, 1, 16, $tone));
check('정상 WAV는 길이와 최대 소리를 읽는다', ($info['ms'] ?? 0) === 1000 && ($info['peak'] ?? 0) > 7900, json_encode($info));
check('16kHz가 아니면 거절', (inspectWav(wavBytes(44100, 1, 16, $tone))['error'] ?? '') === 'format');
check('스테레오는 거절', (inspectWav(wavBytes(16000, 2, 16, $tone))['error'] ?? '') === 'format');
check('WAV가 아닌 파일은 거절', (inspectWav('이건 소리 파일이 아닙니다 <?php echo 1; ?>')['error'] ?? '') === 'invalid');
check('빈 파일은 거절', (inspectWav('')['error'] ?? '') === 'invalid');
$truncated = substr(wavBytes(16000, 1, 16, $tone), 0, 1000);
check('중간에 잘린 WAV는 있는 만큼만 읽는다', isset(inspectWav($truncated)['ms']));
$silent = inspectWav(wavBytes(16000, 1, 16, array_fill(0, 16000, 0)));
check('무음 WAV는 최대 소리가 0', ($silent['peak'] ?? -1) === 0);

// ---- 날씨 중계 (weather.php) ----
echo "\n날씨 중계\n";

$seoul = weatherKmaGrid(37.5665, 126.9780);
check('서울은 기상청 격자 60,127', $seoul === [60, 127], json_encode($seoul));
check('부산은 기상청 격자 98,76', weatherKmaGrid(35.1796, 129.0756) === [98, 76]);
check('도쿄·뉴욕은 한국 밖이라 격자가 없다', weatherKmaGrid(35.6762, 139.6503) === null && weatherKmaGrid(40.7128, -74.0060) === null);
check('캐시 칸 이름: 한국은 격자, 그 밖은 0.05도 좌표', weatherCellKey(37.5665, 126.9780) === 'g60_127' && weatherCellKey(35.6762, 139.6503) === 'c714_2793', weatherCellKey(35.6762, 139.6503));

check('좌표는 0.05도 단위로 뭉친다', abs(weatherRoundCoord(37.5665) - 37.55) < 1e-9 && abs(weatherRoundCoord(126.978) - 127.0) < 1e-9);
check('좌표 검증: 정상 값', weatherValidCoords(37.5, 127.0));
check('좌표 검증: 범위 밖·숫자 아님·NaN은 거절', !weatherValidCoords(91.0, 0.0) && !weatherValidCoords(0.0, 181.0) && !weatherValidCoords(false, false) && !weatherValidCoords(NAN, 1.0));

// 발표 시각 (서버 시간대는 lib.php가 Asia/Seoul로 맞춘다)
$b = weatherKmaBase(strtotime('2026-11-17 14:50:00'));
check('14시 50분 -> 14시 30분 발표', $b['date'] === '20261117' && $b['time'] === '1430', json_encode($b));
check('다음 발표는 15시 45분부터', $b['next_available'] === strtotime('2026-11-17 15:45:00'));
$b = weatherKmaBase(strtotime('2026-11-17 14:44:00'));
check('14시 44분 -> 아직 14시 30분 발표가 안 나와 13시 30분', $b['time'] === '1330', json_encode($b));
$b = weatherKmaBase(strtotime('2026-11-17 00:10:00'));
check('자정 직후는 전날 23시 30분 발표', $b['date'] === '20261116' && $b['time'] === '2330', json_encode($b));
$b = weatherKmaBase(strtotime('2026-11-17 01:26:00'));
check('01시 26분 -> 00시 30분 발표 (실제 호출로 확인한 경우)', $b['date'] === '20261117' && $b['time'] === '0030', json_encode($b));

// 기상청 응답 해석 (실제 응답과 같은 형식)
$kmaOk = json_encode(['response' => ['header' => ['resultCode' => '00', 'resultMsg' => 'NORMAL_SERVICE'], 'body' => ['items' => ['item' => [
    ['category' => 'T1H', 'fcstDate' => '20261117', 'fcstTime' => '0200', 'fcstValue' => '9'],
    ['category' => 'T1H', 'fcstDate' => '20261117', 'fcstTime' => '0100', 'fcstValue' => '11'],
    ['category' => 'SKY', 'fcstDate' => '20261117', 'fcstTime' => '0100', 'fcstValue' => '3'],
    ['category' => 'PTY', 'fcstDate' => '20261117', 'fcstTime' => '0100', 'fcstValue' => '0'],
    ['category' => 'LGT', 'fcstDate' => '20261117', 'fcstTime' => '0100', 'fcstValue' => '0'],
    ['category' => 'RN1', 'fcstDate' => '20261117', 'fcstTime' => '0100', 'fcstValue' => '강수없음'],
]]]]]);
$p = weatherParseKma($kmaOk);
check('기상청 응답: 가장 이른 예보 시각의 기온과 날씨 상태', $p !== null && $p['temp'] === 11 && $p['cond'] === 'cloudy', json_encode($p));
check('기상청 오류 코드(키 미등록)는 null', weatherParseKma('{"response":{"header":{"resultCode":"30","resultMsg":"SERVICE_KEY_IS_NOT_REGISTERED_ERROR."}}}') === null);
check('기상청 승인 전 403 응답과 잘못된 JSON은 null', weatherParseKma('{"result":{"status":403,"message":"활용신청이 필요한 API 입니다."}}') === null && weatherParseKma('not json') === null);
check('기상청 날씨 상태: 맑음', weatherKmaCondition(1, 0, 0.0) === 'clear');
check('기상청 날씨 상태: 비·눈·뇌우가 하늘 상태보다 우선', weatherKmaCondition(1, 1, 0.0) === 'rain' && weatherKmaCondition(4, 3, null) === 'snow' && weatherKmaCondition(4, 1, 1.0) === 'thunder');
check('기상청 날씨 상태: 정보가 없으면 흐림', weatherKmaCondition(null, null, null) === 'cloudy');

// Open-Meteo 응답 해석
$om = weatherParseOpenMeteo('{"current_weather":{"temperature":12.7,"weathercode":3}}');
check('Open-Meteo 응답: 기온은 소수점을 버리고 코드는 날씨 상태로', $om !== null && $om['temp'] === 12 && $om['cond'] === 'cloudy', json_encode($om));
$om = weatherParseOpenMeteo('{"current_weather":{"temperature":-1.2,"weathercode":61}}');
check('Open-Meteo 응답: 영하는 0 쪽으로 버린다(-1)', $om !== null && $om['temp'] === -1 && $om['cond'] === 'rain');
check('Open-Meteo 응답: 형식이 다르면 null', weatherParseOpenMeteo('{"error":true}') === null && weatherParseOpenMeteo('not json') === null);
check('WMO 코드 변환', weatherWmoCondition(0) === 'clear' && weatherWmoCondition(45) === 'fog' && weatherWmoCondition(61) === 'rain'
    && weatherWmoCondition(56) === 'rain' && weatherWmoCondition(71) === 'snow' && weatherWmoCondition(95) === 'thunder' && weatherWmoCondition(100) === 'cloudy');

// 캐시 유효 시간
check('기상청: 다음 발표가 나올 때까지 쓴다', weatherExpiresAt('kma', 1000, 1900, 0) === 1900);
check('기상청: 아무리 길어도 1시간', weatherExpiresAt('kma', 1000, 9999, 0) === 4600);
check('기상청: 너무 짧으면 최소 1분', weatherExpiresAt('kma', 1000, 1010, 0) === 1060);
check('Open-Meteo: 설정한 시간', weatherExpiresAt('open_meteo', 1000, 0, 1800) === 2800 && weatherExpiresAt('open_meteo', 1000, 0, 10) === 1060);

// IP 해시와 응답 본문
$day1 = strtotime('2026-11-17 12:00:00');
$day2 = strtotime('2026-11-18 12:00:00');
check('IP 해시: 같은 날 같은 IP는 같고 16자', weatherIpHash('203.0.113.7', $day1) === weatherIpHash('203.0.113.7', $day1) && strlen(weatherIpHash('203.0.113.7', $day1)) === 16);
check('IP 해시: 다른 날이면 같은 IP도 다른 값(날짜를 넘어 추적 불가)', weatherIpHash('203.0.113.7', $day1) !== weatherIpHash('203.0.113.7', $day2));
check('IP 해시: 다른 IP는 다른 값', weatherIpHash('203.0.113.7', $day1) !== weatherIpHash('203.0.113.8', $day1));
$row = ['source' => 'kma', 'temp' => 11, 'cond' => 'cloudy', 'fetched_at' => 1000, 'expires_at' => 2000];
$body = weatherBody($row, false, 1412);
check('응답 본문: 기온, 상태, 출처, 경과 시간', $body['ok'] === true && $body['temp'] === 11 && $body['condition'] === 'cloudy'
    && $body['source'] === 'kma' && $body['ageSec'] === 412 && $body['stale'] === false && $body['attribution'] === '출처: 기상청', json_encode($body));
$omBody = weatherBody(['source' => 'open_meteo', 'temp' => 9, 'cond' => 'rain', 'fetched_at' => 1000, 'expires_at' => 2000], true, 1000);
check('응답 본문: Open-Meteo는 출처 문구를 담고 낡은 값이면 stale', $omBody['stale'] === true && strpos($omBody['attribution'], 'Open-Meteo.com') !== false);

// 진단 정보 (502 응답의 detail에 쓰인다. 주소와 키는 들어가지 않는다)
check('결과 코드 읽기: 기상청 오류 코드', weatherKmaResultCode('{"response":{"header":{"resultCode":"30"}}}') === 'resultCode=30');
check('결과 코드 읽기: 승인 전 403 응답', strpos(weatherKmaResultCode('{"result":{"status":403,"message":"활용신청이 필요한 API 입니다."}}'), 'status=403') === 0);
check('결과 코드 읽기: JSON이 아니면', weatherKmaResultCode('<html>') === 'JSON 아님');
weatherFailures('테스트 이유');
check('실패 이유 모으기', in_array('테스트 이유', weatherFailures(), true));

// ---- 코디 공유 (share.php) ----
echo "\n[코디 공유]\n";
$tok = shareNewToken();
check('토큰은 32자리 16진수', shareValidToken($tok) && strlen($tok) === 32);
check('토큰은 매번 다르다', shareNewToken() !== shareNewToken());
check('토큰 형식 검사: 짧은 값 거절', !shareValidToken('abc'));
check('토큰 형식 검사: 대문자·기호 거절', !shareValidToken(strtoupper($tok)) && !shareValidToken(substr($tok, 0, 31) . '/'));
check('토큰 형식 검사: 문자열이 아니면 거절', !shareValidToken(null) && !shareValidToken(123));
check('이름이 비면 기본 이름', shareCleanName('') === '가족·지인' && shareCleanName(null) === '가족·지인' && shareCleanName("  \t ") === '가족·지인');
check('이름은 20자까지', textLength(shareCleanName(str_repeat('가', 50))) === 20);
check('이름의 제어 문자·보이지 않는 문자 제거', shareCleanName("엄\u{200B}마\n") === '엄마');
check('이름은 그대로 쓴다', shareCleanName(' 이모 ') === '이모');
check('의견 다듬기: 공백 제거, 줄바꿈은 유지', shareCleanComment("  좋아요\n색이 예뻐요  ") === "좋아요\n색이 예뻐요");
check('의견 다듬기: 탭 같은 제어 문자 제거', shareCleanComment("좋\t아요") === '좋아요');
check('의견 다듬기: 잘못된 UTF-8은 null', shareCleanComment("\xff\xfe") === null);
check('의견 다듬기: 문자열이 아니면 null', shareCleanComment(null) === null);
check('IP 해시는 16자리', strlen(shareIpHash('203.0.113.5', 1700000000)) === 16);
check('IP 해시는 같은 날 같은 값', shareIpHash('203.0.113.5', 1700000000) === shareIpHash('203.0.113.5', 1700000100));
check('IP 해시는 날이 바뀌면 다른 값', shareIpHash('203.0.113.5', 1700000000) !== shareIpHash('203.0.113.5', 1700000000 + 2 * 86400));
check('IP 해시는 IP가 다르면 다른 값', shareIpHash('203.0.113.5', 1700000000) !== shareIpHash('203.0.113.6', 1700000000));
check('기한: 7일 뒤', shareExpiresAt(strtotime('2026-11-20 12:00:00'), 7) === '2026-11-27 12:00:00');
check('기한: 0일이어도 최소 1일', shareExpiresAt(strtotime('2026-11-20 12:00:00'), 0) === '2026-11-21 12:00:00');
check('공유 설정 기본값', shareConfig()['days'] === 7 && shareConfig()['per_share_comments'] === 30);
check('반응 항목 3개', count(SHARE_REACTIONS) === 3 && isset(SHARE_REACTIONS['good'], SHARE_REACTIONS['change'], SHARE_REACTIONS['unsure']));
$_SERVER['HTTP_HOST'] = 'example.com';
$_SERVER['SCRIPT_NAME'] = '/style/api.php';
$_SERVER['HTTPS'] = 'on';
check('공유 주소는 요청 주소에서 만든다', shareUrl($tok) === 'https://example.com/style/s.php?t=' . $tok);
$_SERVER['HTTP_HOST'] = 'evil.com/<script>';
check('주소의 host에서 위험한 문자를 걸러낸다', strpos(shareBaseUrl(), '<') === false && strpos(shareBaseUrl(), 'script>') === false);
$sharePage = ['summary' => '<b>x</b>', 'expires_at' => '2026-11-27 12:00:00'];
check('페이지 글은 HTML로 이스케이프된다', strpos(shareFormPageHtml($sharePage, $tok, null, false), '<b>x</b>') === false);
check('오류 문구도 이스케이프된다', strpos(shareFormPageHtml($sharePage, $tok, '<i>오류</i>', false), '<i>오류</i>') === false);
check('닫힌 링크 안내', strpos(shareClosedPageHtml(), '닫혔어요') !== false);
check('페이지는 외부 파일을 불러오지 않는다', !preg_match('#(src|href)\s*=\s*["\']https?://#i', shareFormPageHtml($sharePage, $tok, null, false)));

// ---- 코디 공유: 사진과 페이지 (share.php) ----
echo "\n[코디 공유 사진·페이지]\n";
check('사진 이름 형식: 서버가 만든 이름만 인정', shareValidImageName(str_repeat('a', 32) . '.jpg') && shareValidImageName(bin2hex(random_bytes(16)) . '.jpg'));
check('사진 이름 형식: 경로를 끼운 값 거절', !shareValidImageName('../' . str_repeat('a', 29) . '.jpg') && !shareValidImageName('a/' . str_repeat('a', 30) . '.jpg') && !shareValidImageName(str_repeat('a', 32) . '.php'));
check('사진 이름 형식: 대문자·짧은 값·null 거절', !shareValidImageName(str_repeat('A', 32) . '.jpg') && !shareValidImageName('abc.jpg') && !shareValidImageName(null));
check('사진 폴더 기본값은 share_uploads', substr(shareImageDir(), -13) === 'share_uploads');
$rows = shareSummaryRows("• 상의: 흰색 셔츠\n• 하의: 파란색 청바지\n\n• 신발: 운동화");
check('옷 목록 나누기: 분류와 이름', $rows === [['상의', '흰색 셔츠'], ['하의', '파란색 청바지'], ['신발', '운동화']]);
check('옷 목록 나누기: 분류 없는 줄', shareSummaryRows('그냥 글') === [['', '그냥 글']]);
check('옷 목록 나누기: 빈 글', shareSummaryRows('') === [] && shareSummaryRows("\n \n") === []);
check('옷 목록 나누기: 최대 12줄', count(shareSummaryRows(implode("\n", array_map(fn($i) => "• 상의: 옷$i", range(1, 30))))) === 12);
$withImage = ['summary' => "• 상의: <b>셔츠</b>", 'expires_at' => '2026-11-27 12:00:00', 'image' => str_repeat('a', 32) . '.jpg'];
$html = shareFormPageHtml($withImage, $tok, null, false);
check('사진이 있으면 토큰이 든 주소의 이미지 태그가 나온다', strpos($html, '<img class="photo" src="s.php?t=' . $tok . '&amp;img=1"') !== false);
check('옷 이름의 HTML은 이스케이프된다', strpos($html, '<b>셔츠</b>') === false && strpos($html, '&lt;b&gt;셔츠&lt;/b&gt;') !== false);
check('사진이 없으면 이미지 태그가 없다', strpos(shareFormPageHtml(['summary' => '• 상의: 셔츠', 'expires_at' => '2026-11-27 12:00:00', 'image' => null], $tok, null, false), '<img') === false);
check('잘못된 사진 이름이면 이미지 태그가 없다', strpos(shareFormPageHtml(['summary' => 'a', 'expires_at' => '2026-11-27 12:00:00', 'image' => '../x.jpg'], $tok, null, false), '<img') === false);
check('분류는 칩으로 나온다', strpos($html, '<span class="cat">상의</span>') !== false);
check('반응 선택은 라디오이고 라벨로 감싸져 있다', substr_count($html, 'type="radio"') === 3 && substr_count($html, '<label class="choice">') === 3);
check('이모지는 화면 읽기에서 숨긴다', substr_count($html, 'class="emo" aria-hidden="true"') === 3);
check('공유 완료 안내는 role=status', strpos(shareFormPageHtml($withImage, $tok, null, true), 'role="status"') !== false);
check('오류 안내는 role=alert', strpos(shareFormPageHtml($withImage, $tok, '문제', false), 'role="alert"') !== false);
check('다크 모드와 움직임 줄이기를 지원한다', strpos($html, 'prefers-color-scheme:dark') !== false && strpos($html, 'prefers-reduced-motion') !== false);
check('입력칸은 라벨과 연결된다', strpos($html, 'for="content"') !== false && strpos($html, 'id="content"') !== false && strpos($html, 'for="name"') !== false);
check('페이지는 외부 스크립트를 쓰지 않는다', strpos($html, '<script') === false);

echo "\n통과 $passed, 실패 $failed\n";
exit($failed > 0 ? 1 : 0);
