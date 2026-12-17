package com.soma.yeolo.auth.client;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Apple Sign In 설정. team-id/key-id/private-key(.p8)는 커밋 금지 — 환경변수/로컬 설정으로 주입한다.
 *
 * <ul>
 *   <li>{@code clientId}  — 네이티브 App ID.</li>
 *   <li>{@code servicesId} — 웹용 Services ID. App ID와 별도로 설정한다.</li>
 *   <li>{@code teamId}    — Apple Developer Team ID. client_secret의 {@code iss}.</li>
 *   <li>{@code keyId}     — .p8 개인키의 Key ID. client_secret JWT 헤더의 {@code kid}.</li>
 *   <li>{@code privateKey}— .p8 개인키(PKCS#8, PEM 본문). ES256 client_secret 서명에 사용.</li>
 *   <li>{@code tokenUri}  — 인가 코드 → 토큰 교환 엔드포인트.</li>
 *   <li>{@code jwksUri}   — id_token 서명 검증용 Apple 공개키(JWKS) 엔드포인트.</li>
 *   <li>{@code issuer}    — id_token의 {@code iss} 기대값(https://appleid.apple.com).</li>
 * </ul>
 */
@ConfigurationProperties(prefix = "apple.oauth")
public record AppleOAuthProperties(
        String clientId,
        String servicesId,
        @DefaultValue OAuthRedirectUris redirectUris,
        String teamId,
        String keyId,
        String privateKey,
        String tokenUri,
        String jwksUri,
        String issuer
) {
}
