package com.blognm.mainblog.post;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 본문 검색 글자(content_text)가 빈 글을 서버가 뜰 때 채운다 (D-133).
 * 본문 검색을 넣기 전에 쓴 글, 배포 중 옛 서버가 저장한 글이 여기에 해당한다.
 * 200개씩 나눠 채우고, 두 서버가 함께 돌려도 같은 값을 쓰므로 문제가 없다 (SCL-01). 실패해도 서버는 그대로 뜬다.
 */
@Component
public class PostSearchTextBackfill implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PostSearchTextBackfill.class);
    static final int BATCH = 200;

    private final JdbcTemplate jdbc;
    private final MarkdownRenderer markdown;

    public PostSearchTextBackfill(JdbcTemplate jdbc, MarkdownRenderer markdown) {
        this.jdbc = jdbc;
        this.markdown = markdown;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            int filled = fill();
            if (filled > 0) {
                log.info("본문 검색 글자를 채웠습니다: {}개", filled);
            }
        } catch (RuntimeException e) {
            log.warn("본문 검색 글자를 채우지 못했습니다. 다음에 서버가 뜰 때 다시 합니다.", e);
        }
    }

    /** 빈 글을 모두 채우고 채운 개수를 돌려준다. */
    public int fill() {
        int filled = 0;
        long after = 0;
        while (true) {
            List<Row> rows = jdbc.query("""
                    SELECT id, content_md FROM posts WHERE content_text IS NULL AND id > ? ORDER BY id LIMIT ?
                    """, (rs, i) -> new Row(rs.getLong("id"), rs.getString("content_md")), after, BATCH);
            if (rows.isEmpty()) {
                return filled;
            }
            for (Row row : rows) {
                filled += jdbc.update("UPDATE posts SET content_text = ? WHERE id = ? AND content_text IS NULL",
                        markdown.toSearchText(row.contentMd()), row.id());
            }
            after = rows.get(rows.size() - 1).id();
        }
    }

    private record Row(long id, String contentMd) {
    }
}
