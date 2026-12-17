package com.soma.yeolo.auth.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.soma.yeolo.auth.ClientPlatform;
import com.soma.yeolo.auth.dto.AppleLoginResponse;
import com.soma.yeolo.auth.dto.GoogleLoginResponse;
import com.soma.yeolo.auth.dto.GoogleLoginResponse.UserSummary;
import com.soma.yeolo.auth.dto.TokenRefreshResponse;
import com.soma.yeolo.auth.service.AuthService;
import com.soma.yeolo.global.config.SecurityConfig;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.security.ActiveSessionChecker;
import com.soma.yeolo.global.security.JwtAuthenticationFilter;
import com.soma.yeolo.global.security.JwtTokenProvider;
import com.soma.yeolo.global.security.RestAuthenticationEntryPoint;
import com.soma.yeolo.global.security.SessionIdentity;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AuthController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, RestAuthenticationEntryPoint.class})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private ActiveSessionChecker sessions;

    @Test
    void 구글_로그인_성공시_200과_명세_봉투로_응답한다() throws Exception {
        GoogleLoginResponse response = new GoogleLoginResponse(
                new UserSummary("550e8400-e29b-41d4-a716-446655440000", "google", "u@gmail.com",
                        "홍길동", "http://img", "active", "2026-07-16T00:00:00Z"),
                true, "6f1b8c62-0f6e-4a2e-9d4a-1f0b2c3d4e5f", "access-token", "refresh-token");
        when(authService.loginWithGoogle(any(), eq(ClientPlatform.WEB))).thenReturn(response);

        mockMvc.perform(post("/api/auth/google").header("X-Client-Platform", "web")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"auth-code\",\"redirectUri\":\"http://localhost/callback\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.message").value("로그인 성공"))
                .andExpect(jsonPath("$.data.user.userId").value("550e8400-e29b-41d4-a716-446655440000"))
                .andExpect(jsonPath("$.data.user.provider").value("google"))
                .andExpect(jsonPath("$.data.user.displayName").value("홍길동"))
                .andExpect(jsonPath("$.data.user.profileImageUrl").value("http://img"))
                .andExpect(jsonPath("$.data.user.status").value("active"))
                .andExpect(jsonPath("$.data.user.lastLoginAt").value("2026-07-16T00:00:00Z"))
                .andExpect(jsonPath("$.data.doOnboarding").value(true))
                .andExpect(jsonPath("$.data.recentCourseId")
                        .value("6f1b8c62-0f6e-4a2e-9d4a-1f0b2c3d4e5f"))
                .andExpect(jsonPath("$.data.accessToken").value("access-token"))
                .andExpect(jsonPath("$.data.refreshToken").value("refresh-token"));
    }

    @Test
    void 인가코드_누락시_400과_명세_메시지로_응답한다() throws Exception {
        mockMvc.perform(post("/api/auth/google").header("X-Client-Platform", "web")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"redirectUri\":\"http://localhost/callback\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("유효하지 않은 Google OAuth 인가 코드입니다."))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void 애플_로그인_성공시_200과_명세_봉투로_응답한다() throws Exception {
        AppleLoginResponse response = new AppleLoginResponse(
                new AppleLoginResponse.UserSummary("550e8400-e29b-41d4-a716-446655440000", "apple",
                        "u@privaterelay.appleid.com", null, null, "active", "2026-07-16T00:00:00Z"),
                true, null, "access-token", "refresh-token");
        when(authService.loginWithApple(any(), eq(ClientPlatform.IOS))).thenReturn(response);

        mockMvc.perform(post("/api/auth/apple").header("X-Client-Platform", "ios").header("X-App-Version", "1.3.0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"auth-code\",\"redirectUri\":\"http://localhost/callback\","
                                + "\"idToken\":\"id-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.message").value("로그인 성공"))
                .andExpect(jsonPath("$.data.user.userId").value("550e8400-e29b-41d4-a716-446655440000"))
                .andExpect(jsonPath("$.data.user.provider").value("apple"))
                .andExpect(jsonPath("$.data.user.email").value("u@privaterelay.appleid.com"))
                .andExpect(jsonPath("$.data.user.displayName").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.user.profileImageUrl").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.user.status").value("active"))
                .andExpect(jsonPath("$.data.doOnboarding").value(true))
                // 코스가 하나도 없는 사용자는 null (명세: "string(UUID)|null")
                .andExpect(jsonPath("$.data.recentCourseId").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.accessToken").value("access-token"))
                .andExpect(jsonPath("$.data.refreshToken").value("refresh-token"));
    }

    @Test
    void 애플_로그인_바디에서_idToken은_생략할_수_있다() throws Exception {
        AppleLoginResponse response = new AppleLoginResponse(
                new AppleLoginResponse.UserSummary("550e8400-e29b-41d4-a716-446655440000", "apple",
                        null, null, null, "active", "2026-07-16T00:00:00Z"),
                true, null, "access-token", "refresh-token");
        when(authService.loginWithApple(any(), eq(ClientPlatform.WEB))).thenReturn(response);

        mockMvc.perform(post("/api/auth/apple").header("X-Client-Platform", "web")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"auth-code\",\"redirectUri\":\"http://localhost/callback\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.data.user.provider").value("apple"));
    }

    @Test
    void 애플_인가코드_누락시_400과_명세_메시지로_응답한다() throws Exception {
        mockMvc.perform(post("/api/auth/apple").header("X-Client-Platform", "web")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"redirectUri\":\"http://localhost/callback\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("유효하지 않은 Apple OAuth 인가 코드입니다."))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void 로그아웃_성공시_200과_명세_봉투로_응답한다() throws Exception {
        UUID userId = UUID.randomUUID();
        var session = new SessionIdentity(userId, UUID.randomUUID());
        when(jwtTokenProvider.parseAccessToken("valid-token")).thenReturn(session);
        when(sessions.isActive(session)).thenReturn(true);

        mockMvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer valid-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"refresh-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.message").value("로그아웃 성공"))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void 로그아웃_바디_없이도_200으로_응답한다() throws Exception {
        UUID userId = UUID.randomUUID();
        var session = new SessionIdentity(userId, UUID.randomUUID());
        when(jwtTokenProvider.parseAccessToken("valid-token")).thenReturn(session);
        when(sessions.isActive(session)).thenReturn(true);

        mockMvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.message").value("로그아웃 성공"));
        verify(authService).logout(session);
    }

    @Test
    void 미인증_로그아웃은_401과_명세_봉투로_응답한다() throws Exception {
        mockMvc.perform(post("/api/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("인증이 필요합니다."))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void 재발급_성공시_200과_명세_봉투로_응답한다() throws Exception {
        when(authService.refresh("refresh-token"))
                .thenReturn(new TokenRefreshResponse("new-access", "new-refresh"));

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"refresh-token\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.message").value("토큰 재발급 성공"))
                .andExpect(jsonPath("$.data.accessToken").value("new-access"))
                .andExpect(jsonPath("$.data.refreshToken").value("new-refresh"));
    }

    @Test
    void 재발급은_Authorization_헤더로_보낸_토큰도_받는다() throws Exception {
        when(authService.refresh("header-token"))
                .thenReturn(new TokenRefreshResponse("new-access", "new-refresh"));

        // 명세가 헤더·본문 양쪽에 Refresh Token을 적어 둬서 헤더만 보내는 FE도 동작해야 한다.
        mockMvc.perform(post("/api/auth/refresh")
                        .header("Authorization", "Bearer header-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").value("new-access"));
    }

    @Test
    void 재발급은_인증_없이_호출할_수_있다() throws Exception {
        // 만료된 Access Token 상태에서 부르는 자리이므로 SecurityConfig상 공개여야 한다 —
        // 401이 나면 재발급 자체가 불가능해진다.
        when(authService.refresh("refresh-token"))
                .thenReturn(new TokenRefreshResponse("new-access", "new-refresh"));

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"refresh-token\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void 무효한_재발급_토큰은_401과_명세_메시지로_응답한다() throws Exception {
        when(authService.refresh("bad-token"))
                .thenThrow(new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN));

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"bad-token\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Refresh Token이 유효하지 않거나 만료되었습니다."))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void 재발급_토큰이_아예_없으면_401로_응답한다() throws Exception {
        when(authService.refresh(null))
                .thenThrow(new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN));

        mockMvc.perform(post("/api/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void 로그인은_플랫폼_누락과_미지원_값을_거부한다() throws Exception {
        for (String path : new String[]{"/api/auth/google", "/api/auth/apple"}) {
            for (String platform : new String[]{null, "", "desktop", "iOS", "web,ios"}) {
                var request = post(path).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code":"code","redirectUri":"https://example.com/callback"}
                                """);
                if (platform != null) {
                    request.header("X-Client-Platform", platform);
                }
                mockMvc.perform(request)
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.status").value(400));
            }
        }
        verifyNoInteractions(authService);
    }

    @Test
    void 전체_기기_로그아웃도_인증이_필요하다() throws Exception {
        mockMvc.perform(post("/api/auth/logout-all"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("인증이 필요합니다."))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void 재발급은_헤더보다_본문을_우선한다() throws Exception {
        mockMvc.perform(post("/api/auth/refresh")
                        .header("Authorization", "Bearer stale")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"current\"}"))
                .andExpect(status().isOk());
        verify(authService).refresh("current");
    }
}
