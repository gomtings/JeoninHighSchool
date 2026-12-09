# V-STYLE 커뮤니티 서버

PHP 8.0+ / MySQL. 로그인·비밀번호·전화번호 없이, 앱이 만든 랜덤 설치 ID(UUID)로 동작한다.

## 서버가 저장하는 것 / 저장하지 않는 것
- 저장: 설치 ID, 자동 닉네임, 글·댓글·신고, 경고 점수와 제한 시각
- 저장(날씨 중계): 지역별 날씨 캐시(좌표가 아니라 약 5km 지역 칸과 그 칸의 날씨), 호출 한도 계산용 기록(설치 ID, **하루 단위로 바뀌는 IP 해시**, 시각. 이틀이 지나면 삭제), 제공처별 하루 호출 횟수
- 저장(코디 공유): 공유한 코디의 옷 목록(글)과 링크 토큰, 사용자가 켠 경우 옷 사진 콜라주 1장(EXIF를 지우고 다시 인코딩한 JPEG, 웹으로 직접 열리지 않는 `share_uploads` 폴더에 저장하고 링크 토큰이 맞을 때만 내려 줌. 링크를 닫거나 기한이 지나면 파일도 삭제), 가족·지인이 링크에서 남긴 의견(적어 준 이름·선택 항목·한마디)과 하루 단위로 바뀌는 IP 해시. 링크는 기본 7일 뒤 닫히고, 기한이 지나 7일이 더 지나면 기록도 지운다.
- 저장하지 않음: 이름, 전화번호, 기기 정보(ANDROID_ID, MAC 등), 성별, 연령대, 사용자별 위치, 옷장 정보, 원본 IP 주소
- 응답에는 다른 사용자의 설치 ID를 넣지 않는다 (닉네임과 `mine` 표시만).

## 배포
1. DB 만들기: `schema.sql`을 실행한다. **이미 테이블을 만든 DB라면 `migrations/001_post_image.sql`을 실행한다** (사진 컬럼 추가). 이 SQL을 `api.php`보다 먼저 실행해야 한다. 컬럼이 없으면 피드 조회가 오류가 난다.
2. `config.sample.php`를 `config.php`로 복사해 DB 정보를 채운다. (`config.php`는 git에 올라가지 않는다.)
3. `api.php`, `lib.php`, `profanity.php`, `profanity.json`, `config.php`를 웹 서버에 올린다. 가능하면 `lib.php`, `profanity.php`, `config.php`는 웹 루트 밖에 두고 `api.php`의 `require` 경로만 맞춘다. 웹 루트에 두더라도 `STYLE_API`가 없으면 403을 내도록 되어 있다.
4. **HTTPS 필수.** Android 9 이상은 HTTP를 막는다.
5. 앱 `local.properties`에 서버 폴더 주소를 넣고 다시 빌드한다. 비워 두면 앱은 서버 없이 샘플 피드로 동작한다.
   ```
   COMMUNITY_BASE_URL=https://example.com/vstyle/
   ```

## 사진 업로드
글쓰기(`r=post`)는 글만 올릴 때는 JSON, 사진과 함께 올릴 때는 `multipart/form-data`(`content`, `image`, 선택 `image_alt`)로 받는다.

- **안전 처리**: 올라온 파일은 그대로 저장하지 않는다. 진짜 JPEG/PNG/WEBP인지 확인하고, 픽셀로 디코딩한 뒤 새 JPEG(긴 변 1280px)로 다시 인코딩해서 저장한다. 그래서 EXIF(위치·기기 정보)와 이미지 안에 숨긴 코드가 남지 않는다. 파일 이름은 서버가 만든 무작위 값 + `.jpg`뿐이다.
- **막는 것**: 이미지가 아닌 파일, GIF 등 허용하지 않는 형식, 12MP를 넘는 크기(작은 파일로 메모리를 먹이는 용량 폭탄), 3MB를 넘는 파일, 가입 24시간 이내 계정, 하루 5장 초과.
- **필요한 것**: PHP의 `gd` 확장, 그리고 `config.php`의 `images.dir`(기본 `api.php` 옆의 `uploads/`)에 PHP가 쓸 수 있는 권한. 폴더가 없으면 만들어 본다.
- **환경 점검**: `config.php`에 `'debug' => true`를 켠 상태에서 `api.php?r=env`를 열면 GD, 업로드 한도, 폴더 쓰기 가능 여부를 알려 준다. 확인 후에는 debug를 끈다.
- **IIS 업로드 폴더 보호(선택)**: `uploads.web.config.sample`을 `uploads/web.config`로 복사한다. 호스팅이 허용하지 않으면 500.19 오류가 나므로 그때는 지운다.
- **php.ini 한도**: `upload_max_filesize`와 `post_max_size`가 3MB 이상이어야 한다 (기본값 2MB/8MB면 `upload_max_filesize`를 올려야 한다). 앱은 1.5MB 이하로 줄여서 보내므로 보통은 문제 없다.

