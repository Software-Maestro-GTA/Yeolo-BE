package com.soma.yeolo.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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
import com.soma.yeolo.preference.domain.Mbti;
import com.soma.yeolo.preference.service.UserMbtiReader;
import com.soma.yeolo.tasteprofile.service.port.TasteProfileRepository;
import com.soma.yeolo.user.domain.Provider;
import com.soma.yeolo.user.entity.User;
import com.soma.yeolo.user.service.OAuthUserInfo;
import com.soma.yeolo.user.service.UserService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private GoogleOAuthClient googleOAuthClient;
    @Mock
    private AppleOAuthClient appleOAuthClient;
    @Mock
    private UserService userService;
    @Mock
    private JwtTokenProvider jwtTokenProvider;
    @Mock
    private RefreshTokenService refreshTokenService;
    @Mock
    private UserMbtiReader userMbtiReader;
    @Mock
    private TasteProfileRepository tasteProfileRepository;
    @Mock
    private RecentCourseReader recentCourseReader;

    @InjectMocks
    private AuthService authService;

    /** 구글 인증 성공 흐름을 스텁한다. onboarding 신호(MBTI/취향 프로필 보유 여부)는 인자로 제어한다. */
    private User stubGoogleLoginSuccess(UUID userId, boolean hasMbti, boolean hasTasteProfile) {
        User user = User.createOAuthUser(Provider.GOOGLE, "sub-1", "u@gmail.com", "홍길동", "http://img");
        ReflectionTestUtils.setField(user, "id", userId);

        when(googleOAuthClient.authenticate("auth-code", "http://localhost/callback", ClientPlatform.WEB))
                .thenReturn(new GoogleUserInfo("sub-1", "u@gmail.com", "홍길동", "http://img", true));
        when(userService.upsertOnOAuthLogin(any(OAuthUserInfo.class))).thenReturn(user);
        when(refreshTokenService.issue(userId, ClientPlatform.WEB))
                .thenReturn(new TokenRefreshResponse("access-token", "refresh-token"));
        when(userMbtiReader.findMbti(userId))
                .thenReturn(hasMbti ? Optional.of(Mbti.ENFP) : Optional.empty());
        // 취향 프로필 조회는 MBTI가 없을 때만 도달한다(doOnboarding의 && 단락 평가).
        if (!hasMbti) {
            when(tasteProfileRepository.existsByUserId(userId)).thenReturn(hasTasteProfile);
        }
        lenient().when(recentCourseReader.findRecentCourseId(userId)).thenReturn(Optional.empty());
        return user;
    }

    private GoogleLoginResponse login() {
        return authService.loginWithGoogle(new GoogleLoginRequest("auth-code", "http://localhost/callback"), ClientPlatform.WEB);
    }

    /** 앱이 로그인 직후 열어 줄 코스 (API-AUTH-1 명세 개정). */
    @Test
    void 최근_코스가_있으면_recentCourseId로_내려준다() {
        UUID userId = UUID.randomUUID();
        UUID recentCourseId = UUID.randomUUID();
        stubGoogleLoginSuccess(userId, true, false);
        when(recentCourseReader.findRecentCourseId(userId)).thenReturn(Optional.of(recentCourseId));

        assertThat(login().recentCourseId()).isEqualTo(recentCourseId.toString());
    }

    @Test
    void 코스가_하나도_없으면_recentCourseId는_null이다() {
        UUID userId = UUID.randomUUID();
        stubGoogleLoginSuccess(userId, true, false);

        assertThat(login().recentCourseId()).isNull();
    }

    @Test
    void 구글_로그인은_사용자를_upsert하고_토큰을_발급한다() {
        UUID userId = UUID.randomUUID();
        stubGoogleLoginSuccess(userId, false, false);

        GoogleLoginResponse response = login();

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.refreshToken()).isEqualTo("refresh-token");
        assertThat(response.user().userId()).isEqualTo(userId.toString());
        assertThat(response.user().provider()).isEqualTo("google");
        assertThat(response.user().email()).isEqualTo("u@gmail.com");
        assertThat(response.user().displayName()).isEqualTo("홍길동");
        assertThat(response.user().profileImageUrl()).isEqualTo("http://img");
        assertThat(response.user().status()).isEqualTo("active");
        assertThat(response.user().lastLoginAt()).isNotNull();

        verify(refreshTokenService).issue(userId, ClientPlatform.WEB);
    }

    @Test
    void MBTI도_취향프로필도_없으면_doOnboarding은_true다() {
        UUID userId = UUID.randomUUID();
        stubGoogleLoginSuccess(userId, false, false);

        assertThat(login().doOnboarding()).isTrue();
    }

    @Test
    void MBTI만_입력했으면_doOnboarding은_false다() {
        // REQ-2의 MBTI 경로로 온보딩을 마친 사용자. MBTI는 taste_profiles가 아니라
        // user_preferences에 저장되므로, 취향 프로필만 보면 이 사용자가 영원히 온보딩으로 되돌아간다.
        // 코스 보유 여부는 판정에 쓰지 않으므로, 코스를 한 번도 만들지 않았어도 false다.
        UUID userId = UUID.randomUUID();
        stubGoogleLoginSuccess(userId, true, false);

        assertThat(login().doOnboarding()).isFalse();
    }

    @Test
    void 취향프로필만_있으면_doOnboarding은_false다() {
        // REQ-2의 Skip → 사진 기반 취향 분석 경로로 온보딩을 마친 사용자.
        UUID userId = UUID.randomUUID();
        stubGoogleLoginSuccess(userId, false, true);

        assertThat(login().doOnboarding()).isFalse();
    }

    @Test
    void MBTI와_취향프로필을_모두_보유하면_doOnboarding은_false다() {
        UUID userId = UUID.randomUUID();
        stubGoogleLoginSuccess(userId, true, true);

        assertThat(login().doOnboarding()).isFalse();
    }

    @Test
    void 이메일_미검증이면_인증실패_401로_처리하고_사용자를_생성하지_않는다() {
        when(googleOAuthClient.authenticate("auth-code", "http://localhost/callback", ClientPlatform.WEB))
                .thenReturn(new GoogleUserInfo("sub-1", "u@gmail.com", "홍길동", "http://img", false));

        assertThatThrownBy(this::login)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.GOOGLE_AUTH_FAILED);

        verifyNoInteractions(userService, jwtTokenProvider, refreshTokenService,
                userMbtiReader, tasteProfileRepository);
    }

    /** 애플 인증 성공 흐름을 스텁한다. emailVerified 신호는 인자로 제어한다. */
    private User stubAppleLoginSuccess(UUID userId, String email, Boolean emailVerified) {
        User user = User.createOAuthUser(Provider.APPLE, "apple-sub", email, null, null);
        ReflectionTestUtils.setField(user, "id", userId);

        when(appleOAuthClient.authenticate("apple-code", "http://localhost/callback", "id-token", ClientPlatform.IOS))
                .thenReturn(new AppleUserInfo("apple-sub", email, emailVerified));
        when(userService.upsertOnOAuthLogin(any(OAuthUserInfo.class))).thenReturn(user);
        when(refreshTokenService.issue(userId, ClientPlatform.IOS))
                .thenReturn(new TokenRefreshResponse("access-token", "refresh-token"));
        when(userMbtiReader.findMbti(userId)).thenReturn(Optional.empty());
        when(tasteProfileRepository.existsByUserId(userId)).thenReturn(false);
        lenient().when(recentCourseReader.findRecentCourseId(userId)).thenReturn(Optional.empty());
        return user;
    }

    private AppleLoginResponse appleLogin() {
        return authService.loginWithApple(
                new AppleLoginRequest("apple-code", "http://localhost/callback", "id-token"), ClientPlatform.IOS);
    }

    @Test
    void 애플_로그인은_사용자를_upsert하고_토큰을_발급한다() {
        UUID userId = UUID.randomUUID();
        stubAppleLoginSuccess(userId, "u@privaterelay.appleid.com", true);

        AppleLoginResponse response = appleLogin();

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.refreshToken()).isEqualTo("refresh-token");
        assertThat(response.user().userId()).isEqualTo(userId.toString());
        assertThat(response.user().provider()).isEqualTo("apple");
        assertThat(response.user().email()).isEqualTo("u@privaterelay.appleid.com");
        // Apple은 id_token에 이름/프로필 이미지를 제공하지 않는다.
        assertThat(response.user().displayName()).isNull();
        assertThat(response.user().profileImageUrl()).isNull();
        assertThat(response.user().status()).isEqualTo("active");
        assertThat(response.doOnboarding()).isTrue();

        verify(refreshTokenService).issue(userId, ClientPlatform.IOS);
    }

    @Test
    void 애플_email_verified가_미제공이면_인증을_통과시킨다() {
        // Apple 재로그인 시 email/email_verified가 생략될 수 있다. sub 검증만 통과하면 로그인 성공.
        UUID userId = UUID.randomUUID();
        stubAppleLoginSuccess(userId, null, null);

        assertThat(appleLogin().user().provider()).isEqualTo("apple");
    }

    @Test
    void 애플_email_verified가_false면_인증실패_401로_처리하고_사용자를_생성하지_않는다() {
        when(appleOAuthClient.authenticate("apple-code", "http://localhost/callback", "id-token", ClientPlatform.IOS))
                .thenReturn(new AppleUserInfo("apple-sub", "u@privaterelay.appleid.com", false));

        assertThatThrownBy(this::appleLogin)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.APPLE_AUTH_FAILED);

        verifyNoInteractions(userService, jwtTokenProvider, refreshTokenService,
                userMbtiReader, tasteProfileRepository);
    }

    @Test
    void 로그아웃과_전체_로그아웃은_서로_다른_범위에_적용된다() {
        var session = new SessionIdentity(UUID.randomUUID(), UUID.randomUUID());
        authService.logout(session);
        verify(refreshTokenService).logout(session);
        authService.logoutAll(session);
        verify(refreshTokenService).logoutAll(session);
    }

    @Test
    void 재발급은_검증한_세션에_대해서만_토큰을_회전한다() {
        var session = new SessionIdentity(UUID.randomUUID(), UUID.randomUUID());
        when(jwtTokenProvider.parseRefreshToken("old-refresh")).thenReturn(session);
        when(refreshTokenService.rotate(session, "old-refresh"))
                .thenReturn(new TokenRefreshResponse("new-access", "new-refresh"));

        TokenRefreshResponse response = authService.refresh("old-refresh");

        assertThat(response.accessToken()).isEqualTo("new-access");
        assertThat(response.refreshToken()).isEqualTo("new-refresh");
    }

    @Test
    void 재발급_토큰이_없으면_401로_처리하고_토큰을_발급하지_않는다() {
        assertThatThrownBy(() -> authService.refresh(null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN);

        verifyNoInteractions(jwtTokenProvider, refreshTokenService);
    }

    @Test
    void 서명이_깨진_재발급_토큰은_401로_처리한다() {
        when(jwtTokenProvider.parseRefreshToken("broken"))
                .thenThrow(new IllegalArgumentException("bad token"));

        assertThatThrownBy(() -> authService.refresh("broken"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN);

        verifyNoInteractions(refreshTokenService);
    }
}
