package com.soma.yeolo.global.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.HandlerMapping;

/** 접근 로그의 출처·경로·예외 위치 정규화와 로그 인젝션 방어를 검증한다. */
class RequestLoggingFilterTest {

    @Test
    void 헤더가_없거나_비어_있으면_null이다() {
        assertThat(RequestLoggingFilter.appVersion(new MockHttpServletRequest())).isNull();
        assertThat(RequestLoggingFilter.appVersion(withVersion("   "))).isNull();
        assertThat(RequestLoggingFilter.appVersion(withVersion("\n\t"))).isNull();
    }

    @Test
    void 정상_버전은_그대로_남긴다() {
        assertThat(RequestLoggingFilter.appVersion(withVersion("1.4.2"))).isEqualTo("1.4.2");
        assertThat(RequestLoggingFilter.appVersion(withVersion(" 1.4.2 (build 88) "))).isEqualTo("1.4.2 (build 88)");
    }

    @Test
    void 허용_문자_밖은_지우고_길이는_자른다() {
        // 개행·유니코드 줄 구분자(U+2028)·NEL(U+0085)로 가짜 로그 줄을 만들 수 없다.
        assertThat(RequestLoggingFilter.appVersion(withVersion("1.0\n<-- GET /x 200"))).isEqualTo("1.0 -- GET x 200");
        assertThat(RequestLoggingFilter.appVersion(withVersion("1.0\u2028<-- GET /x 200"))).isEqualTo("1.0 -- GET x 200");
        assertThat(RequestLoggingFilter.appVersion(withVersion("1.0\u0085<-- GET /x 200"))).isEqualTo("1.0 -- GET x 200");
        assertThat(RequestLoggingFilter.appVersion(withVersion("v".repeat(100)))).hasSize(32);
    }

    @Test
    void 경로_정규화는_ID와_토큰을_치환하고_비API_경로는_묶는다() {
        assertThat(RequestLoggingFilter.normalizeApiPath("/api/courses/550e8400-e29b-41d4-a716-446655440000"))
                .isEqualTo("/api/courses/{id}");
        assertThat(RequestLoggingFilter.normalizeApiPath("/api/courses/12345/days")).isEqualTo("/api/courses/{id}/days");
        assertThat(RequestLoggingFilter.normalizeApiPath("/api/share-links/secret-invite-token/accept"))
                .isEqualTo("/api/share-links/{shareToken}/accept");
        assertThat(RequestLoggingFilter.normalizeApiPath("/api/profile-images/user-dir/avatar.png"))
                .isEqualTo("/api/profile-images/{id}/{id}");
        assertThat(RequestLoggingFilter.normalizeApiPath("/api/v1/" + "a".repeat(40))).isEqualTo("/api/v1/{token}");
        assertThat(RequestLoggingFilter.normalizeApiPath("/wp-login.php")).isEqualTo("/other");
        assertThat(RequestLoggingFilter.normalizeApiPath("/.env")).isEqualTo("/other");
    }

    @Test
    void route는_매칭_패턴을_우선하되_미매핑과_와일드카드는_정규화한다() {
        MockHttpServletRequest matched = new MockHttpServletRequest("GET", "/api/courses/123");
        matched.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/courses/{courseId}");
        assertThat(RequestLoggingFilter.route(matched, "COURSE_NOT_FOUND")).isEqualTo("/api/courses/{courseId}");

        MockHttpServletRequest wildcard = new MockHttpServletRequest("GET", "/api/v1/old-endpoint");
        wildcard.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/**");
        assertThat(RequestLoggingFilter.route(wildcard, "UNMAPPED_API")).isEqualTo("/api/v1/old-endpoint");

        MockHttpServletRequest bot = new MockHttpServletRequest("GET", "/.env");
        assertThat(RequestLoggingFilter.route(bot, "UNMAPPED_OTHER")).isEqualTo("/other");
    }

    @Test
    void 플랫폼과_Origin은_허용_목록으로_분류하고_원문_경로나_임의_값을_남기지_않는다() {
        assertThat(RequestLoggingFilter.clientPlatform(withHeader("X-Client-Platform", "iOS"))).isEqualTo("ios");
        assertThat(RequestLoggingFilter.clientPlatform(withHeader("X-Client-Platform", "web"))).isEqualTo("web");
        assertThat(RequestLoggingFilter.clientPlatform(withHeader("X-Client-Platform", "PRIVATE")))
                .isEqualTo("invalid");
        assertThat(RequestLoggingFilter.clientPlatform(new MockHttpServletRequest())).isNull();

        assertThat(RequestLoggingFilter.clientOrigin(withHeader("Origin", "https://www.yeolo.app")))
                .isEqualTo("www.yeolo.app");
        assertThat(RequestLoggingFilter.clientOrigin(
                withHeader("Referer", "https://www.yeolo.app/invite/SECRET_TOKEN?code=PRIVATE")))
                .isEqualTo("www.yeolo.app");
        assertThat(RequestLoggingFilter.clientOrigin(withHeader("Origin", "http://localhost:3000")))
                .isEqualTo("localhost");
        assertThat(RequestLoggingFilter.clientOrigin(withHeader("Origin", "https://yeolo-pr-12.vercel.app")))
                .isEqualTo("yeolo-pr-12.vercel.app");
        assertThat(RequestLoggingFilter.clientOrigin(withHeader("Origin", "https://PRIVATE.evil.example")))
                .isEqualTo("external");
        assertThat(RequestLoggingFilter.clientOrigin(withHeader("Origin", "javascript:alert(1)"))).isNull();
    }

    @Test
    void 예외_위치는_프레임워크가_아닌_앱_프레임을_우선_추출한다() {
        IllegalStateException error = new IllegalStateException("PRIVATE sql param");
        error.setStackTrace(new StackTraceElement[] {
                new StackTraceElement("org.springframework.web.DispatcherServlet", "doDispatch",
                        "DispatcherServlet.java", 1089),
                new StackTraceElement("com.soma.yeolo.global.exception.GlobalExceptionHandler", "handleUnexpected",
                        "GlobalExceptionHandler.java", 200),
                new StackTraceElement("com.soma.yeolo.course.service.CourseSaveService", "save",
                        "CourseSaveService.java", 88),
        });
        assertThat(RequestLoggingFilter.extractAppFrame(error)).isEqualTo("CourseSaveService.java:88");
    }

    @Test
    void detail은_허용_문자만_남기고_길이를_제한한다() {
        assertThat(RequestLoggingFilter.sanitizeDetail("Idempotency-Key")).isEqualTo("Idempotency-Key");
        assertThat(RequestLoggingFilter.sanitizeDetail("days[0].title\nFAKE")).isEqualTo("days0.titleFAKE");
        assertThat(RequestLoggingFilter.sanitizeDetail("x".repeat(80))).hasSize(48);
    }

    private static MockHttpServletRequest withVersion(String value) {
        return withHeader(RequestLoggingFilter.APP_VERSION_HEADER, value);
    }

    private static MockHttpServletRequest withHeader(String name, String value) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(name, value);
        return request;
    }
}
