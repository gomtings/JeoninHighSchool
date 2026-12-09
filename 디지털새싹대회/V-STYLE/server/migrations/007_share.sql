-- 코디 공유(api.php?r=share_*, s.php)에 쓰는 테이블 2개를 추가한다.
-- 새로 만드는 DB는 schema.sql에 이미 들어 있으니 실행하지 않는다. api.php와 s.php를 올리기 전에 먼저 실행한다.
-- 공유 링크를 받는 가족·지인은 로그인하지 않는다. 링크의 길고 추측할 수 없는 토큰이 열쇠이고, 기한이 지나면 닫힌다.
-- 전화번호는 서버에 저장하지 않는다(문자는 앱이 직접 보낸다).

CREATE TABLE IF NOT EXISTS shares (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  token      CHAR(32)        NOT NULL,              -- 128비트 무작위 값(16진수). 링크에만 들어간다
  user_id    CHAR(36)        NOT NULL,
  summary    VARCHAR(600)    NOT NULL,              -- 공유한 코디의 옷 목록(글). 사진은 올리지 않는다
  created_at DATETIME        NOT NULL,
  expires_at DATETIME        NOT NULL,              -- 이 시각이 지나면 링크가 닫히고, 얼마 뒤 기록도 지운다
  revoked    TINYINT      NOT NULL DEFAULT 0,    -- 주인이 앱에서 링크를 닫았는지 (옷 사진 컬럼은 008_share_image.sql이 추가한다)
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
