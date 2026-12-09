-- 코디 공유에 옷 사진(콜라주 1장)을 붙일 수 있게 shares에 컬럼 하나를 추가한다.
-- 이미 007_share.sql을 실행한 DB에서만 실행한다. 새로 만드는 DB는 schema.sql에 이미 들어 있으니 실행하지 않는다.
-- 사진 파일은 DB가 아니라 서버 폴더(share_uploads)에 두고, 여기에는 서버가 정한 무작위 파일 이름만 저장한다.

ALTER TABLE shares ADD COLUMN image VARCHAR(40) NULL;
