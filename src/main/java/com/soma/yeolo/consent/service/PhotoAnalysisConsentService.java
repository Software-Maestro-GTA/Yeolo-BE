package com.soma.yeolo.consent.service;

import com.soma.yeolo.consent.dto.PhotoConsentRequest;
import com.soma.yeolo.consent.entity.PhotoAnalysisConsent;
import com.soma.yeolo.consent.repository.PhotoAnalysisConsentRepository;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.user.repository.UserRepository;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 사진 데이터 분석 동의 저장·검증 (API-PREF-2 / FUN-3 / REQ-8).
 *
 * <p>동의·철회를 append-only 이력으로 쌓고(법적 증빙), 현재 동의 여부는 최신 1건으로 판정한다.
 * {@link PhotoAnalysisConsent}는 "엔티티=도메인" 병합형이라 도메인 객체로 그대로 주고받는다
 * (docs/architecture.md 1-1).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PhotoAnalysisConsentService implements PhotoAnalysisConsentChecker {

    private final PhotoAnalysisConsentRepository consentRepository;
    private final UserRepository users;
    private final ApplicationEventPublisher events;

    /**
     * 동의(또는 철회) 이력을 한 건 기록한다 (API-PREF-2).
     * 시각은 클라이언트 값이 아닌 서버 시각으로 찍어 증빙 신뢰성을 확보한다.
     */
    @Transactional
    public PhotoAnalysisConsent save(UUID userId, PhotoConsentRequest request) {
        try {
            lockActiveUser(userId);
            PhotoAnalysisConsent consent = PhotoAnalysisConsent.record(
                    userId, request.agreed(), request.consentVersion(), Instant.now());
            // flush까지 밀어야 INSERT가 이 try 안에서 일어난다. 그냥 save()면 커밋 시점(메서드 밖)에
            // 터져 아래 catch를 지나치고, 명세의 "동의 저장 실패" 대신 일반 500으로 나간다.
            PhotoAnalysisConsent saved = consentRepository.saveAndFlush(consent);
            if (!saved.isAgreed()) {
                events.publishEvent(new PhotoAnalysisRevoked(userId, ErrorCode.PHOTO_CONSENT_REQUIRED));
            }
            return saved;
        } catch (DataAccessException e) {
            // 명세의 500(동의 저장 실패). 저장 실패를 성공으로 응답하면 증빙이 어긋난다.
            log.error("사진 분석 동의 저장 실패. userId={}", userId, e);
            throw new BusinessException(ErrorCode.PHOTO_CONSENT_SAVE_FAILED, e);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasAgreed(UUID userId) {
        return consentRepository.findTopByUserIdOrderByAgreedAtDescCreatedAtDesc(userId)
                .map(PhotoAnalysisConsent::isAgreed)
                .orElse(false);
    }

    /** 작업 시작 이후 한 번이라도 철회했다면 재동의하더라도 이전 사진을 처리하지 않는다. */
    public record Approval(UUID userId, UUID lastRevocationId) {}

    @Transactional
    public Approval beginAnalysis(UUID userId) {
        lockActiveUser(userId);
        requireAgreed(userId);
        return new Approval(userId, lastRevocationId(userId));
    }

    /** 각 외부 요청 바로 전에 짧게 확인한다. 네트워크 응답을 기다리는 동안 잠금을 보유하지 않는다. */
    @Transactional
    public void checkAnalysis(Approval approval) {
        lockActiveUser(approval.userId());
        if (!Objects.equals(approval.lastRevocationId(), lastRevocationId(approval.userId()))) {
            throw new BusinessException(ErrorCode.PHOTO_CONSENT_REQUIRED);
        }
    }

    /** 작업 키가 없는 앱도 검증과 결과 저장 사이에 철회나 탈퇴가 끼어들 수 없게 한다. */
    @Transactional
    public <T> T saveIfApproved(Approval approval, Supplier<T> save) {
        checkAnalysis(approval);
        return save.get();
    }

    private void lockActiveUser(UUID userId) {
        users.findForUpdateById(userId).filter(user -> !user.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.UNAUTHORIZED));
    }

    private UUID lastRevocationId(UUID userId) {
        return consentRepository.findTopByUserIdAndAgreedFalseOrderByAgreedAtDescCreatedAtDesc(userId)
                .map(PhotoAnalysisConsent::getId).orElse(null);
    }
}
