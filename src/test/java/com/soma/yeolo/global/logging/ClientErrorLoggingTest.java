package com.soma.yeolo.global.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.soma.yeolo.auth.controller.AuthController;
import com.soma.yeolo.auth.dto.TokenRefreshResponse;
import com.soma.yeolo.auth.service.AuthService;
import com.soma.yeolo.global.config.SecurityConfig;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.exception.RateLimitExceededException;
import com.soma.yeolo.global.security.ActiveSessionChecker;
import com.soma.yeolo.global.security.JwtAuthenticationFilter;
import com.soma.yeolo.global.security.JwtTokenProvider;
import com.soma.yeolo.global.security.RestAuthenticationEntryPoint;
import com.soma.yeolo.global.security.SessionIdentity;
import io.jsonwebtoken.ExpiredJwtException;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** 수집기는 한 요청의 마지막 접근 로그만 센다. 인증 필터와 MVC 양쪽 거절·장애 경로를 검증한다. */
@WebMvcTest(AuthController.class)
@Import({
        SecurityConfig.class,
        JwtAuthenticationFilter.class,
        RestAuthenticationEntryPoint.class,
        ClientErrorLoggingTest.DiagnosticProbeController.class
})
class ClientErrorLoggingTest {
    @Autowired MockMvc mvc;
    @MockitoBean AuthService auth;
    @MockitoBean JwtTokenProvider tokens;
    @MockitoBean ActiveSessionChecker sessions;

    private final Logger logger = (Logger) LoggerFactory.getLogger(RequestLoggingFilter.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Level original = logger.getLevel();

    @RestController
    static class DiagnosticProbeController {
        @PostMapping("/api/probe/courses")
        String createCourse(@RequestHeader("Idempotency-Key") String key) {
            return key;
        }

        @GetMapping("/api/probe/courses/{courseId}")
        String getCourse(@PathVariable UUID courseId) {
            throw new BusinessException(ErrorCode.COURSE_NOT_FOUND);
        }

        @GetMapping("/api/probe/boom")
        String boom() {
            throw new IllegalStateException("PRIVATE internal sql detail");
        }

        @GetMapping("/api/probe/business-500")
        String business500() {
            throw new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR);
        }
    }

    @BeforeEach
    void capture() {
        logs.start();
        logger.setLevel(Level.INFO);
        logger.addAppender(logs);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(logs);
        logger.setLevel(original);
        logs.stop();
    }

