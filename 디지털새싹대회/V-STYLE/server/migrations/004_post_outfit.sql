-- 이미 schema.sql로 테이블을 만든 DB에 상황 및 추천 코디 요약 컬럼을 추가한다.
-- 새로 만드는 DB는 schema.sql에 이미 들어 있으니 실행하지 않는다.
ALTER TABLE posts
  ADD COLUMN situation      VARCHAR(20)  NULL AFTER image_alt,
  ADD COLUMN outfit_summary VARCHAR(200) NULL AFTER situation,
  ADD INDEX idx_posts_situation (hidden, situation, id);
