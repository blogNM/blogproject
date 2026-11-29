package com.blognm.mainblog.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.blognm.mainblog.support.IntegrationTest;

/** 서버 두 대가 같이 세는 DB 요청 제한기 (D-83). */
class DbRateLimiterTest extends IntegrationTest {

    @Autowired
    private RateLimiter limiter;

    @Autowired
    private PlatformTransactionManager txManager;

    @Test
    @DisplayName("기본 저장소는 DB이고, 창 안에서는 정한 횟수까지만 되고 창이 지나면 다시 센다")
    void limitAndWindow() {
        assertThat(limiter).isInstanceOf(DbRateLimiter.class);
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire("a", 3, Duration.ofMinutes(1))).isTrue();
        }
        assertThat(limiter.tryAcquire("a", 3, Duration.ofMinutes(1))).isFalse();
        assertThat(limiter.tryAcquire("b", 3, Duration.ofMinutes(1))).isTrue();

        clock.advance(Duration.ofSeconds(59));
        assertThat(limiter.tryAcquire("a", 3, Duration.ofMinutes(1))).isFalse();
        clock.advance(Duration.ofSeconds(1));
        assertThat(limiter.tryAcquire("a", 3, Duration.ofMinutes(1))).isTrue();
        assertThat(jdbc.queryForObject("SELECT request_count FROM rate_limit_buckets WHERE bucket_key = 'a'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("서버 두 대가 동시에 200번 불러도 합쳐서 정한 10번만 통과한다")
    void twoServersShareCount() throws Exception {
        DbRateLimiter serverA = new DbRateLimiter(jdbc, txManager, clock);
        DbRateLimiter serverB = new DbRateLimiter(jdbc, txManager, clock);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Boolean>> calls = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                DbRateLimiter server = i % 2 == 0 ? serverA : serverB;
                calls.add(() -> server.tryAcquire("same", 10, Duration.ofMinutes(1)));
            }
            long passed = 0;
            for (Future<Boolean> f : pool.invokeAll(calls)) {
                if (f.get()) {
                    passed++;
                }
            }
            assertThat(passed).isEqualTo(10);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("부르는 쪽 트랜잭션이 되돌려져도 센 횟수는 남는다 (틀린 비밀번호로 계속 시도하는 경우)")
    void countSurvivesCallerRollback() {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
                limiter.tryAcquire("login:1.2.3.4", 2, Duration.ofMinutes(1));
                throw new IllegalStateException("비밀번호 틀림");
            })).isInstanceOf(IllegalStateException.class);
        }
        assertThat(limiter.tryAcquire("login:1.2.3.4", 2, Duration.ofMinutes(1))).isFalse();
    }

    @Test
    @DisplayName("창이 끝난 줄만 정리 작업이 지운다")
    void cleanup() {
        limiter.tryAcquire("short", 5, Duration.ofMinutes(1));
        limiter.tryAcquire("long", 5, Duration.ofHours(1));
        clock.advance(Duration.ofMinutes(2));
        assertThat(((DbRateLimiter) limiter).deleteExpired()).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT bucket_key FROM rate_limit_buckets", String.class))
                .containsExactly("long");
    }
}
