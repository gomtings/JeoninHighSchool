-- 이미 schema.sql로 테이블을 만든 DB에 사진 컬럼을 추가한다. 새로 만드는 DB는 schema.sql에 이미 들어 있으니 실행하지 않는다.
-- api.php를 올리기 전에 먼저 실행해야 한다 (컬럼이 없으면 피드 조회가 오류가 난다).
ALTER TABLE posts
  ADD COLUMN image     VARCHAR(40)  NULL AFTER content,
  ADD COLUMN image_alt VARCHAR(300) NULL AFTER image;
