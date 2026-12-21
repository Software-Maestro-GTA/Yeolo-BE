package com.soma.yeolo.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.soma.yeolo.auth.ClientPlatform;
import com.soma.yeolo.auth.dto.TokenRefreshResponse;
import com.soma.yeolo.auth.entity.RefreshToken;
import com.soma.yeolo.auth.repository.RefreshTokenRepository;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.security.JwtTokenProvider;
import com.soma.yeolo.global.security.SessionIdentity;
import com.soma.yeolo.global.security.TokenHasher;
import com.soma.yeolo.user.entity.User;
import com.soma.yeolo.user.repository.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    @Mock RefreshTokenRepository sessions;
    @Mock UserRepository users;
    @Mock JwtTokenProvider tokens;
    @InjectMocks RefreshTokenService service;

    private final SessionIdentity session = new SessionIdentity(UUID.randomUUID(), UUID.randomUUID());

    private RefreshToken stored(String rawToken, Instant expiresAt) {
        var row = new RefreshToken(session, ClientPlatform.IOS, TokenHasher.sha256Hex(rawToken), expiresAt);
        when(sessions.lockActive(eq(session.sessionId()), eq(session.userId()), any())).thenReturn(Optional.of(row));
        return row;
    }

    @Test
    void 잠근_세션의_해시와_만료시각을_함께_교체한다() {
        var row = stored("old", Instant.now().plusSeconds(60));
        var expiresAt = Instant.now().plusSeconds(1209600);
        when(tokens.createRefreshToken(session)).thenReturn(new JwtTokenProvider.GeneratedToken("new", expiresAt));
        when(tokens.createAccessToken(session)).thenReturn("access");

        assertThat(service.rotate(session, "old")).isEqualTo(new TokenRefreshResponse("access", "new"));
        assertThat(row.getTokenHash()).isEqualTo(TokenHasher.sha256Hex("new"));
        assertThat(row.getExpiresAt()).isEqualTo(expiresAt);
        assertThat(row.getId()).isEqualTo(session.sessionId());
    }

    @Test
    void 회전으로_교체된_옛_토큰은_거절한다() {
        stored("new", Instant.now().plusSeconds(600));
        assertRejected();
    }

    @Test
    void 잠금을_기다리는_동안_만료된_세션은_거절한다() {
        stored("old", Instant.now().minusSeconds(1));
        assertRejected();
    }

    @Test
    void 계정도_찾을_수_없으면_탈퇴로_추측하지_않는다() {
        assertRejected();
    }

    @Test
    void 전체_로그아웃이_계정_잠금을_얻기_전에_탈퇴했다면_거절한다() {
        User withdrawn = org.mockito.Mockito.mock(User.class);
        when(withdrawn.isWithdrawn()).thenReturn(true);
        when(users.findForUpdateById(session.userId())).thenReturn(Optional.of(withdrawn));
        assertThatThrownBy(() -> service.logoutAll(session))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.ACCOUNT_WITHDRAWN);
        verify(users).findForUpdateById(session.userId());
        verifyNoInteractions(sessions);
    }

    private void assertRejected() {
        assertThatThrownBy(() -> service.rotate(session, "old"))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN);
        verifyNoInteractions(tokens);
    }
}
