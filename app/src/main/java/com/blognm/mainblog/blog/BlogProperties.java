package com.blognm.mainblog.blog;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Name;

/** application.yml의 blog.* 값 (BLG-10, D-52). */
@ConfigurationProperties(prefix = "blog")
/**
 * @param inviteValidFor 비공개 블로그 초대 링크가 살아 있는 기간 (D-134)
 */
public record BlogProperties(Limit limit, int pageSize, Duration rejoinAfterReject, Duration inviteValidFor) {

    /** 공개 블로그 수는 5개까지만 올릴 수 있다 (D-51). */
    public static final int MAX_PUBLIC_LIMIT = 5;

    public BlogProperties {
        if (limit.publicCount() < 1 || limit.publicCount() > MAX_PUBLIC_LIMIT) {
            throw new IllegalStateException("BLOG_LIMIT_PUBLIC는 1~" + MAX_PUBLIC_LIMIT + " 사이로 넣어 주세요.");
        }
    }

    public record Limit(@Name("public") int publicCount, @Name("private") int privateCount) {
    }
}
