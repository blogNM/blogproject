-- 비공개 블로그 초대 링크 (D-134). 비공개 블로그는 목록·참여 버튼이 없어 멤버가 들어올 길이 없었다.
-- 블로그장(또는 멤버 관리 권한이 있는 부블로그장)이 링크를 만들어 나눠 주면, 받은 회원은 승인 없이 바로 멤버가 된다.
-- 새로 만들면 이전 링크는 막히고, BLOG_INVITE_VALID_FOR(기본 7일)이 지나도 막힌다. 공개·일부 공개로 바꾸면 없앤다.
ALTER TABLE blogs
  ADD COLUMN invite_token CHAR(32) NULL COMMENT '비공개 블로그 초대 링크 값. 새로 만들면 교체 (D-134)' AFTER share_token,
  ADD COLUMN invite_expires_at DATETIME NULL COMMENT '초대 링크가 막히는 시각 (D-134)' AFTER invite_token;
