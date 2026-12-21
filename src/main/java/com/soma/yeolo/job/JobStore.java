package com.soma.yeolo.job;

import com.soma.yeolo.consent.service.PhotoAnalysisConsentChecker;
import com.soma.yeolo.consent.service.PhotoAnalysisRevoked;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.response.ApiResponse;
import com.soma.yeolo.job.JobSnapshot.Status;
import com.soma.yeolo.user.entity.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 등록과 각 상태 변경을 짧은 독립 트랜잭션에서 처리한다. 호출자에게는 커밋된 상태만 반환한다. */
@Repository
@RequiredArgsConstructor
public class JobStore {
    private static final Duration RETENTION = Duration.ofHours(24);

    private final EntityManager em;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final PhotoAnalysisConsentChecker consent;

    @Value("${jobs.course-timeout:PT9M}")
    private Duration courseTimeout;
    @Value("${jobs.taste-timeout:PT9M}")
    private Duration tasteTimeout;

    public record Registration(JobSnapshot job, boolean created) {}

    @Transactional
    public Registration register(JobKey key, JobType type, String hash) {
        return register(key, type, hash, () -> {});
    }

    /** 재구독은 최초 요청의 해시만 확인한다. 최신 기준 데이터 검증은 새 작업에만 적용한다. */
    @Transactional
    public Registration register(JobKey key, JobType type, String hash, Runnable validateNew) {
        // 아직 jobs 행이 없는 최초 요청도 직렬화한다. 사용자 잠금은 외부 호출 전에 해제된다.
        User user = em.find(User.class, key.userId(), LockModeType.PESSIMISTIC_WRITE);
        if (user == null || user.isWithdrawn()) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        if (type == JobType.TASTE_ANALYSIS) {
            consent.requireAgreed(key.userId());
        }
        JobEntity existing = em.find(JobEntity.class, key, LockModeType.PESSIMISTIC_WRITE);
        if (existing != null) {
            if (!expired(existing)) {
                if (existing.getJobType() != type || !existing.getRequestHash().equals(hash)) {
                    throw new BusinessException(ErrorCode.JOB_KEY_CONFLICT);
                }
                return new Registration(existing.snapshot(), false);
            }
            em.remove(existing);
            em.flush();
        }
        List<JobEntity> active = lockRunning(key.userId(), type);
        if (!active.isEmpty()) {
            throw new JobAlreadyRunningException(active.getFirst().snapshot());
        }
        validateNew.run();
        JobEntity job = new JobEntity(key, type, hash);
        em.persist(job);
        em.flush();
        // DB에 실제 저장된 시각 정밀도로 작업 실행 세대를 구분한다.
        em.refresh(job);
        return new Registration(job.snapshot(), true);
    }

    private List<JobEntity> lockRunning(UUID userId, JobType type) {
        return em.createQuery("""
                select j from JobEntity j
                where j.id.userId = :user and j.jobType = :type and j.status = :running
                """, JobEntity.class)
                .setParameter("user", userId).setParameter("type", type)
                .setParameter("running", Status.RUNNING)
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
    }

    /** 철회·탈퇴와 함께 커밋하거나 함께 롤백한다. 이미 끝난 작업과 코스 생성은 유지한다. */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void revoke(PhotoAnalysisRevoked revoked) {
        ErrorCode reason = revoked.reason();
        for (JobEntity job : lockRunning(revoked.userId(), JobType.TASTE_ANALYSIS)) {
            job.record(Status.FAILED, ApiResponse.error(reason.getHttpStatus().value(), reason.getMessage()));
            flushAndPublish(job);
        }
    }

    @Transactional(readOnly = true)
    public JobSnapshot find(JobKey key, JobType type) {
        JobEntity job = em.find(JobEntity.class, key);
        if (job == null || job.getJobType() != type || expired(job)) {
            throw new BusinessException(ErrorCode.JOB_NOT_FOUND);
        }
        return job.snapshot();
    }

    private boolean expired(JobEntity job) {
        return job.getStatus() != Status.RUNNING
                && !clock.instant().isBefore(job.getUpdatedAt().plus(RETENTION));
    }

    private Duration timeoutFor(JobType type) {
        return type == JobType.COURSE_GENERATION ? courseTimeout : tasteTimeout;
    }

    Instant deadline(JobSnapshot job) {
        return job.createdAt().plus(timeoutFor(job.type()));
    }

    public Instant legacyDeadline(JobType type) {
        return clock.instant().plus(timeoutFor(type));
    }

    private Instant timeoutCutoff(JobType type) {
        return clock.instant().minus(timeoutFor(type));
    }

    /** 작업 잠금을 획득한 뒤에만 저장 함수를 실행한다. 실패 시 결과 INSERT도 함께 롤백된다. */
    @Transactional
    public JobSnapshot update(JobSnapshot owner, Status next, Supplier<?> payload) {
        // 분석 결과를 저장할 때는 철회·탈퇴와 같은 사용자 → 작업 순서로 잠가 교착을 방지한다.
        if (owner.type() == JobType.TASTE_ANALYSIS && next == Status.COMPLETED) {
            em.find(User.class, owner.key().userId(), LockModeType.PESSIMISTIC_WRITE);
        }
        JobEntity job = em.find(JobEntity.class, owner.key(), LockModeType.PESSIMISTIC_WRITE);
        if (job == null || !job.getCreatedAt().equals(owner.createdAt())) {
            throw new BusinessException(ErrorCode.JOB_NOT_FOUND);
        }
        if (job.getStatus() == Status.RUNNING) {
            if (!job.getCreatedAt().isAfter(timeoutCutoff(job.getJobType()))) {
                job.record(Status.FAILED, timeout());
            } else {
                job.record(next, payload.get());
            }
            flushAndPublish(job);
        }
        return job.snapshot();
    }

    private void flushAndPublish(JobEntity job) {
        em.flush();
        em.refresh(job);
        events.publishEvent(job.snapshot());
    }

    static ApiResponse<Void> timeout() {
        return ApiResponse.error(500, "작업 처리 시간이 초과되었습니다.");
    }

    @Transactional
    public void expireAbandoned() {
        for (JobType type : JobType.values()) {
            em.createQuery("""
                    select j from JobEntity j where j.status = :running and j.jobType = :type
                    and j.createdAt <= :cutoff
                    """, JobEntity.class)
                    .setParameter("running", Status.RUNNING).setParameter("type", type)
                    .setParameter("cutoff", timeoutCutoff(type))
                    .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList()
                    .forEach(job -> job.record(Status.FAILED, timeout()));
        }
        em.createQuery("delete from JobEntity j where j.status <> :running and j.updatedAt <= :cutoff")
                .setParameter("running", Status.RUNNING)
                .setParameter("cutoff", clock.instant().minus(RETENTION)).executeUpdate();
    }
}
