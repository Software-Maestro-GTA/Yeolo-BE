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

/** 수집기는 한 요청의 마지막 접근 로그만 센다. 인증 필터와 MVC 양쪽 거절 경로를 검증한다. */
@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, RestAuthenticationEntryPoint.class})
class ClientErrorLoggingTest {
    @Autowired MockMvc mvc;
    @MockitoBean AuthService auth;
    @MockitoBean JwtTokenProvider tokens;
    @MockitoBean ActiveSessionChecker sessions;

    private final Logger logger = (Logger) LoggerFactory.getLogger(RequestLoggingFilter.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final Level original = logger.getLevel();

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
        expectReason(400, reason);
    }

    @Test
    void 본문_검증_실패는_플랫폼_누락으로_오인하지_않는다() throws Exception {
        mvc.perform(post("/api/auth/google").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        expectReason(400, "INVALID_REQUEST");
    }

    @Test
    void 인증_거절과_만료를_구분하고_다음_갱신_성공에는_사유를_붙이지_않는다() throws Exception {
        mvc.perform(get("/api/users/me/language")).andExpect(status().isUnauthorized());
        expectReason(401, "UNAUTHORIZED");

        when(tokens.parseAccessToken("PRIVATE")).thenThrow(new ExpiredJwtException(null, null, "expired"));
        mvc.perform(get("/api/users/me/language").header("Authorization", "Bearer PRIVATE"))
                .andExpect(status().isUnauthorized());
        expectReason(401, "ACCESS_TOKEN_EXPIRED");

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
        expectReason(401, code.name());
    }

    @Test
    void 갱신_요청은_액세스_인증_실패가_아닌_실제_갱신_거절_사유를_기록한다() throws Exception {
        when(tokens.parseAccessToken("PRIVATE")).thenThrow(new ExpiredJwtException(null, null, "expired"));
        when(auth.refresh("PRIVATE")).thenThrow(new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN));
        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer PRIVATE"))
                .andExpect(status().isUnauthorized());
        expectReason(401, "INVALID_REFRESH_TOKEN");
    }

    @Test
    void 지원_종료와_요청_한도는_별도로_기록한다() throws Exception {
        mvc.perform(post("/api/auth/google").header("X-Client-Platform", "ios")).andExpect(status().is(426));
        expectReason(426, "APP_UPDATE_REQUIRED");
        when(auth.refresh("PRIVATE")).thenThrow(new RateLimitExceededException(ErrorCode.MYREALTRIP_RATE_LIMITED, 5L));
        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer PRIVATE"))
                .andExpect(status().isTooManyRequests());
        expectReason(429, "RATE_LIMITED");
    }

    private void expectReason(int status, String reason) {
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
                .allSatisfy(line -> assertThat(line).doesNotContain("PRIVATE"))
                .filteredOn(line -> line.startsWith("<-- ")).singleElement()
                .satisfies(line -> assertThat(line).endsWith(" reason=" + reason).contains(" " + status + " ("));
        logs.list.clear();
    }
}
