-- 이미 schema.sql로 테이블을 만든 DB에 A vs B 코디 투표 컬럼과 투표 기록 테이블을 추가한다.
-- 새로 만드는 DB는 schema.sql에 이미 들어 있으니 실행하지 않는다.
ALTER TABLE posts
  ADD COLUMN poll_a VARCHAR(120) NULL AFTER outfit_summary,
  ADD COLUMN poll_b VARCHAR(120) NULL AFTER poll_a;

CREATE TABLE IF NOT EXISTS post_votes (
  post_id    BIGINT UNSIGNED NOT NULL,
  user_id    CHAR(36)        NOT NULL,
  choice     ENUM('A','B')   NOT NULL,
  created_at DATETIME        NOT NULL,
  PRIMARY KEY (post_id, user_id),
  CONSTRAINT fk_vote_post FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE,
  CONSTRAINT fk_vote_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
