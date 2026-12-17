package com.soma.yeolo.auth.client;

import com.soma.yeolo.auth.ClientPlatform;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.user.domain.Provider;
import java.net.URI;
import java.util.Set;
import org.springframework.util.StringUtils;

/** 제공자별로 바인딩한다. 요청 문자열은 정규화하거나 접두어로 비교하지 않는다. */
public record OAuthRedirectUris(Set<String> ios, Set<String> android, Set<String> web) {

    void requireAllowed(Provider provider, ClientPlatform platform, String redirectUri) {
        Set<String> allowed = switch (platform) {
            case IOS -> ios;
            case ANDROID -> android;
            case WEB -> web;
        };
        if (!StringUtils.hasText(redirectUri) || allowed == null || !allowed.contains(redirectUri)
                || (platform == ClientPlatform.WEB && !isWebCallback(provider, redirectUri))) {
            throw new BusinessException(ErrorCode.INVALID_REDIRECT_URI);
        }
    }

    // 웹은 Next.js의 등록된 콜백만 허용한다. Google 로컬 개발에서만 HTTP를 허용한다.
    private static boolean isWebCallback(Provider provider, String redirectUri) {
        URI uri;
        try {
            uri = URI.create(redirectUri);
        } catch (IllegalArgumentException e) {
            return false;
        }
        boolean localGoogle = provider == Provider.GOOGLE && "http".equals(uri.getScheme())
                && ("localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost())
                || "[::1]".equals(uri.getHost()));
        return ("https".equals(uri.getScheme()) || localGoogle)
                && uri.getHost() != null && uri.getRawUserInfo() == null
                && uri.getRawQuery() == null && uri.getRawFragment() == null
                && ("/api/session/" + provider.getValue() + "/callback").equals(uri.getRawPath());
    }
}
