package com.blognm.mainblog.blog;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;

import com.blognm.mainblog.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;

/** 비공개 블로그 초대 링크 (D-134) */
class InviteTest extends IntegrationTest {

    private Cookie[] owner;
    private Cookie[] guest;

    @BeforeEach
    void setUp() throws Exception {
        owner = member("owner@example.com", "블로그장");
        guest = member("guest@example.com", "손님");
        postAs("/api/blogs", """
                {"slug":"secret","name":"비밀 모임","description":"우리끼리","visibility":"PRIVATE","joinPolicy":"APPROVAL"}""",
                owner).andExpect(status().isOk());
    }

    private String newInvite() throws Exception {
        String body = postAs("/api/blogs/secret/invite-link", null, owner).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }

    private void accept(String code, Cookie[] who, String expectCode) throws Exception {
        var res = postAs("/api/blogs/secret/invite/accept", "{\"code\":\"" + code + "\"}", who);
        if (expectCode == null) {
            res.andExpect(status().isOk()).andExpect(jsonPath("$.joined").value(true));
        } else {
            res.andExpect(jsonPath("$.code").value(expectCode));
        }
    }

    @Test
    @DisplayName("초대 링크를 받은 회원은 승인제여도 바로 멤버가 되고, 로그인 전에도 블로그 이름은 보인다")
    void acceptInvite() throws Exception {
        getAs("/api/blogs/secret/invite-link", owner).andExpect(jsonPath("$.token").doesNotExist());
        String code = newInvite();

        mvc.perform(MockMvcRequestBuilders.get("/api/blogs/secret/invite").param("code", code))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("비밀 모임"))
                .andExpect(jsonPath("$.alreadyMember").value(false));
        // 비공개라 초대 없이는 여전히 보이지 않는다
        getAs("/api/blogs/secret", guest).andExpect(status().isNotFound());

        accept(code, guest, null);
        getAs("/api/blogs/secret", guest).andExpect(jsonPath("$.myRole").value("MEMBER"));
        getAs("/api/blogs/secret/invite?code=" + code, guest).andExpect(jsonPath("$.alreadyMember").value(true));
        accept(code, guest, "ALREADY_MEMBER");

        // 링크는 여러 사람이 쓸 수 있다
        accept(code, member("third@example.com", "셋째"), null);
        getAs("/api/blogs/secret", owner).andExpect(jsonPath("$.memberCount").value(3));
    }

    @Test
    @DisplayName("새로 만들거나 끄거나 7일이 지나거나 공개로 바꾸면 이전 링크는 막힌다")
    void linkLifecycle() throws Exception {
        String first = newInvite();
        String second = newInvite();
        accept(first, guest, "INVITE_INVALID");
        mvc.perform(MockMvcRequestBuilders.get("/api/blogs/secret/invite").param("code", first))
                .andExpect(status().isNotFound());
        getAs("/api/blogs/secret/invite-link", owner).andExpect(jsonPath("$.token").value(second));

        sendAs(HttpMethod.DELETE, "/api/blogs/secret/invite-link", null, owner).andExpect(status().isOk());
        accept(second, guest, "INVITE_INVALID");

        String third = newInvite();
        clock.advance(Duration.ofDays(7));
        // 로그인도 그사이 만료되므로 다시 로그인한다
        owner = login("owner@example.com", "Abcd1234!");
        guest = login("guest@example.com", "Abcd1234!");
        accept(third, guest, "INVITE_INVALID");
        getAs("/api/blogs/secret/invite-link", owner).andExpect(jsonPath("$.token").doesNotExist());

        String fourth = newInvite();
        sendAs(HttpMethod.PUT, "/api/blogs/secret", """
                {"name":"비밀 모임","visibility":"PUBLIC","joinPolicy":"APPROVAL","tags":[]}""", owner)
                .andExpect(status().isOk());
        accept(fourth, guest, "INVITE_INVALID");
        postAs("/api/blogs/secret/invite-link", null, owner).andExpect(jsonPath("$.code").value("NOT_PRIVATE"));
        // 틀린 주소·빈 값
        accept("", guest, "INVITE_INVALID");
        postAs("/api/blogs/nope/invite/accept", "{\"code\":\"" + fourth + "\"}", guest)
                .andExpect(jsonPath("$.code").value("INVITE_INVALID"));
    }

    @Test
    @DisplayName("멤버 관리 권한이 없으면 링크를 보거나 만들 수 없다")
    void onlyManagers() throws Exception {
        String code = newInvite();
        getAs("/api/blogs/secret/invite-link", guest).andExpect(status().isForbidden());
        accept(code, guest, null);
        postAs("/api/blogs/secret/invite-link", null, guest).andExpect(status().isForbidden());
        getAs("/api/blogs/secret/invite-link", guest).andExpect(status().isForbidden());
        // 로그인하지 않으면 받아들일 수 없다
        mvc.perform(MockMvcRequestBuilders.post("/api/blogs/secret/invite/accept")
                .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()
                        .asHeader())
                .contentType("application/json").content("{\"code\":\"" + code + "\"}"))
                .andExpect(MockMvcResultMatchers.status().isUnauthorized());
    }

    @Test
    @DisplayName("블로그장과 차단한 사이나 강제 퇴장된 회원은 링크가 있어도 들어올 수 없다")
    void blockedOrKicked() throws Exception {
        String code = newInvite();
        long ownerId = jdbc.queryForObject("SELECT id FROM members WHERE email = 'owner@example.com'", Long.class);
        postAs("/api/members/" + ownerId + "/block", null, guest).andExpect(status().isOk());
        accept(code, guest, "JOIN_BLOCKED");

        Cookie[] bad = member("bad@example.com", "말썽");
        accept(code, bad, null);
        long badId = jdbc.queryForObject("SELECT id FROM members WHERE email = 'bad@example.com'", Long.class);
        postAs("/api/blogs/secret/members/" + badId + "/sanctions", """
                {"action":"KICK","reasonCode":"SPAM","reason":"광고"}""", owner).andExpect(status().isOk());
        accept(code, bad, "JOIN_BLACKLISTED");
    }
}
