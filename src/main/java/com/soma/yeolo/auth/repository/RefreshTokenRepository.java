package com.soma.yeolo.auth.repository;

import com.soma.yeolo.auth.entity.RefreshToken;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    String ACTIVE_SESSION = """
            from RefreshToken t
            where t.id = :sessionId and t.userId = :userId and t.expiresAt > :now
              and exists (select 1 from User u where u.id = t.userId
                          and u.status = com.soma.yeolo.user.domain.UserStatus.ACTIVE and u.deletedAt is null)
            """;

    @Query("select count(t) > 0 " + ACTIVE_SESSION)
    boolean isActive(UUID sessionId, UUID userId, Instant now);

    /** 사용자 행을 읽기만 하고 해당 로그인 행만 잠근다. 다른 기기의 회전은 서로 기다리지 않는다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t " + ACTIVE_SESSION)
    Optional<RefreshToken> lockActive(UUID sessionId, UUID userId, Instant now);

    @Modifying
    @Query("delete from RefreshToken t where t.id = :sessionId and t.userId = :userId")
    int deleteSession(UUID sessionId, UUID userId);

    @Modifying
    @Query("delete from RefreshToken t where t.userId = :userId")
    void deleteAllForUser(UUID userId);

    @Modifying
    @Query("delete from RefreshToken t where t.expiresAt <= :now")
    int deleteExpired(Instant now);
}
