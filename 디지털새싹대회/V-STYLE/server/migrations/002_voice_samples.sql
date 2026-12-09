-- 호출어 학습용 목소리 기부 테이블을 추가한다. 새로 만드는 DB는 schema.sql에 이미 들어 있으니 실행하지 않는다.
-- api.php를 올리기 전에 먼저 실행해야 한다.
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
