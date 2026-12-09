-- 호출어 학습용 목소리 평생 누적 기여 카운트 테이블.
-- 사용자가 개인정보 보호를 위해 "올린 녹음 모두 지우기"를 수행해 실제 음성 파일을 파기하더라도,
-- 모델 과적합 어뷰징(한도 채우고 삭제 후 재기여 반복)을 막기 위해 익명 기여 누적 횟수만 안전하게 보존한다.
CREATE TABLE IF NOT EXISTS voice_lifetime (
  user_id        CHAR(36)     NOT NULL PRIMARY KEY,
  total_uploaded INT UNSIGNED NOT NULL DEFAULT 0,
  updated_at     DATETIME     NOT NULL,
  CONSTRAINT fk_voice_lifetime_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 기존 업로드 기록이 있는 사용자 초기 누적 카운트 동기화
INSERT IGNORE INTO voice_lifetime (user_id, total_uploaded, updated_at)
SELECT user_id, COUNT(*), UTC_TIMESTAMP() FROM voice_samples GROUP BY user_id;

