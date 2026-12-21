package com.soma.yeolo.auth.client;

import com.soma.yeolo.auth.ClientPlatform;
import com.soma.yeolo.auth.client.dto.GoogleTokenResponse;
import com.soma.yeolo.auth.client.dto.GoogleUserInfo;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.user.domain.Provider;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Google OAuth 호출 어댑터. 인가 코드로 토큰을 교환하고 사용자 프로필을 조회한다. (API-AUTH-1)
 * 토큰이 거부되는 인증 실패(401/403)는 {@code GOOGLE_AUTH_FAILED}(401), 그 외 4xx(잘못된 인가 코드)는
 * {@code INVALID_GOOGLE_CODE}(400), 통신/서버 오류는 {@code GOOGLE_AUTH_SERVER_ERROR}(500)로 매핑한다.
 */
@Slf4j
@Component
public class GoogleOAuthClient {

    private final RestClient restClient;
    private final GoogleOAuthProperties properties;

    public GoogleOAuthClient(RestClient restClient, GoogleOAuthProperties properties) {
        this.restClient = restClient;
        this.properties = properties;
    }

    /** 인가 코드 → Google 토큰 교환 → 사용자 프로필 조회. */
    public GoogleUserInfo authenticate(String code, String redirectUri, ClientPlatform platform) {
        properties.redirectUris().requireAllowed(Provider.GOOGLE, platform, redirectUri);
        GoogleTokenResponse token = exchangeCode(code, redirectUri);
        return fetchUserInfo(token.accessToken());
    }

    private GoogleTokenResponse exchangeCode(String code, String redirectUri) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("code", code);
        form.add("client_id", properties.clientId());
        form.add("client_secret", properties.clientSecret());
        form.add("redirect_uri", redirectUri);
        form.add("grant_type", "authorization_code");

        try {
            GoogleTokenResponse response = restClient.post()
                    .uri(properties.tokenUri())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(GoogleTokenResponse.class);
            if (response == null || !StringUtils.hasText(response.accessToken())) {
                throw new BusinessException(ErrorCode.GOOGLE_AUTH_SERVER_ERROR);
            }
            return response;
        } catch (RestClientResponseException e) {
            throw toBusinessException("token exchange", e);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Google token exchange failed (connectivity): {}", e.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.GOOGLE_AUTH_SERVER_ERROR);
        }
    }

    private GoogleUserInfo fetchUserInfo(String accessToken) {
        try {
            GoogleUserInfo userInfo = restClient.get()
                    .uri(properties.userinfoUri())
                    .header("Authorization", "Bearer " + accessToken)
                    .retrieve()
                    .body(GoogleUserInfo.class);
            if (userInfo == null || !StringUtils.hasText(userInfo.sub())) {
                throw new BusinessException(ErrorCode.GOOGLE_AUTH_SERVER_ERROR);
            }
            return userInfo;
        } catch (RestClientResponseException e) {
            throw toBusinessException("userinfo", e);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("Google userinfo fetch failed (connectivity): {}", e.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.GOOGLE_AUTH_SERVER_ERROR);
        }
    }

    private BusinessException toBusinessException(String phase, RestClientResponseException e) {
        if (e.getStatusCode().is4xxClientError()) {
            // 401/403은 토큰/자격증명 거부 = 인증 실패(401), 그 외 4xx는 잘못된 인가 코드(400).
            if (e.getStatusCode().value() == 401 || e.getStatusCode().value() == 403) {
                log.warn("Google {} auth failed: {}", phase, e.getStatusCode());
                return new BusinessException(ErrorCode.GOOGLE_AUTH_FAILED);
            }
            log.warn("Google {} rejected request: {}", phase, e.getStatusCode());
            return new BusinessException(ErrorCode.INVALID_GOOGLE_CODE);
        }
        log.error("Google {} server error: {}", phase, e.getStatusCode());
        return new BusinessException(ErrorCode.GOOGLE_AUTH_SERVER_ERROR);
    }
}