## 호출어 학습용 목소리 기부
설정 > 호출어로 시작하기 > "호출어 학습 돕기"에서 사용자가 설명을 읽고 동의한 뒤 **직접 녹음해서 올리는** 짧은 음성(WAV)만 받는다. 앱이 몰래 녹음하는 경로는 없다.

- **API**: `r=voice_upload`(multipart: `consent=1`, `kind=wake|other`, `text`, `audio`), `r=voice_stats`(내가 올린 수), `r=voice_delete`(내가 올린 녹음 모두 삭제).
- **받는 것**: 16kHz·모노·16bit WAV, 0.3~4초, 200KB 이하, 최대 소리가 너무 작지 않은 것. 하루 120개, 한 사람 600개까지.
- **저장**: `config.php`의 `voice.dir`(기본 `voice_uploads/`)에 무작위 이름의 `.wav`로, 누가 올렸는지는 설치 ID로만 안다. DB 표는 `voice_samples`(`schema.sql`, 이미 DB가 있으면 `migrations/002_voice_samples.sql`을 `api.php`보다 먼저 실행).
- **중요 - 공개 금지**: 녹음은 사용자의 목소리라서 웹에서 열리면 안 된다. 가능하면 `voice.dir`을 웹 루트 밖으로 지정한다. 그럴 수 없으면 `voice_uploads.web.config.sample`(IIS) 또는 `voice_uploads.htaccess.sample`(Apache)을 그 폴더에 `web.config` / `.htaccess`로 복사해 모든 접근을 막는다. 배포 뒤 `https://서버/.../voice_uploads/아무파일.wav`가 열리지 않는지 직접 확인한다.
- **학습에 쓰기**: `voice_samples`에서 `kind=wake`인 파일을 사람(설치 ID)별 폴더로 나눠 내려받아 `tools/wakeword/recordings/<폴더>/`에 넣고 `make_ko_clips.py --real recordings`로 합친다(호출어 학습 데이터로 쓰인다). `kind=other`(호출어가 아닌 문장)를 학습의 "호출어 아님" 데이터로 합치는 기능은 아직 `make_ko_clips.py`에 없다. 학습에 쓰기 전에 사람이 몇 개 들어 보고 엉뚱한 녹음을 걸러 낸다.
- **삭제 요청**: 사용자가 앱에서 지우면 파일과 기록이 함께 지워진다. 앱을 지우거나 ID를 잃은 사용자의 녹음은 운영자가 `voice_samples`에서 직접 찾아 지워야 한다.

## 날씨 중계 (`api.php?r=weather`)
앱이 기상청과 Open-Meteo에 직접 가지 않고 이 서버에 묻는다. 그래서 **기상청 키가 앱(APK)에 들어가지 않는다.** 코드는 `weather.php`에 있고 `api.php`는 동작 하나만 연결한다.

- 요청: `GET api.php?r=weather&lat=37.57&lon=126.98` + `X-Install-Id` 헤더. 앱은 좌표를 0.05도(약 5km) 단위로 뭉쳐서 보낸다.
- 응답: `{"ok":true,"temp":11,"condition":"cloudy","source":"kma","ageSec":412,"stale":false,"attribution":"출처: 기상청"}`.
  `condition`은 clear, cloudy, rain, snow, fog, thunder 중 하나. `attribution`은 앱이 화면에 밝혀야 하는 출처 문구(Open-Meteo는 CC BY 4.0이라 필요)다.
