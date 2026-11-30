-- 글 본문까지 검색 (D-133). 본문 마크다운에서 사진 주소·문법을 걷어 낸 글자만 따로 두고, 제목과 함께 FULLTEXT(ngram)로 찾는다.
-- 이미 있는 글은 서버가 뜰 때 채운다 (PostSearchTextBackfill). 비어 있는 동안에는 제목으로만 찾아진다.
-- 옛 제목 색인(ft_posts_title)은 배포 중 옛 서버가 쓰므로 남겨 둔다 (늘리고 → 나중에 줄이기, D-132).
ALTER TABLE posts ADD COLUMN content_text MEDIUMTEXT NULL COMMENT '검색용 본문 글자 (마크다운·HTML을 걷어 냄)';
ALTER TABLE posts ADD FULLTEXT KEY ft_posts_title_content (title, content_text) WITH PARSER ngram;

-- 사용 방법 "검색" 안내 문구. 관리자가 고친 안내라면 이 문장이 없으니 건드리지 않는다.
UPDATE notices
SET content_md = REPLACE(content_md, '블로그 이름, 글 제목, 태그, 닉네임을 한 번에 찾아요.',
                         '블로그 이름, 글 제목과 본문, 태그, 닉네임을 한 번에 찾아요.')
WHERE status = 'NORMAL' AND content_md LIKE '%블로그 이름, 글 제목, 태그, 닉네임을 한 번에 찾아요.%';
