package com.soma.yeolo.user.repository;

import com.soma.yeolo.user.domain.Provider;
import com.soma.yeolo.user.entity.User;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface UserRepository extends JpaRepository<User, UUID> {

    /** 프로필 수정, 동의 변경, 회원탈퇴, 분석 결과 저장은 모두 사용자 행부터 잠근다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<User> findForUpdateById(UUID id);

    boolean existsByIdAndDeletedAtIsNullAndProfileImageCustomizedTrueAndProfileImageUrl(
            UUID id, String profileImageUrl);

    // 로그인과 탈퇴가 겹쳐도 이전 사용자 정보로 탈퇴 처리를 덮어쓰지 않는다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<User> findByProviderAndProviderUserId(Provider provider, String providerUserId);
}
