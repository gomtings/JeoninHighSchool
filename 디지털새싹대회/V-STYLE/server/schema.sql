-- V-STYLE 커뮤니티 DB (MySQL 5.7+ / MariaDB 10.3+)
-- 모아 두는 정보는 설치 ID(랜덤 UUID), 자동 닉네임, 글·댓글·신고, 제재 점수뿐이다.
-- 이름·전화번호·기기 정보·성별·연령대·위치는 저장하지 않는다.

CREATE TABLE IF NOT EXISTS users (
  id               CHAR(36)      NOT NULL PRIMARY KEY,           -- 앱이 만든 랜덤 설치 ID (밖으로 노출하지 않는다)
  nickname         VARCHAR(40)   NOT NULL,
  created_at       DATETIME      NOT NULL,                       -- UTC
  strike_score     DECIMAL(4,1)  NOT NULL DEFAULT 0,             -- 경고 누적 점수. 3점이 되면 제한이 걸리고 0으로 돌아간다
  restricted_until DATETIME      NULL                            -- UTC. 이 시각까지 글·댓글 작성 제한
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS posts (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id    CHAR(36)        NOT NULL,
  content    VARCHAR(1000)   NOT NULL,
  image      VARCHAR(40)     NULL,                               -- 서버가 만든 사진 파일 이름 (무작위 32자 + .jpg)
  image_alt  VARCHAR(300)    NULL,                               -- 사진 설명(화면 읽기용)
  situation  VARCHAR(20)     NULL,                               -- 상황 태그(등교/출근, 데이트, 운동, 일상)
  outfit_summary VARCHAR(200) NULL,                              -- 선택한 추천 코디 요약
  poll_a     VARCHAR(120)    NULL,                               -- 코디 투표 1번 선택지
  poll_b     VARCHAR(120)    NULL,                               -- 코디 투표 2번 선택지
  hidden     TINYINT      NOT NULL DEFAULT 0,
  created_at DATETIME        NOT NULL,
  INDEX idx_posts_feed (hidden, id),
  INDEX idx_posts_situation (hidden, situation, id),
  INDEX idx_posts_user (user_id, created_at),
  CONSTRAINT fk_posts_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS comments (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  post_id    BIGINT UNSIGNED NOT NULL,
  user_id    CHAR(36)        NOT NULL,
  content    VARCHAR(500)    NOT NULL,
  hidden     TINYINT      NOT NULL DEFAULT 0,
  created_at DATETIME        NOT NULL,
  INDEX idx_comments_post (post_id, id),
  INDEX idx_comments_user (user_id, created_at),
  CONSTRAINT fk_comments_post FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE,
  CONSTRAINT fk_comments_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS post_votes (
  post_id    BIGINT UNSIGNED NOT NULL,
  user_id    CHAR(36)        NOT NULL,
  choice     ENUM('A','B')   NOT NULL,
  created_at DATETIME        NOT NULL,
  PRIMARY KEY (post_id, user_id),
  CONSTRAINT fk_vote_post FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE,
  CONSTRAINT fk_vote_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS reports (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  target_type ENUM('post','comment') NOT NULL,
  target_id   BIGINT UNSIGNED NOT NULL,
  reporter_id CHAR(36)        NOT NULL,
  created_at  DATETIME        NOT NULL,
  UNIQUE KEY uq_report (target_type, target_id, reporter_id),   -- 같은 사람이 같은 글을 여러 번 신고해도 1건
  CONSTRAINT fk_reports_user FOREIGN KEY (reporter_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 호출어 학습용 목소리 기부. 사용자가 설정에서 동의하고 직접 녹음한 짧은 음성만 받는다.
CREATE TABLE IF NOT EXISTS voice_samples (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id     CHAR(36)        NOT NULL,
  kind        ENUM('wake','other') NOT NULL,                     -- wake: 호출어("헤이 스타일"), other: 호출어가 아닌 문장
  text        VARCHAR(100)    NOT NULL,                          -- 사용자가 읽은 문장
  file        CHAR(36)        NOT NULL,                          -- 서버가 만든 무작위 파일 이름 (32자 + .wav)
  duration_ms INT UNSIGNED    NOT NULL,
  created_at  DATETIME        NOT NULL,                          -- UTC
  INDEX idx_voice_user (user_id, created_at),
  CONSTRAINT fk_voice_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 호출어 평생 누적 기여 카운트 (사용자가 음성을 지워도 익명 누적 수치만 보존하여 과적합 재녹음 방지)
CREATE TABLE IF NOT EXISTS voice_lifetime (
  user_id        CHAR(36)     NOT NULL PRIMARY KEY,
  total_uploaded INT UNSIGNED NOT NULL DEFAULT 0,
  updated_at     DATETIME     NOT NULL,
  CONSTRAINT fk_voice_lifetime_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- QR 및 NFC 태그 배송 신청. 태그 신청 시에만 배송 정보와 사전 등록할 옷 식별 목록(사진 제외)을 명시적 동의 후 저장한다.
CREATE TABLE IF NOT EXISTS tag_requests (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id        CHAR(36)        NOT NULL,
  tag_type       ENUM('qr','nfc','both') NOT NULL,
  quantity       TINYINT UNSIGNED NOT NULL,
  recipient_name VARCHAR(60)     NOT NULL,
  phone          VARCHAR(30)     NOT NULL,
  address        VARCHAR(300)    NOT NULL,
  memo           VARCHAR(200)    NOT NULL DEFAULT '',
  items_json     MEDIUMTEXT      NULL,                           -- [{id, uri, category, label}, ...]
  status         ENUM('pending','shipped','cancelled') NOT NULL DEFAULT 'pending',
  created_at     DATETIME        NOT NULL,
  INDEX idx_tag_user (user_id, created_at),
  CONSTRAINT fk_tag_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- (2단계, 필요해질 때) 반복 위반자를 위한 전화번호 HMAC 제재 목록은 users와 연결하지 않는 별도 테이블로 둔다.
-- CREATE TABLE ban_hashes (hash CHAR(64) PRIMARY KEY, until DATETIME NOT NULL);

-- 날씨 중계 (api.php?r=weather). 위치는 사용자별로 저장하지 않는다.
-- 이미 만들어 둔 DB에는 migrations/006_weather.sql을 실행한다.
CREATE TABLE IF NOT EXISTS weather_cache (
  cell_key   VARCHAR(24)  NOT NULL PRIMARY KEY,     -- 한국은 기상청 격자("g60_127"), 그 밖은 0.05도로 뭉친 좌표("c750_2540")
  source     VARCHAR(12)  NOT NULL,                 -- kma | open_meteo
  temp       SMALLINT     NOT NULL,
  cond       VARCHAR(10)  NOT NULL,                 -- clear | cloudy | rain | snow | fog | thunder
  fetched_at INT UNSIGNED NOT NULL,                 -- 받아 온 시각(epoch 초)
  expires_at INT UNSIGNED NOT NULL                  -- 이 시각까지는 서버를 다시 부르지 않고 이 값을 쓴다
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS weather_calls (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id    CHAR(36)        NOT NULL,
  ip_hash    CHAR(16)        NOT NULL,              -- 하루 단위로 바뀌는 해시
  created_at INT UNSIGNED    NOT NULL,
  INDEX idx_weather_user (user_id, created_at),
  INDEX idx_weather_ip (ip_hash, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS weather_upstream (
  day      DATE         NOT NULL,
  provider VARCHAR(12)  NOT NULL,
  calls    INT UNSIGNED NOT NULL DEFAULT 0,
  PRIMARY KEY (day, provider)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 코디 공유 (api.php?r=share_*, s.php). 이미 만들어 둔 DB에는 migrations/007_share.sql을 실행한다.
CREATE TABLE IF NOT EXISTS shares (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  token      CHAR(32)        NOT NULL,              -- 128비트 무작위 값(16진수). 링크에만 들어간다
  user_id    CHAR(36)        NOT NULL,
  summary    VARCHAR(600)    NOT NULL,              -- 공유한 코디의 옷 목록(글). 사진은 올리지 않는다
  created_at DATETIME        NOT NULL,
  expires_at DATETIME        NOT NULL,              -- 이 시각이 지나면 링크가 닫히고, 얼마 뒤 기록도 지운다
  revoked    TINYINT      NOT NULL DEFAULT 0,    -- 주인이 앱에서 링크를 닫았는지
  image      VARCHAR(40)     NULL,                  -- 옷 사진 콜라주 파일 이름(서버가 정한 무작위 이름). 파일은 share_uploads 폴더에 있다
  UNIQUE KEY uq_shares_token (token),
  INDEX idx_shares_user (user_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS share_comments (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  share_id   BIGINT UNSIGNED NOT NULL,
  name       VARCHAR(40)     NOT NULL,              -- 의견을 남긴 사람이 적은 이름(선택, 없으면 "가족·지인")
  reaction   VARCHAR(12)     NULL,                  -- good | change | unsure
  content    VARCHAR(600)    NOT NULL,
  ip_hash    CHAR(16)        NOT NULL,              -- 하루 단위로 바뀌는 해시(도배 방지용)
  created_at DATETIME        NOT NULL,
  seen       TINYINT      NOT NULL DEFAULT 0,    -- 주인이 앱에서 확인했는지
  hidden     TINYINT      NOT NULL DEFAULT 0,    -- 주인이 숨긴 의견
  INDEX idx_share_comments_share (share_id, created_at),
  INDEX idx_share_comments_ip (ip_hash, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
