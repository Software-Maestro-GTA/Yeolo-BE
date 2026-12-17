package com.soma.yeolo.auth.service;

import com.soma.yeolo.auth.ClientPlatform;
import com.soma.yeolo.auth.dto.TokenRefreshResponse;
import com.soma.yeolo.auth.entity.RefreshToken;
import com.soma.yeolo.auth.repository.RefreshTokenRepository;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.security.ActiveSessionChecker;
import com.soma.yeolo.global.security.JwtTokenProvider;
import com.soma.yeolo.global.security.SessionIdentity;
import com.soma.yeolo.global.security.TokenHasher;
import com.soma.yeolo.user.entity.User;
import com.soma.yeolo.user.repository.UserRepository;
import com.soma.yeolo.user.service.port.RefreshTokenRevoker;
import java.time.Instant;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RefreshTokenService implements RefreshTokenRevoker, ActiveSessionChecker {

    private final RefreshTokenRepository sessions;
    private final UserRepository users;
    private final JwtTokenProvider tokens;

    @Transactional
    public TokenRefreshResponse issue(UUID userId, ClientPlatform platform) {
        if (!lockUser(userId).isActive()) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        var session = new SessionIdentity(userId, UUID.randomUUID());
        var refresh = tokens.createRefreshToken(session);
        sessions.save(new RefreshToken(session, platform, TokenHasher.sha256Hex(refresh.token()), refresh.expiresAt()));
        return new TokenRefreshResponse(tokens.createAccessToken(session), refresh.token());
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isActive(SessionIdentity session) {
        return sessions.isActive(session.sessionId(), session.userId(), Instant.now());
    }

    @Override
    @Transactional(readOnly = true)
    public ErrorCode inactiveReason(SessionIdentity session) {
        var user = users.findById(session.userId()).orElse(null);
        if (user == null) return ErrorCode.UNAUTHORIZED;
        if (user.isWithdrawn()) return ErrorCode.ACCOUNT_WITHDRAWN;
        if (!user.isActive()) return ErrorCode.UNAUTHORIZED;

        // 소유자가 다른 경우에는 세션이 폐기됐다고 추측하지 않는다.
        var stored = sessions.findById(session.sessionId());
        if (stored.isEmpty()) return ErrorCode.SESSION_REVOKED;
        var row = stored.get();
        return row.getUserId().equals(session.userId()) && !row.getExpiresAt().isAfter(Instant.now())
                ? ErrorCode.SESSION_REVOKED : ErrorCode.UNAUTHORIZED;
    }

    /** 검증부터 교체까지 행 잠금을 유지한다. 갱신 경로에서는 절대로 세션을 새로 만들지 않는다. */
    @Transactional
    public TokenRefreshResponse rotate(SessionIdentity session, String rawToken) {
        RefreshToken stored = sessions.lockActive(session.sessionId(), session.userId(), Instant.now())
                .orElseThrow(() -> {
                    ErrorCode reason = inactiveReason(session);
                    return new BusinessException(reason == ErrorCode.UNAUTHORIZED ? ErrorCode.INVALID_REFRESH_TOKEN : reason);
                });
        if (!stored.getExpiresAt().isAfter(Instant.now())
                || !stored.getTokenHash().equals(TokenHasher.sha256Hex(rawToken))) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        var refresh = tokens.createRefreshToken(session);
        stored.rotate(TokenHasher.sha256Hex(refresh.token()), refresh.expiresAt());
        return new TokenRefreshResponse(tokens.createAccessToken(session), refresh.token());
    }

    @Transactional
    public void logout(SessionIdentity session) {
        if (sessions.deleteSession(session.sessionId(), session.userId()) != 1) {
            throw new BusinessException(inactiveReason(session));
        }
    }

    @Transactional
    public void logoutAll(SessionIdentity session) {
        if (lockUser(session.userId()).isWithdrawn()) {
            throw new BusinessException(ErrorCode.ACCOUNT_WITHDRAWN);
        }
        if (!isActive(session)) {
            throw new BusinessException(inactiveReason(session));
        }
        sessions.deleteAllForUser(session.userId());
    }

    // 로그인과 전체 로그아웃, 회원탈퇴는 사용자 행부터 잠가 세션 생성과 전체 삭제 순서를 정한다.
    private User lockUser(UUID userId) {
        return users.findForUpdateById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    /** 회원탈퇴 트랜잭션에 참여한다. 호출 측에서 사용자 행을 이미 잠근 상태다. */
    @Override
    @Transactional
    public void revoke(UUID userId) {
        sessions.deleteAllForUser(userId);
    }

    @Scheduled(cron = "0 0 3 * * *", zone = "Asia/Seoul")
    @Transactional
    public void cleanExpired() {
        sessions.deleteExpired(Instant.now());
    }
}