- 동작 순서: 설치 ID와 하루 한도 확인 -> 캐시 -> 기상청(한국, 키가 있을 때) -> Open-Meteo -> 3시간 이내의 낡은 값. 모두 안 되면 502.
- **기상청은 발표 시각별로 캐시한다.** 초단기예보는 매시 30분 자료를 한 번 만들어 45분부터 받을 수 있으므로, 같은 칸과 같은 발표는 모두가 같은 값을 쓰고 다음 발표가 나올 때까지 기상청을 다시 부르지 않는다(칸당 하루 최대 24회).
- 한도(`config.php`의 `weather`): 설치별 하루 100회, IP별 하루 1,000회, 기상청 하루 15,000회(API허브 한도 20,000회·5GB의 75%), Open-Meteo 하루 5,000회.
- 서버에는 **조회서비스(`typ02`)만** 쓴다. 격자자료(`typ01`)는 한 번에 340KB라 하루 5GB 용량이 먼저 바닥난다.

### 올리는 순서
1. `migrations/006_weather.sql`을 DB에서 실행한다 (새 DB는 `schema.sql`에 이미 들어 있다). **api.php를 올리기 전에** 해야 한다.
2. `config.php`에 `weather` 항목을 추가한다 (`config.sample.php` 참고). `kma_key`에 기상청 API허브 인증키를 넣는다. 비워 두면 Open-Meteo만 쓴다.
3. `api.php`, `weather.php`를 올린다.
4. 확인한다.
```bash
ID=$(uuidgen); URL=https://example.com/vstyle/api.php
curl -X POST "$URL?r=register" -H "X-Install-Id: $ID" -H 'Content-Type: application/json' -d '{"nickname":"날씨 확인 1234"}'
curl "$URL?r=weather&lat=37.57&lon=126.98" -H "X-Install-Id: $ID"    # 서울: source가 kma
curl "$URL?r=weather&lat=35.68&lon=139.65" -H "X-Install-Id: $ID"    # 도쿄: source가 open_meteo
curl "$URL?r=weather&lat=37.57&lon=126.98" -H "X-Install-Id: $ID"    # 같은 칸 다시: 서버를 부르지 않고 ageSec만 늘어남
```
5. `php server/tests/run.php`로 순수 함수 테스트를 돌린다.

서버가 기상청과 Open-Meteo에 **외부 HTTPS로 접속할 수 있어야** 한다 (PHP의 curl 확장 또는 allow_url_fopen).

## 코디 공유 (`api.php?r=share_*`, `s.php`)
앱이 코디(옷 목록 글)로 공유 링크를 만들고, 사용자가 등록한 가족·지인에게 **앱이 직접 문자**로 링크를 보낸다. 받은 사람은 로그인 없이 `s.php`에서 의견을 남기고, 코디를 공유한 사람은 앱에서 받은 의견을 읽는다. **전화번호는 서버가 모른다**(문자는 앱이 보낸다). 사용자가 켜면 코디에 쓰인 옷 사진을 한 장으로 합친 콜라주도 함께 보여 준다. 코드는 `share.php`(함수와 앱용 API)와 `s.php`(받는 사람이 보는 페이지)에 있다.

- 앱용 API(`X-Install-Id` 필요): `POST share_create {summary}`, `POST share_image`(multipart: `share_id`, `image`; 공유마다 한 번만), `GET share_inbox`, `POST share_seen {share_id?}`, `POST share_revoke {share_id}`, `POST share_hide {comment_id}`.
- 링크: `s.php?t=<토큰>`. 토큰은 128비트 무작위 값(16진수 32자)이라 추측할 수 없다. 기한(기본 7일)이 지나거나 주인이 닫으면 404 안내 페이지가 나오고, **없는 링크와 닫힌 링크를 구분해 알려 주지 않는다.**
- 페이지 보안: 쿠키·세션을 쓰지 않고(토큰이 열쇠라 CSRF가 성립하지 않음), 모든 글은 이스케이프하고, `Referrer-Policy: no-referrer`·`noindex`·CSP(`default-src 'none'`)를 보낸다. 외부 파일은 불러오지 않는다.
- 남용 방지: 사용자별 하루 링크 20개, 링크별 의견 30개, IP별 하루 의견 40개(IP는 하루 단위로 바뀌는 해시), 숨은 입력칸(자동 입력 프로그램 걸러내기), 의견은 200자, 비속어 검사.
- 사진: 앱이 `share_create` 뒤에 `share_image`로 올리고, 서버는 `reencodeImage`로 다시 만든 새 JPEG만 `share_uploads`에 무작위 이름으로 저장한다. 페이지는 `s.php?t=<토큰>&img=1`로 내려 받는다. **`share_uploads` 폴더는 웹으로 직접 열리지 않게 막는다**(`share_uploads.htaccess.sample` 또는 `share_uploads.web.config.sample`을 폴더에 복사).
- 설정(`config.php`의 `share`, 모두 선택): `image_dir`(사진 폴더, 비우면 `share_uploads`), `base_url`(비우면 요청 주소에서 알아냄, 프록시 뒤라면 `https://example.com/vstyle`처럼 적는다), `days`(7), `per_user_day`(20), `per_share_comments`(30), `per_ip_day`(40).
- `mbstring` 확장이 없어도 동작한다(`mb_*` 함수를 쓰지 않는다).

