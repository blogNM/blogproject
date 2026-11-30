package com.blognm.mainblog.ratelimit;

import java.time.Duration;

/**
 * IP별·회원별 요청 제한 (D-80). 저장소는 이 인터페이스 뒤에 둔다 (헌법 V).
 * 기본은 서버 두 대가 같이 세는 MySQL(DbRateLimiter, D-83), app.rate-limit.store=memory 면 서버 메모리.
 */
public interface RateLimiter {

    /** key로 window 안에 limit번까지 허용한다. 넘으면 false. */
    boolean tryAcquire(String key, int limit, Duration window);
}
