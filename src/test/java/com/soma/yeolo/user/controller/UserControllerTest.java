package com.soma.yeolo.user.controller;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.soma.yeolo.global.config.SecurityConfig;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.security.ActiveSessionChecker;
import com.soma.yeolo.global.security.JwtAuthenticationFilter;
import com.soma.yeolo.global.security.JwtTokenProvider;
import com.soma.yeolo.global.security.RestAuthenticationEntryPoint;
import com.soma.yeolo.global.security.SessionIdentity;
import com.soma.yeolo.user.service.UserWithdrawalService;
import java.util.UUID;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(UserController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class, RestAuthenticationEntryPoint.class})
class UserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserWithdrawalService userWithdrawalService;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private ActiveSessionChecker sessions;

    @Test
    void 회원탈퇴_성공시_200과_명세_봉투로_응답한다() throws Exception {
        UUID userId = UUID.randomUUID();
        var session = new SessionIdentity(userId, UUID.randomUUID());
        when(jwtTokenProvider.parseAccessToken("valid-token")).thenReturn(session);
        when(sessions.isActive(session)).thenReturn(true);

        mockMvc.perform(delete("/api/users/me")
                        .header("Authorization", "Bearer valid-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"더 이상 사용하지 않아요\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.message").value("회원탈퇴 성공"))
                .andExpect(jsonPath("$.data").value(Matchers.nullValue()));

        verify(userWithdrawalService).withdraw(userId);
    }

    @Test
    void 회원탈퇴_바디_없이도_200으로_응답한다() throws Exception {
        UUID userId = UUID.randomUUID();
        var session = new SessionIdentity(userId, UUID.randomUUID());
        when(jwtTokenProvider.parseAccessToken("valid-token")).thenReturn(session);
        when(sessions.isActive(session)).thenReturn(true);

        mockMvc.perform(delete("/api/users/me")
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(200))
                .andExpect(jsonPath("$.message").value("회원탈퇴 성공"));
    }

    @Test
    void 미인증_회원탈퇴는_401과_명세_봉투로_응답한다() throws Exception {
        mockMvc.perform(delete("/api/users/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.data").value(Matchers.nullValue()));
    }

    /**
     * 탈퇴 후에도 Access Token은 수명(기본 1시간)만큼 서명·만료가 유효하다. 탈퇴 시 Refresh만
     * 지우면 그 창 동안 보호 API를 계속 쓸 수 있으므로, 인증 단계에서 계정 상태로 막아야 한다.
     */
    @Test
    void 탈퇴한_사용자의_남은_토큰은_401로_거부한다() throws Exception {
        UUID userId = UUID.randomUUID();
        var session = new SessionIdentity(userId, UUID.randomUUID());
        when(jwtTokenProvider.parseAccessToken("valid-token")).thenReturn(session);
        when(sessions.isActive(session)).thenReturn(false);
        when(sessions.inactiveReason(session)).thenReturn(ErrorCode.ACCOUNT_WITHDRAWN);

        mockMvc.perform(delete("/api/users/me")
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.data.code").value("ACCOUNT_WITHDRAWN"));

        verify(userWithdrawalService, never()).withdraw(userId);
    }

    @Test
    void 존재하지_않는_사용자_탈퇴는_404와_명세_메시지로_응답한다() throws Exception {
        UUID userId = UUID.randomUUID();
        var session = new SessionIdentity(userId, UUID.randomUUID());
        when(jwtTokenProvider.parseAccessToken("valid-token")).thenReturn(session);
        when(sessions.isActive(session)).thenReturn(true);
        doThrow(new BusinessException(ErrorCode.USER_NOT_FOUND))
                .when(userWithdrawalService).withdraw(userId);

        mockMvc.perform(delete("/api/users/me")
                        .header("Authorization", "Bearer valid-token"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("사용자를 찾을 수 없습니다."))
                .andExpect(jsonPath("$.data").value(Matchers.nullValue()));
    }
}
