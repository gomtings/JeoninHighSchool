-- 날씨 중계(api.php?r=weather)에 쓰는 테이블 3개를 추가한다.
-- 새로 만드는 DB는 schema.sql에 이미 들어 있으니 실행하지 않는다. api.php를 올리기 전에 먼저 실행해야 한다.
-- 위치는 사용자별로 저장하지 않는다. 캐시에는 "약 5km 지역 칸"과 그 칸의 날씨만 들어간다.

-- 지역 칸별 최신 날씨. 같은 칸을 요청하는 모든 사용자가 이 값을 함께 쓴다.
CREATE TABLE IF NOT EXISTS weather_cache (
  cell_key   VARCHAR(24)  NOT NULL PRIMARY KEY,     -- 한국은 기상청 격자("g60_127"), 그 밖은 0.05도로 뭉친 좌표("c750_2540")
  source     VARCHAR(12)  NOT NULL,                 -- kma | open_meteo
  temp       SMALLINT     NOT NULL,
  cond       VARCHAR(10)  NOT NULL,                 -- clear | cloudy | rain | snow | fog | thunder
  fetched_at INT UNSIGNED NOT NULL,                 -- 받아 온 시각(epoch 초)
  expires_at INT UNSIGNED NOT NULL                  -- 이 시각까지는 서버를 다시 부르지 않고 이 값을 쓴다
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 호출 한도 계산용 기록. 좌표는 없고, IP는 하루 단위로 바뀌는 해시만 둔다. 이틀이 지나면 지운다.
CREATE TABLE IF NOT EXISTS weather_calls (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id    CHAR(36)        NOT NULL,
  ip_hash    CHAR(16)        NOT NULL,
  created_at INT UNSIGNED    NOT NULL,
  INDEX idx_weather_user (user_id, created_at),
  INDEX idx_weather_ip (ip_hash, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 날씨 서버(기상청, Open-Meteo)에 하루에 몇 번 요청했는지. 제공처의 하루 한도를 넘지 않게 막는 데 쓴다.
CREATE TABLE IF NOT EXISTS weather_upstream (
  day      DATE         NOT NULL,
  provider VARCHAR(12)  NOT NULL,
  calls    INT UNSIGNED NOT NULL DEFAULT 0,
  PRIMARY KEY (day, provider)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
