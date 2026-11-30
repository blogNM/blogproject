package com.blognm.mainblog.ratelimit;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 창이 끝난 요청 제한 줄을 매시 지운다 (D-83). 두 서버 중 한 곳에서만 돈다 (ShedLock). */
@Component
@ConditionalOnProperty(name = "app.rate-limit.store", havingValue = "db", matchIfMissing = true)
public class RateLimitCleanupJob {

    private final DbRateLimiter limiter;

    public RateLimitCleanupJob(DbRateLimiter limiter) {
        this.limiter = limiter;
    }

    @Scheduled(cron = "0 7 * * * *", zone = "Asia/Seoul")
    @SchedulerLock(name = "rateLimitCleanup")
    public void cleanup() {
        limiter.deleteExpired();
    }
}
