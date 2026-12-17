package com.soma.yeolo.auth.entity;

import com.soma.yeolo.auth.ClientPlatform;
import com.soma.yeolo.global.entity.BaseTimeEntity;
import com.soma.yeolo.global.security.SessionIdentity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 로그인 한 건의 세션. 갱신 시에도 id와 플랫폼은 바뀌지 않는다. */
@Getter
@Entity
@Table(name = "refresh_tokens", indexes = {
        @Index(name = "idx_refresh_tokens_user_id", columnList = "user_id"),
        @Index(name = "idx_refresh_tokens_expires_at", columnList = "expires_at")
})
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken extends BaseTimeEntity {

    @Id
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "user_id", updatable = false, nullable = false)
    private UUID userId;

    @Column(name = "platform", updatable = false, nullable = false, length = 16)
    private String platform;

    @Column(name = "token_hash", nullable = false)
    private String tokenHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    public RefreshToken(SessionIdentity session, ClientPlatform platform, String tokenHash, Instant expiresAt) {
        this.id = session.sessionId();
        this.userId = session.userId();
        this.platform = platform.value();
        rotate(tokenHash, expiresAt);
    }

    public void rotate(String tokenHash, Instant expiresAt) {
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
    }
}
