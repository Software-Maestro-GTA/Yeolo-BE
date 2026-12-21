package com.soma.yeolo.global.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

/**
 * Access/Refresh JWT 발급·검증. HMAC 서명. (docs/architecture.md 3)
 */
@Component
public class JwtTokenProvider {

    private static final String CLAIM_TYPE = "type";
    private static final String TYPE_ACCESS = "access";
    private static final String TYPE_REFRESH = "refresh";

    private final SecretKey key;
    private final long accessTokenValidityMs;
    private final long refreshTokenValidityMs;

    public JwtTokenProvider(JwtProperties properties) {
        this.key = Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8));
        this.accessTokenValidityMs = properties.accessTokenValidityMs();
        this.refreshTokenValidityMs = properties.refreshTokenValidityMs();
    }

    public String createAccessToken(SessionIdentity session) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(session.userId().toString())
                .claim("sid", session.sessionId().toString())
                .id(UUID.randomUUID().toString())
                .claim(CLAIM_TYPE, TYPE_ACCESS)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(accessTokenValidityMs)))
                .signWith(key)
                .compact();
    }

    public GeneratedToken createRefreshToken(SessionIdentity session) {
        Instant now = Instant.now();
        Instant expiresAt = now.plusMillis(refreshTokenValidityMs);
        String token = Jwts.builder()
                .subject(session.userId().toString())
                .claim("sid", session.sessionId().toString())
                .id(UUID.randomUUID().toString())
                .claim(CLAIM_TYPE, TYPE_REFRESH)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key)
                .compact();
        return new GeneratedToken(token, expiresAt);
    }

    public SessionIdentity parseAccessToken(String token) {
        return parse(token, TYPE_ACCESS);
    }

    public SessionIdentity parseRefreshToken(String token) {
        return parse(token, TYPE_REFRESH);
    }

    /** 같은 키로 서명하는 두 토큰의 용도를 구분하고, 전환 전 sid 없는 토큰도 거절한다. */
    private SessionIdentity parse(String token, String expectedType) {
        Claims claims;
        try {
            claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
        } catch (ExpiredJwtException expired) {
            // 서명 검증 후 만료된 JWT라도 용도와 세션 식별자를 확인해야 만료 사유를 공개할 수 있다.
            identity(expired.getClaims(), expectedType);
            throw expired;
        }
        return identity(claims, expectedType);
    }

    private SessionIdentity identity(Claims claims, String expectedType) {
        if (!expectedType.equals(claims.get(CLAIM_TYPE, String.class))
                || claims.getExpiration() == null || claims.getSubject() == null
                || claims.get("sid") == null
                || (TYPE_REFRESH.equals(expectedType) && claims.getId() == null)) {
            throw new IllegalArgumentException("Invalid session token");
        }
        return new SessionIdentity(UUID.fromString(claims.getSubject()),
                UUID.fromString(claims.get("sid", String.class)));
    }

    public record GeneratedToken(String token, Instant expiresAt) {
    }
}
