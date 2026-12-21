package com.soma.yeolo.job;

import static com.soma.yeolo.job.JobSnapshot.Status.COMPLETED;
import static com.soma.yeolo.job.JobSnapshot.Status.FAILED;
import static com.soma.yeolo.job.JobSnapshot.Status.RUNNING;
import static com.soma.yeolo.job.JobType.COURSE_GENERATION;
import static com.soma.yeolo.job.JobType.TASTE_ANALYSIS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.soma.yeolo.consent.dto.PhotoConsentRequest;
import com.soma.yeolo.consent.service.PhotoAnalysisConsentService;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.tasteprofile.TasteAnalysisFixture;
import com.soma.yeolo.tasteprofile.client.AiTasteProfileClient;
import com.soma.yeolo.tasteprofile.client.ReverseGeocodeClient;
import com.soma.yeolo.tasteprofile.domain.GeoLocation;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest.ImageMetadata;
import com.soma.yeolo.tasteprofile.repository.TasteProfileJpaRepository;
import com.soma.yeolo.tasteprofile.service.BehaviorTasteProfileService;
import com.soma.yeolo.user.domain.Provider;
import com.soma.yeolo.user.entity.User;
import com.soma.yeolo.user.repository.UserRepository;
import com.soma.yeolo.user.service.UserWithdrawalService;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Answers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/** 각 단계 사이에 실제 철회·탈퇴 트랜잭션을 커밋하고 중단된 작업이 돌아오는 순서를 재현한다. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:revocations;MODE=PostgreSQL;DB_CLOSE_DELAY=-1")
class TasteAnalysisRevocationTest {
    private static final String HASH = "a".repeat(64);
    private static final GeoLocation LOCATION =
            new GeoLocation("대한민국", "서울", "서울", "마포구", "공덕동", List.of("political"));
    private static final BehaviorAnalysisRequest REQUEST = new BehaviorAnalysisRequest(
            IntStream.range(0, 5).mapToObj(i -> new ImageMetadata("photo" + i, "2026-01-01T10:00:00Z",
                    37.5, 127.0)).toList());

    @Autowired JobStore jobs;
    @Autowired JobStreams streams;
    @Autowired TransactionTemplate transactions;
    @Autowired UserRepository users;
    @Autowired UserWithdrawalService withdrawals;
    @Autowired PhotoAnalysisConsentService consent;
    @Autowired BehaviorTasteProfileService analysis;
    @Autowired TasteProfileJpaRepository profiles;
    @MockitoBean(answers = Answers.CALLS_REAL_METHODS) ReverseGeocodeClient geocoding;
    @MockitoBean AiTasteProfileClient ai;

    private UUID userId;

    @BeforeEach
    void setUp() {
        userId = users.saveAndFlush(User.createOAuthUser(Provider.GOOGLE, UUID.randomUUID().toString(),
                null, "사용자", null)).getId();
        consent.save(userId, new PhotoConsentRequest(true, "v1"));
    }

    private JobKey key() {
        return new JobKey(userId, UUID.randomUUID());
    }

    private void revoke(boolean withdraw) {
        if (withdraw) {
            withdrawals.withdraw(userId);
        } else {
            consent.save(userId, new PhotoConsentRequest(false, "v1"));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 첫_위치_조회_도중_자격을_잃으면_나머지_조회와_AI_분석을_중단한다(boolean withdraw) throws Exception {
        when(ai.analyzeBehavior(any(), any())).thenReturn(TasteAnalysisFixture.valid());
        when(geocoding.reverseGeocode(anyDouble(), anyDouble())).thenAnswer(call -> {
            revoke(withdraw);
            return LOCATION;
        });
        var task = analysis.analyze(userId, REQUEST);
        assertThatThrownBy(() -> task.prepare(ignored -> {}))
                .isInstanceOf(BusinessException.class).extracting("errorCode")
                .isEqualTo(withdraw ? ErrorCode.UNAUTHORIZED : ErrorCode.PHOTO_CONSENT_REQUIRED);
        verify(geocoding).reverseGeocode(anyDouble(), anyDouble());
        verifyNoInteractions(ai);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 철회와_탈퇴는_진행_중인_작업을_종료하고_늦은_결과와_새로운_등록을_차단한다(boolean withdraw)
            throws Exception {
        var job = jobs.register(key(), TASTE_ANALYSIS, HASH).job();
        when(geocoding.reverseGeocode(anyDouble(), anyDouble())).thenReturn(LOCATION);
        when(ai.analyzeBehavior(any(), any())).thenReturn(TasteAnalysisFixture.valid());
        var save = analysis.analyze(userId, REQUEST).prepare(ignored -> {});
        revoke(withdraw);

        var failure = jobs.find(job.key(), TASTE_ANALYSIS);
        assertThat(failure.status()).isEqualTo(FAILED);
        assertThat(failure.lastEvent()).containsEntry("status", withdraw ? 401 : 403).containsEntry("data", null);
        assertThat(jobs.update(job, COMPLETED, save)).isEqualTo(failure);
        assertThatThrownBy(() -> jobs.register(key(), TASTE_ANALYSIS, HASH))
                .isInstanceOf(BusinessException.class).extracting("errorCode")
                .isEqualTo(withdraw ? ErrorCode.UNAUTHORIZED : ErrorCode.PHOTO_CONSENT_REQUIRED);
        // 키가 없는 구버전은 작업 행을 거치지 않고 저장 함수를 직접 호출한다.
        assertThatThrownBy(save::get).isInstanceOf(BusinessException.class);
        assertThat(profiles.existsByUserId(userId)).isFalse();
    }

    @Test
    void 다시_동의해도_이전_분석은_되살아나지_않고_새_작업은_허용한다() throws Exception {
        var course = jobs.register(key(), COURSE_GENERATION, HASH).job();
        var job = jobs.register(key(), TASTE_ANALYSIS, HASH).job();
        when(geocoding.reverseGeocode(anyDouble(), anyDouble())).thenReturn(LOCATION);
        when(ai.analyzeBehavior(any(), any())).thenReturn(TasteAnalysisFixture.valid());
        var save = analysis.analyze(userId, REQUEST).prepare(ignored -> {});

        revoke(false);
        consent.save(userId, new PhotoConsentRequest(true, "v1"));
        assertThatThrownBy(save::get).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PHOTO_CONSENT_REQUIRED);
        assertThat(jobs.update(job, COMPLETED, save).status()).isEqualTo(FAILED);
        assertThat(profiles.existsByUserId(userId)).isFalse();
        assertThat(jobs.find(course.key(), COURSE_GENERATION).status()).isEqualTo(RUNNING);
        assertThat(jobs.register(key(), TASTE_ANALYSIS, HASH).created()).isTrue();
    }

    @Test
    void 철회가_롤백되면_작업을_유지하고_커밋되면_AI_응답을_기다리던_워커를_중단한다() throws Exception {
        var key = key();
        var started = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        when(geocoding.reverseGeocode(anyDouble(), anyDouble())).thenReturn(LOCATION);
        when(ai.analyzeBehavior(any(), any())).thenAnswer(call -> {
            started.countDown();
            try {
                finish.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                interrupted.countDown();
                throw e;
            }
            return TasteAnalysisFixture.valid();
        });
        streams.start(userId, TASTE_ANALYSIS, key.jobId().toString(), REQUEST, analysis.analyze(userId, REQUEST),
                new MockHttpServletResponse());
        try {
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            transactions.executeWithoutResult(tx -> {
                revoke(false);
                tx.setRollbackOnly();
            });
            assertThat(consent.hasAgreed(userId)).isTrue();
            assertThat(jobs.find(key, TASTE_ANALYSIS).status()).isEqualTo(RUNNING);
            assertThat(interrupted.getCount()).isOne();

            revoke(false);
            assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(jobs.find(key, TASTE_ANALYSIS).status()).isEqualTo(FAILED);
            assertThat(profiles.existsByUserId(userId)).isFalse();
        } finally {
            finish.countDown();
        }
    }
}
