package com.blognm.mainblog.ratelimit;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Duration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 서버 두 대가 같이 세는 요청 제한 (D-83). rate_limit_buckets 한 줄을 고정 창으로 센다.
 *
 * <p>한 문장(INSERT … ON DUPLICATE KEY UPDATE)으로 늘리고, 늘어난 값을 같은 연결의 LAST_INSERT_ID(expr)로 돌려받는다.
 * 그래서 두 서버가 동시에 불러도 같은 숫자를 두 번 받지 않는다.
 *
 * <p>부르는 쪽 트랜잭션과 따로(REQUIRES_NEW) 커밋한다. 로그인 실패처럼 부르는 쪽이 예외로 되돌려져도 센 횟수는 남아야 하기 때문이다.
 */
@Component
@ConditionalOnProperty(name = "app.rate-limit.store", havingValue = "db", matchIfMissing = true)
public class DbRateLimiter implements RateLimiter {

    // 창이 끝났으면 1부터 다시, 아니면 1 더한다. MySQL은 SET을 왼쪽부터 계산하므로
    // request_count를 정할 때 window_end는 아직 옛 값이다.
    private static final String UPSERT = """
            INSERT INTO rate_limit_buckets (bucket_key, window_end, request_count) VALUES (?, ?, LAST_INSERT_ID(1))
            ON DUPLICATE KEY UPDATE
              request_count = LAST_INSERT_ID(IF(window_end <= ?, 1, request_count + 1)),
              window_end = IF(window_end <= ?, ?, window_end)""";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    public DbRateLimiter(JdbcTemplate jdbc, PlatformTransactionManager txManager, Clock clock) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    @Override
    public boolean tryAcquire(String key, int limit, Duration window) {
        long now = clock.millis();
        long end = now + window.toMillis();
        Long count = tx.execute(status -> jdbc.execute((ConnectionCallback<Long>) con -> {
            try (PreparedStatement ps = con.prepareStatement(UPSERT)) {
                ps.setString(1, key);
                ps.setLong(2, end);
                ps.setLong(3, now);
                ps.setLong(4, now);
                ps.setLong(5, end);
                ps.executeUpdate();
            }
            try (PreparedStatement ps = con.prepareStatement("SELECT LAST_INSERT_ID()");
                    ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }));
        return count != null && count <= limit;
    }

    /** 창이 끝난 줄을 지운다. 한 번에 많이 잠그지 않도록 나눠 지운다. */
    public int deleteExpired() {
        long now = clock.millis();
        int total = 0;
        int n;
        do {
            n = jdbc.update("DELETE FROM rate_limit_buckets WHERE window_end <= ? LIMIT 1000", now);
            total += n;
        } while (n == 1000);
        return total;
    }
}
