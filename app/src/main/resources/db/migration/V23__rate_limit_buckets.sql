-- 요청 제한 횟수 (D-83). 서버 두 대가 같은 횟수를 보도록 서버 메모리 대신 DB에서 센다 (SCL-01).
-- 키마다 한 줄, 고정 창(fixed window): 창이 끝나면 같은 줄을 1부터 다시 센다. 끝난 줄은 매시 정리 작업이 지운다.
CREATE TABLE rate_limit_buckets (
  bucket_key VARCHAR(191) NOT NULL COMMENT '무엇을 누가: login:IP, comment:회원번호 같은 꼴',
  window_end BIGINT NOT NULL COMMENT '이 창이 끝나는 시각 (epoch 밀리초)',
  request_count INT NOT NULL COMMENT '이 창에서 들어온 요청 수 (막힌 요청도 셈)',
  PRIMARY KEY (bucket_key),
  KEY idx_rate_limit_buckets_end (window_end)
) COMMENT '요청 제한 횟수 (D-83)';
