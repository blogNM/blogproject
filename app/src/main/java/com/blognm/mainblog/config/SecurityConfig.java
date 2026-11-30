package com.blognm.mainblog.config;

import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.CrossOriginOpenerPolicyHeaderWriter.CrossOriginOpenerPolicy;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import com.blognm.mainblog.auth.AccessTokenValidator;
import com.blognm.mainblog.auth.AdminTokenCheck;
import com.blognm.mainblog.auth.CookieOAuth2AuthorizationRequestRepository;
import com.blognm.mainblog.auth.JwtAuthenticationFilter;
import com.blognm.mainblog.auth.JwtProvider;
import com.blognm.mainblog.auth.NoStoreAuthorizedClientRepository;
import com.blognm.mainblog.auth.SelectAccountRequestResolver;
import com.blognm.mainblog.auth.SocialLoginHandler;

/**
 * 보안 헤더·CSRF·인증 (SEC-10, SEC-11, SEC-12, 헌법 III).
 * 주소 단위로 비회원·회원을 나누고, 블로그별 역할은 @PreAuthorize("@blogAuth...")로 매 요청 DB에서 확인한다.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    /** reCAPTCHA 스크립트·iframe만 바깥 주소를 허용한다. 스크립트는 어느 화면에서도 인라인을 허용하지 않는다. */
    static final String CSP = csp("'self'");

    /**
     * 글쓰기 화면과 관리자 화면(공지 쓰기, D-106)만 인라인 style을 허용한다. Toast UI Editor가 style 속성으로 화면을 그리기 때문이다.
     * 관리자 화면은 탭을 주소의 #로 고르는 한 페이지라 공지 탭만 따로 고를 수 없다. 관리자만 열 수 있다.
     * 에디터 파일은 서버에 두고(/vendor/toastui) 바깥 주소에서 받지 않는다. 스크립트 규칙은 같다.
     * 회원·관리자 로그인 화면도 허용한다. Google reCAPTCHA 상자가 style 속성으로 크기와 숨김을 주기 때문이다 (D-118).
     */
    static final String EDITOR_CSP = csp("'self' 'unsafe-inline'");

    static final RequestMatcher EDITOR_PAGES = new OrRequestMatcher(
            PathPatternRequestMatcher.withDefaults().matcher("/blog/*/write"),
            PathPatternRequestMatcher.withDefaults().matcher("/write"),
            PathPatternRequestMatcher.withDefaults().matcher("/blog/*/posts/*/edit"),
            PathPatternRequestMatcher.withDefaults().matcher("/post-edit.html"),
            PathPatternRequestMatcher.withDefaults().matcher("/admin/index.html"),
            PathPatternRequestMatcher.withDefaults().matcher("/login.html"),
            PathPatternRequestMatcher.withDefaults().matcher("/admin/login.html"));

    /**
     * 이 사이트가 쓰지 않는 브라우저 기능(카메라·마이크·위치·결제 등)은 아예 끈다 (D-127).
     * 글 본문이나 reCAPTCHA 틀 안에서도 이 기능을 부를 수 없다.
     */
    static final String PERMISSIONS_POLICY = String.join(", ", "camera=()", "microphone=()", "geolocation=()",
            "payment=()", "usb=()", "serial=()", "bluetooth=()", "hid=()", "midi=()", "magnetometer=()",
            "gyroscope=()", "accelerometer=()", "display-capture=()", "browsing-topics=()", "interest-cohort=()");

    private static String csp(String styleSrc) {
        return String.join("; ",
                "default-src 'self'",
                // 로봇 확인 Google reCAPTCHA (D-118). Google이 권하는 주소만 연다
                "script-src 'self' https://www.google.com/recaptcha/ https://www.gstatic.com/recaptcha/",
                "frame-src https://www.google.com/recaptcha/ https://recaptcha.google.com/recaptcha/",
                "style-src " + styleSrc,
                "img-src 'self' data:",
                "connect-src 'self' https://www.google.com/recaptcha/",
                "object-src 'none'",
                "base-uri 'self'",
                "form-action 'self'",
                "frame-ancestors 'none'");
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtProvider jwtProvider,
            AccessTokenValidator tokenValidator, AdminTokenCheck adminCheck, AppProperties props,
            ObjectProvider<ClientRegistrationRepository> socialClients, SocialLoginHandler socialHandler,
            CookieOAuth2AuthorizationRequestRepository socialRequests)
            throws Exception {
        CookieCsrfTokenRepository csrfRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfRepository.setCookieCustomizer(c -> c.secure(props.auth().cookieSecure()).sameSite("Lax"));
        // 화면(api.js)은 쿠키 값을 그대로 X-XSRF-TOKEN 헤더에 넣는다.
        CsrfTokenRequestAttributeHandler csrfHandler = new CsrfTokenRequestAttributeHandler();
        csrfHandler.setCsrfRequestAttributeName(null);

        http
                .csrf(csrf -> csrf.csrfTokenRepository(csrfRepository).csrfTokenRequestHandler(csrfHandler)
                        // 릴리스 공지는 브라우저가 아니라 서버 안의 워크플로가 토큰 헤더로 부른다 (D-97)
                        .ignoringRequestMatchers(PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/release-notices")))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(f -> f.disable())
                .httpBasic(b -> b.disable())
                .logout(l -> l.disable())
                .headers(h -> h
                        .frameOptions(f -> f.deny())
                        .permissionsPolicyHeader(p -> p.policy(PERMISSIONS_POLICY))
                        // 다른 사이트가 새 창으로 우리 화면을 열어도 window.opener로 손대지 못하게 한다 (D-127).
                        // 소셜 로그인은 팝업이 아니라 같은 창 이동이라 영향이 없다
                        .crossOriginOpenerPolicy(c -> c.policy(
                                CrossOriginOpenerPolicy.SAME_ORIGIN))
                        .contentTypeOptions(c -> {
                        })
                        .httpStrictTransportSecurity(hsts -> hsts.includeSubDomains(true).maxAgeInSeconds(31536000))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(EDITOR_PAGES,
                                new StaticHeadersWriter("Content-Security-Policy", EDITOR_CSP)))
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(new NegatedRequestMatcher(EDITOR_PAGES),
                                new StaticHeadersWriter("Content-Security-Policy", CSP))))
                .authorizeHttpRequests(auth -> auth
                        // 관리자 페이지는 주소 단위로 관리자만 (SEC-11). 로그인 화면과 로그인 요청만 열어 둔다.
                        .requestMatchers("/admin/login.html", "/api/admin/auth/login").permitAll()
                        .requestMatchers("/admin", "/admin/**", "/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/auth/**", "/api/csrf").permitAll()
                        // 배포 스크립트가 새 서버가 준비됐는지 묻는 주소 (D-111)
                        .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                        // 릴리스 공지: 로그인 대신 서버에만 있는 토큰으로 확인한다 (D-97)
                        .requestMatchers(HttpMethod.POST, "/api/release-notices").permitAll()
                        // 블로그 목록·검색·블로그 정보는 비회원도 본다. 비공개 여부는 서비스가 다시 확인한다.
                        .requestMatchers(HttpMethod.GET, "/api/blogs", "/api/blogs/*").permitAll()
                        // 비공개 블로그 초대 링크를 연 화면은 로그인 전에도 블로그 이름을 보인다 (D-134)
                        .requestMatchers(HttpMethod.GET, "/api/blogs/*/invite").permitAll()
                        // 글 목록·카테고리·글 상세도 공개 범위 안에서 비회원이 읽는다 (004).
                        .requestMatchers(HttpMethod.GET, "/api/blogs/*/posts", "/api/blogs/*/categories",
                                "/api/posts/*", "/api/posts/*/comments").permitAll()
                        // 블로그 통계용 방문 기록 (D-112). 로그인하지 않은 방문자도 보낸다
                        .requestMatchers(HttpMethod.POST, "/api/blogs/*/visits").permitAll()
                        // 메인 피드·공지·통합 검색 (004 4단계). 팔로우·구독 탭은 서비스가 로그인을 확인한다.
                        .requestMatchers(HttpMethod.GET, "/api/feed", "/api/notices", "/api/notices/*", "/api/search").permitAll()
                        // 프로필·팔로워·내 활동 목록 (5단계). 비공개로 둔 목록은 서비스가 막는다 (D-91).
                        .requestMatchers(HttpMethod.GET, "/api/members/*", "/api/members/*/*").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> {
                            String uri = req.getRequestURI();
                            if (uri.equals("/admin") || uri.startsWith("/admin/")) {
                                res.sendRedirect("/admin/login.html");
                            } else {
                                writeError(res, HttpStatus.UNAUTHORIZED, "LOGIN_REQUIRED", "로그인이 필요합니다.");
                            }
                        })
                        .accessDeniedHandler((req, res, ex) -> writeError(res, HttpStatus.FORBIDDEN,
                                "FORBIDDEN", "요청을 처리할 수 없습니다. 페이지를 새로고침한 뒤 다시 시도해 주세요.")))
                .addFilterBefore(new JwtAuthenticationFilter(jwtProvider, tokenValidator, adminCheck), UsernamePasswordAuthenticationFilter.class);
        // 구글 로그인 (D-103)·네이버 로그인 (D-107)·카카오 로그인 (D-108). CLIENT_ID가 있는 회사만 /oauth2/authorization/{google|naver|kakao} 주소를 연다.
        // 로그인 화면은 우리 화면을 쓰고, 끝나면 SocialLoginHandler가 JWT 쿠키를 내려준다.
        ClientRegistrationRepository clients = socialClients.getIfAvailable();
        if (clients != null) {
            http.oauth2Login(o -> o
                    .clientRegistrationRepository(clients)
                    .loginPage("/login.html")
                    // 카카오·구글은 매번 계정 고르기 화면을 띄운다 (D-108)
                    // 서버가 두 대라 로그인 요청 값(state 등)은 세션이 아니라 암호화한 쿠키에 둔다 (D-111)
                    .authorizationEndpoint(a -> a.authorizationRequestResolver(new SelectAccountRequestResolver(clients))
                            .authorizationRequestRepository(socialRequests))
                    .authorizedClientRepository(new NoStoreAuthorizedClientRepository())
                    .successHandler(socialHandler)
                    .failureHandler(socialHandler));
        }
        return http.build();
    }

    /** 비밀번호는 bcrypt로만 저장한다 (SEC-01, D-81). */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    private static void writeError(jakarta.servlet.http.HttpServletResponse res, HttpStatus status, String code,
            String message) throws java.io.IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding(StandardCharsets.UTF_8.name());
        res.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }
}
