# V-STYLE 날씨 서버 중계 인수인계

## 목표
앱의 날씨 조회를 모두 PHP 커뮤니티 서버(`api.php?r=weather`)로 옮겼습니다.
서버가 기상청 API허브(`getUltraSrtFcst`)를 먼저 부르고, 실패하면 Open-Meteo로 대신합니다.
APK에는 날씨 키와 제공처 주소가 없습니다.

## 현재 상태
- 커밋 `7718a2eb`는 로컬에만 있고 푸시하지 않았습니다.
- 서버에 올릴 파일: `weather.php`, `api.php`(변경 3곳), `006_weather.sql`(실행 완료).
- 서버 `config.php`에는 `weather` 블록과 `kma_key`가 들어 있습니다.
- 앱 쪽 날씨 코드와 단위 테스트는 완료되어 컴파일과 테스트가 통과했습니다.
- `server/tests/run.php`는 로컬에 PHP가 없어 한 번도 실행하지 못했습니다. 서버에서 `php server/tests/run.php`를 돌려야 합니다.

## 남은 문제: 서버가 외부 API에 접속하지 못함
서버에서 확인한 응답(`debug`를 켠 상태):

```
502 upstream
detail: kma http=0 err=(curl 확장 없음, file_get_contents 사용) | open_meteo http=0 err=(curl 확장 없음, file_get_contents 사용)
```

- 서버 PHP에 curl 확장이 없고, `file_get_contents`로도 외부 HTTPS 호출이 실패했다는 뜻입니다.
- 기상청과 Open-Meteo가 똑같이 실패했으므로 키 문제가 아니라 서버의 외부 접속 문제입니다.
- 서버 PHP에는 `mbstring`도 없습니다. 이 서버 코드에서는 `mb_*` 함수를 쓰면 안 됩니다.

## 서버 접속 가능한 PC에서 할 일
1. `php -m`과 `php -i`로 `curl`, `openssl`, `allow_url_fopen`을 확인합니다.
2. 서버에서 `curl -I https://apihub.kma.go.kr`와 `curl -I https://api.open-meteo.com`로 외부 접속이 되는지 확인합니다.
3. 원인에 따라 조치합니다.
   - curl 확장이 없으면 호스팅에서 켜거나 설치합니다.
   - `allow_url_fopen`이 꺼져 있으면 켭니다.
   - CA 인증서 문제면 `curl.cainfo`와 `openssl.cafile`을 설정합니다.
   - 호스팅이 외부 접속을 막는다면 이 서버에서는 중계가 불가능합니다. 그 경우 중계 위치를 다른 곳으로 옮겨야 합니다. 앱이 직접 호출하는 방식으로 되돌리면 키가 APK에 들어가므로 비권장입니다.
4. 필요하면 `server/weather.php`의 `weatherHttpGet`에서 `file_get_contents` 실패 사유(`error_get_last()`)를 `detail`에 추가합니다.
5. 고친 뒤 확인합니다. 서버 `config.php`의 `'debug' => true`를 켜고 아래 순서로 호출합니다.
   - `POST api.php?r=register`를 `X-Install-Id: <임의 UUID>` 헤더와 JSON 본문 `{"nickname":"…"}`로 보냅니다. 한글 닉네임은 `\uXXXX` 이스케이프로 보내야 합니다.
   - `GET api.php?r=weather&lat=37.57&lon=126.98`을 같은 헤더로 보냅니다.
   - 성공하면 `temp`와 `cond`가 오고, 실패하면 `detail`에 이유가 옵니다.
6. 확인이 끝나면 `debug`를 반드시 `false`로 돌립니다.
7. 성공하면 앱을 완전히 종료했다가 다시 실행합니다(실패 후 2분 쉬는 시간이 풀립니다).

## 주의할 점
- `server/__config.php`는 실제 DB 정보와 관리자 토큰이 들어 있는 파일입니다. 절대 커밋하지 말고, `.gitignore`에 추가하세요.
- `config.sample.php`는 작업 폴더에서 삭제된 상태입니다. `git checkout -- V-STYLE/server/config.sample.php`로 복원한 뒤 비밀 없이 `weather` 블록을 추가해야 합니다.
- `___config.php`는 이미 커밋된 적이 있어 그 안의 DB 비밀번호가 히스토리에 남아 있습니다. 비밀번호를 바꾸는 것을 권합니다.
- 점검용으로 닉네임 `날씨점검` 사용자가 서버 DB에 만들어졌습니다. 지워도 됩니다.
- 커밋하지 않은 항목: `.idea` 변경, `Dataset/KcELECTRA-small-v2022/`.