    @ParameterizedTest
    @CsvSource({",MISSING_CLIENT_PLATFORM", "'   ',MISSING_CLIENT_PLATFORM", "PRIVATE,INVALID_CLIENT_PLATFORM"})
    void 로그인_플랫폼_누락과_오류를_구분하고_요청_값은_기록하지_않는다(String platform, String reason) throws Exception {
        var request = post("/api/auth/google?code=PRIVATE").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"code":"PRIVATE","redirectUri":"https://example.org/callback"}
                        """);
        if (platform != null) request.header("X-Client-Platform", platform);
        mvc.perform(request).andExpect(status().isBadRequest());
        String line = expectCompletion(400, reason);
        assertThat(line).contains(" route=/api/auth/google");
        if ("PRIVATE".equals(platform)) {
            assertThat(line).contains(" client=invalid");
        }
    }

    @Test
    void 본문_검증_실패는_플랫폼_누락으로_오인하지_않고_실패_필드명을_기록한다() throws Exception {
        mvc.perform(post("/api/auth/google")
                        .header("X-Client-Platform", "web")
                        .header("Origin", "https://www.yeolo.app")
                        .header("X-App-Version", "1.3.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
        String line = expectCompletion(400, "VALIDATION_FAILED");
        assertThat(line).contains(
                " detail=code",
                " route=/api/auth/google",
                " client=web",
                " origin=www.yeolo.app",
                " app=1.3.0");
    }

    @Test
    void 깨진_JSON은_원문을_남기지_않고_MALFORMED_JSON으로_기록한다() throws Exception {
        mvc.perform(post("/api/auth/google")
                        .header("X-Client-Platform", "web")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"PRIVATE\""))
                .andExpect(status().isBadRequest());
        String line = expectCompletion(400, "MALFORMED_JSON");
        assertThat(line).contains(" route=/api/auth/google", " client=web");
    }

    @Test
    void 필수_헤더_누락과_경로_타입_오류는_세부_식별자와_출처를_함께_기록한다() throws Exception {
        authenticate();
        mvc.perform(post("/api/probe/courses")
                        .header("Authorization", "Bearer OK")
                        .header("X-Client-Platform", "web")
                        .header("Origin", "https://www.yeolo.app")
                        .header("X-App-Version", "1.3.0"))
                .andExpect(status().isBadRequest());
        String missingHeaderLine = expectCompletion(400, "MISSING_HEADER");
        assertThat(missingHeaderLine).contains(
                " detail=Idempotency-Key",
                " route=/api/probe/courses",
                " client=web",
                " origin=www.yeolo.app",
                " app=1.3.0");

        mvc.perform(get("/api/probe/courses/not-a-uuid")
                        .header("Authorization", "Bearer OK")
                        .header("X-Client-Platform", "ios")
                        .header("X-App-Version", "1.3.0"))
                .andExpect(status().isBadRequest());
        String mismatchLine = expectCompletion(400, "TYPE_MISMATCH");
        assertThat(mismatchLine).contains(
                " detail=courseId",
                " route=/api/probe/courses/{courseId}",
                " client=ios",
                " app=1.3.0");
    }

    @Test
    void 도메인_404와_미매핑_API_및_외부_스캔_404를_구분한다() throws Exception {
        authenticate();
        UUID courseId = UUID.randomUUID();
        mvc.perform(get("/api/probe/courses/" + courseId)
                        .header("Authorization", "Bearer OK")
                        .header("X-Client-Platform", "ios")
                        .header("X-App-Version", "1.3.0"))
                .andExpect(status().isNotFound());
        String domain404 = expectCompletion(404, "COURSE_NOT_FOUND");
        assertThat(domain404).contains(
                " route=/api/probe/courses/{courseId}",
                " client=ios",
                " app=1.3.0");

        mvc.perform(get("/api/v1/old-endpoint")
                        .header("Authorization", "Bearer OK")
                        .header("X-Client-Platform", "android")
                        .header("X-App-Version", "1.3.0"))
                .andExpect(status().isNotFound());
        String unmappedApi = expectCompletion(404, "UNMAPPED_API");
        assertThat(unmappedApi).contains(
                " route=/api/v1/old-endpoint",
                " client=android",
                " app=1.3.0");

        mvc.perform(get("/.env").header("Authorization", "Bearer OK"))
                .andExpect(status().isNotFound());
        String unmappedOther = expectCompletion(404, "UNMAPPED_OTHER");
        assertThat(unmappedOther).contains(" route=/other");
    }

    @Test
    void 서버_5xx_완료_로그는_예외_클래스와_앱_발생_위치를_남기고_메시지_원문은_제외한다() throws Exception {
        authenticate();
        mvc.perform(get("/api/probe/boom")
                        .header("Authorization", "Bearer OK")
                        .header("X-Client-Platform", "web")
                        .header("Origin", "https://www.yeolo.app"))
                .andExpect(status().isInternalServerError());
        String unexpectedLine = expectServerError(500);
        assertThat(unexpectedLine).contains(
                " route=/api/probe/boom",
                " error=IllegalStateException",
                " at=ClientErrorLoggingTest.java:",
                " client=web",
                " origin=www.yeolo.app");

        mvc.perform(get("/api/probe/business-500")
                        .header("Authorization", "Bearer OK")
                        .header("X-Client-Platform", "ios")
                        .header("X-App-Version", "1.3.0"))
                .andExpect(status().isInternalServerError());
        String businessLine = expectServerError(500);
        assertThat(businessLine).contains(
                " route=/api/probe/business-500",
                " reason=AI_COURSE_GENERATION_ERROR",
                " error=BusinessException",
                " at=ClientErrorLoggingTest.java:",
                " client=ios",
                " app=1.3.0");
    }

    @Test
    void 인증_거절과_만료를_구분하고_다음_갱신_성공에는_사유를_붙이지_않는다() throws Exception {
        mvc.perform(get("/api/users/me/language")).andExpect(status().isUnauthorized());
        expectCompletion(401, "UNAUTHORIZED");

        when(tokens.parseAccessToken("PRIVATE")).thenThrow(new ExpiredJwtException(null, null, "expired"));
        mvc.perform(get("/api/users/me/language").header("Authorization", "Bearer PRIVATE"))
                .andExpect(status().isUnauthorized());
        expectCompletion(401, "ACCESS_TOKEN_EXPIRED");

        when(auth.refresh("PRIVATE")).thenReturn(new TokenRefreshResponse("PRIVATE", "PRIVATE"));
        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer PRIVATE")).andExpect(status().isOk());
        assertThat(logs.list.getLast().getFormattedMessage()).matches("<-- POST /api/auth/refresh 200 \\(\\d+ms\\)");
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {"SESSION_REVOKED", "ACCOUNT_WITHDRAWN"})
    void 보호_API의_세션_종료_사유를_기록한다(ErrorCode code) throws Exception {
        var session = new SessionIdentity(UUID.randomUUID(), UUID.randomUUID());
        when(tokens.parseAccessToken("PRIVATE")).thenReturn(session);
        when(sessions.inactiveReason(session)).thenReturn(code);
        mvc.perform(get("/api/users/me/language").header("Authorization", "Bearer PRIVATE"))
                .andExpect(status().isUnauthorized());
        expectCompletion(401, code.name());
    }

    @Test
    void 갱신_요청은_액세스_인증_실패가_아닌_실제_갱신_거절_사유를_기록한다() throws Exception {
        when(tokens.parseAccessToken("PRIVATE")).thenThrow(new ExpiredJwtException(null, null, "expired"));
        when(auth.refresh("PRIVATE")).thenThrow(new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN));
        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer PRIVATE"))
                .andExpect(status().isUnauthorized());
        expectCompletion(401, "INVALID_REFRESH_TOKEN");
    }

    @Test
    void 지원_종료와_요청_한도는_별도로_기록한다() throws Exception {
        mvc.perform(post("/api/auth/google").header("X-Client-Platform", "ios")).andExpect(status().is(426));
        String upgradeLine = expectCompletion(426, "APP_UPDATE_REQUIRED");
        assertThat(upgradeLine).contains(" route=/api/auth/google", " client=ios");

        when(auth.refresh("PRIVATE")).thenThrow(new RateLimitExceededException(ErrorCode.MYREALTRIP_RATE_LIMITED, 5L));
        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer PRIVATE"))
                .andExpect(status().isTooManyRequests());
        String rateLimitLine = expectCompletion(429, "RATE_LIMITED");
        assertThat(rateLimitLine).contains(" detail=MYREALTRIP_RATE_LIMITED", " route=/api/auth/refresh");
    }

    private void authenticate() {
        var session = new SessionIdentity(UUID.randomUUID(), UUID.randomUUID());
        when(tokens.parseAccessToken("OK")).thenReturn(session);
        when(sessions.isActive(session)).thenReturn(true);
    }

    private String expectCompletion(int status, String reason) {
        String completion = logs.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .peek(line -> assertThat(line).doesNotContain("PRIVATE"))
                .filter(line -> line.startsWith("<-- "))
                .reduce((first, second) -> {
                    throw new AssertionError("Expected single completion log");
                })
                .orElseThrow();
        assertThat(completion).matches(".* " + status + " \\(\\d+ms\\) reason=" + reason + "( .*|$)");
        logs.list.clear();
        return completion;
    }

    private String expectServerError(int status) {
        String completion = logs.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .peek(line -> assertThat(line).doesNotContain("PRIVATE"))
                .filter(line -> line.startsWith("<-- "))
                .reduce((first, second) -> {
                    throw new AssertionError("Expected single completion log");
                })
                .orElseThrow();
        assertThat(completion).matches(".* " + status + " \\(\\d+ms\\)( .*|$)");
        logs.list.clear();
        return completion;
    }
}
