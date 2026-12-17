package com.soma.yeolo.auth.service;

import com.soma.yeolo.auth.ClientPlatform;
import com.soma.yeolo.auth.client.AppleOAuthClient;
import com.soma.yeolo.auth.client.GoogleOAuthClient;
import com.soma.yeolo.auth.client.dto.AppleUserInfo;
import com.soma.yeolo.auth.client.dto.GoogleUserInfo;
import com.soma.yeolo.auth.dto.AppleLoginRequest;
import com.soma.yeolo.auth.dto.AppleLoginResponse;
import com.soma.yeolo.auth.dto.GoogleLoginRequest;
import com.soma.yeolo.auth.dto.GoogleLoginResponse;
import com.soma.yeolo.auth.dto.TokenRefreshResponse;
import com.soma.yeolo.course.service.RecentCourseReader;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.security.JwtTokenProvider;
import com.soma.yeolo.global.security.SessionIdentity;
import com.soma.yeolo.preference.service.UserMbtiReader;
import com.soma.yeolo.tasteprofile.service.port.TasteProfileRepository;
import com.soma.yeolo.user.domain.Provider;
import com.soma.yeolo.user.entity.User;
import com.soma.yeolo.user.service.OAuthUserInfo;
import com.soma.yeolo.user.service.UserService;
import io.jsonwebtoken.JwtException;
import java.sql.SQLException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * OAuth 로그인 오케스트레이션:
 * 인가 코드/토큰 → 제공자 인증 → 사용자 upsert → JWT 발급 → Refresh Token 저장.
 * (Google: API-AUTH-1, Apple: API-AUTH-2)
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final GoogleOAuthClient googleOAuthClient;
    private final AppleOAuthClient appleOAuthClient;
    private final UserService userService;
    private final JwtTokenProvider jwtTokenProvider;
    private final RefreshTokenService refreshTokenService;
    private final UserMbtiReader userMbtiReader;
    private final TasteProfileRepository tasteProfileRepository;
    private final RecentCourseReader recentCourseReader;

    public GoogleLoginResponse loginWithGoogle(GoogleLoginRequest request, ClientPlatform platform) {
        // 1. Google 인증 (외부 호출 — 트랜잭션 밖). 이메일 미검증은 인증 실패(401)로 본다.
        GoogleUserInfo google = googleOAuthClient.authenticate(request.code(), request.redirectUri(), platform);
        if (google.emailVerified() == null || !google.emailVerified()) {
            throw new BusinessException(ErrorCode.GOOGLE_AUTH_FAILED);
        }

        // 2. 사용자 생성/조회
        User user = resolveUser(new OAuthUserInfo(
                Provider.GOOGLE, google.sub(), google.email(), google.name(), google.picture()));

        // 3. JWT 발급 + Refresh Token 저장
        TokenRefreshResponse tokens = refreshTokenService.issue(user.getId(), platform);

        // 4. 응답 구성 (온보딩 유도 여부·최근 코스 포함)
        return GoogleLoginResponse.from(user, resolveDoOnboarding(user.getId()),
                recentCourseReader.findRecentCourseId(user.getId()).orElse(null),
                tokens.accessToken(), tokens.refreshToken());
    }

    public AppleLoginResponse loginWithApple(AppleLoginRequest request, ClientPlatform platform) {
        // 1. Apple 인증 (외부 호출 — 트랜잭션 밖). id_token 검증 후 사용자 식별 정보를 추출한다.
        //    email_verified가 명시적으로 false면 인증 실패(401)로 본다(미제공/true는 통과).
        AppleUserInfo apple = appleOAuthClient.authenticate(
                request.code(), request.redirectUri(), request.idToken(), platform);
        if (apple.emailVerified() != null && !apple.emailVerified()) {
            throw new BusinessException(ErrorCode.APPLE_AUTH_FAILED);
        }

        // 2. 사용자 생성/조회. Apple은 id_token에 이름/프로필 이미지를 제공하지 않아 null로 둔다
        //    (가입 직후 null → 앱이 프로필 등록 화면으로 유도, DOM-1). 재로그인 시 이 null은
        //    무시되므로 사용자가 채운 값을 지우지 않는다(User.updateOnLogin).
        User user = resolveUser(new OAuthUserInfo(
                Provider.APPLE, apple.sub(), apple.email(), null, null));

        // 3. JWT 발급 + Refresh Token 저장
        TokenRefreshResponse tokens = refreshTokenService.issue(user.getId(), platform);

        // 4. 응답 구성 (온보딩 유도 여부·최근 코스 포함)
        return AppleLoginResponse.from(user, resolveDoOnboarding(user.getId()),
                recentCourseReader.findRecentCourseId(user.getId()).orElse(null),
                tokens.accessToken(), tokens.refreshToken());
    }

    private User resolveUser(OAuthUserInfo info) {
        try {
            return userService.upsertOnOAuthLogin(info);
        } catch (DataIntegrityViolationException e) {
            // 최초 동시 로그인은 잠글 계정이 없어 (provider, provider_user_id) INSERT가 경합한다.
            // 앞선 요청이 커밋한 계정을 새 트랜잭션에서 한 번만 조회한다. 인가 코드는 재사용하지 않는다.
            if (e.getMostSpecificCause() instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                return userService.upsertOnOAuthLogin(info);
            }
            throw e;
        }
    }

    /**
     * 온보딩(Intro) 유도 여부. REQ-2의 두 진입 경로 — MBTI 입력, 또는 Skip 후 사진 기반 취향 분석 —
     * 중 <b>하나라도 마쳤으면</b> 온보딩을 끝낸 것으로 보고 false, 둘 다 없을 때만 true.
     * 두 신호 모두 DB에 남으므로 로그아웃 후 재로그인해도 판정이 유지된다.
     *
     * <p>MBTI를 함께 보는 것이 핵심이다. MBTI는 {@code user_preferences}에 저장되고
     * {@code taste_profiles}에는 사진 분석(API-PREF-3)만 행을 쓰므로, 취향 프로필 존재 여부만 보면
     * MBTI 경로로 온보딩을 마친 사용자가 영원히 온보딩으로 되돌아간다. {@code findMbti}는 행이 있어도
     * {@code mbti}가 null이면 empty를 주므로 "값을 실제로 입력했는가"를 정확히 판정한다.
     *
     * <p>코스 보유 여부는 보지 않는다. 코스 생성은 온보딩이 아니라 본 기능(FUN-8)이고, 애초에
     * {@code CourseCreationService}가 MBTI·취향 프로필이 둘 다 없으면 404로 끊으므로
     * "코스가 있다"는 위 두 신호 중 하나를 이미 함의하는 중복 조건이다.
     */
    private boolean resolveDoOnboarding(UUID userId) {
        return userMbtiReader.findMbti(userId).isEmpty()
                && !tasteProfileRepository.existsByUserId(userId);
    }

    /** API-AUTH-3. Refresh Token을 검증하고 해당 세션의 토큰을 교체한다. */
    public TokenRefreshResponse refresh(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        SessionIdentity session;
        try {
            session = jwtTokenProvider.parseRefreshToken(refreshToken);
        } catch (JwtException | IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        return refreshTokenService.rotate(session, refreshToken);
    }

    public void logout(SessionIdentity session) {
        refreshTokenService.logout(session);
    }

    public void logoutAll(SessionIdentity session) {
        refreshTokenService.logoutAll(session);
    }
}