### 올리는 순서
1. `migrations/007_share.sql`을 DB에서 실행한다. **이미 007을 실행한 DB는 `migrations/008_share_image.sql`도 실행한다**(사진 컬럼 추가). 새 DB는 `schema.sql`에 둘 다 들어 있으니 실행하지 않는다. **파일을 올리기 전에** 해야 한다.
2. `api.php`, `share.php`, `s.php`를 올린다 (`lib.php`, `profanity.php`, `profanity.json`은 기존 것을 그대로 쓴다). 사진 폴더 `share_uploads`를 만들고 PHP가 쓸 수 있게 한 뒤, 접근 차단 샘플을 복사한다. 서버 PHP에 GD 확장이 있어야 사진을 쓸 수 있다(커뮤니티 사진과 같다).
3. 확인한다. 응답의 `url`을 브라우저로 열어 페이지가 보이고 의견이 저장되는지 본다.
```bash
ID=$(uuidgen); URL=https://example.com/vstyle/api.php
curl -X POST "$URL?r=register" -H "X-Install-Id: $ID" -H 'Content-Type: application/json' -d '{"nickname":"\ub0a0\uc528\uc810\uac80"}'
curl -X POST "$URL?r=share_create" -H "X-Install-Id: $ID" -H 'Content-Type: application/json' -d '{"summary":"• 상의: 흰색 셔츠"}'
curl "$URL?r=share_inbox" -H "X-Install-Id: $ID"
```
4. `php server/tests/run.php`로 순수 함수 테스트를 돌린다.

## 서버 테스트
DB 없이 도는 테스트가 있다 (텍스트, 비속어, 사진 보안 처리). GD가 켜진 PHP 8.0+에서 실행한다.
```
php server/tests/run.php
```

## 동작 확인 (curl)
```bash
ID=$(uuidgen); URL=https://example.com/vstyle/api.php
curl -X POST "$URL?r=register" -H "X-Install-Id: $ID" -H 'Content-Type: application/json' -d '{"nickname":"상큼한 코디러 4821"}'
curl -X POST "$URL?r=post"     -H "X-Install-Id: $ID" -H 'Content-Type: application/json' -d '{"content":"오늘 트렌치코트 입었어요"}'
curl        "$URL?r=posts"     -H "X-Install-Id: $ID"
curl -X POST "$URL?r=post"     -H "X-Install-Id: $ID" -H 'Content-Type: application/json' -d '{"content":"시발"}'   # 422 profanity, 경고 1점
```

## 제재 규칙 (config.php에서 조정)
| 상황 | 처리 |
|---|---|
| 비속어 | 등록 거절, 경고 1.0점 (즉시 차단 표현은 1.5점) |
| 경고 3점 | 24시간 글·댓글 제한, 점수는 0으로 |
| 가입 24시간 이내 | 하루 글 3개, 댓글 10개까지 (이후 글 20, 댓글 60) |
| 신고 | 가입 24시간이 지난 서로 다른 계정 3명이 신고하면 숨김, 쓴 사람 경고 1점 |

거절 응답의 `message`는 앱이 그대로 음성으로 읽어 주는 문장이다.

## 알려진 한계
- 설치 ID는 앱이 만든 값이라 서버가 위조를 완전히 막을 수 없다. 앱을 지우고 Block Store/백업이 없는 상태로 재설치하면 새 ID가 되어 제재가 풀린다. 신규 계정 한도와 신고 가중치로 영향을 줄인다.
- 사진의 얼굴 자동 블러와 부적절한 이미지 판별은 아직 없다. 지금은 신고 3건 자동 숨김과 신규 계정 제한으로 대응한다.
- 사진 설명(대체 텍스트) 자동 생성은 아직 없다. 서버는 `image_alt`를 받아 저장하고 내려보내지만 앱이 아직 보내지 않는다.
- 반복 위반자를 위한 전화번호 HMAC 제재(2단계)는 `schema.sql` 하단 주석에 자리만 잡아 두었다.
