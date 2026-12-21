package com.soma.yeolo.job;

import static com.soma.yeolo.job.JobSnapshot.Status.COMPLETED;
import static com.soma.yeolo.job.JobSnapshot.Status.FAILED;
import static com.soma.yeolo.job.JobSnapshot.Status.RUNNING;
import static com.soma.yeolo.job.JobType.COURSE_GENERATION;
import static com.soma.yeolo.job.JobType.TASTE_ANALYSIS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.soma.yeolo.consent.dto.PhotoConsentRequest;
import com.soma.yeolo.consent.service.PhotoAnalysisConsentService;
import com.soma.yeolo.course.entity.CourseEntity;
import com.soma.yeolo.course.repository.CourseJpaRepository;
import com.soma.yeolo.global.config.JpaAuditingConfig;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.response.ApiResponse;
import com.soma.yeolo.global.sse.Progress;
import com.soma.yeolo.user.domain.Provider;
import com.soma.yeolo.user.entity.User;
import com.soma.yeolo.user.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// 테스트 트랜잭션으로 감싸지 않아야 다른 스레드에서도 커밋된 사용자와 작업을 읽을 수 있다.
@DataJpaTest(showSql = false, properties = {
        "spring.datasource.url=jdbc:h2:mem:jobs;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE",
        "jobs.course-timeout=PT2M", "jobs.taste-timeout=PT5M"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaAuditingConfig.class, JobStore.class, PhotoAnalysisConsentService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Sql(statements = {"delete from jobs", "delete from courses", "delete from photo_analysis_consents", "delete from users"},
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class JobStoreTest {
    private static final String HASH = "a".repeat(64);
    private static final String OTHER_HASH = "b".repeat(64);

    @Autowired private JobStore store;
    @Autowired private PhotoAnalysisConsentService consent;
    @Autowired private UserRepository users;
    @Autowired private CourseJpaRepository courses;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private Clock clock;

    private JobKey key;

    @BeforeEach
    void setup() {
        when(clock.instant()).thenReturn(Instant.now());
        key = new JobKey(createUser(), UUID.randomUUID());
        consent.save(key.userId(), new PhotoConsentRequest(true, "v1"));
    }

    private UUID createUser() {
        return users.saveAndFlush(User.createOAuthUser(Provider.GOOGLE, UUID.randomUUID().toString(),
                null, "사용자", null)).getId();
    }

    private JobKey newKey() {
        return new JobKey(key.userId(), UUID.randomUUID());
    }

    private ApiResponse<?> saveCourse() {
        var course = courses.saveAndFlush(CourseEntity.builder().userId(key.userId()).title("코스")
                .destinationCountry("대한민국").destinationCity("제주").startDate(LocalDate.of(2027, 1, 1))
                .totalDays(1).itinerary("{\"days\":[]}").build());
        return ApiResponse.success("여행 코스 생성 성공", Map.of("courseId", course.getId().toString()));
    }

    @Test
    void 같은_키는_최신_진행_상태를_재사용하고_종류나_본문이_다르면_충돌한다() {
        var first = store.register(key, COURSE_GENERATION, HASH);
        assertThat(first.created()).isTrue();
        assertThat(first.job().lastEvent()).isNull();
        store.update(first.job(), RUNNING, () -> new Progress("LOADING", "이전"));
        var latest = store.update(first.job(), RUNNING, () -> new Progress("GENERATING_ROUTE", "최신"));

        var replay = store.register(key, COURSE_GENERATION, HASH);
        assertThat(replay.created()).isFalse();
        assertThat(replay.job()).isEqualTo(latest);
        assertThat(replay.job().lastEvent()).containsExactlyInAnyOrderEntriesOf(
                Map.of("step", "GENERATING_ROUTE", "message", "최신"));
        assertThatThrownBy(() -> store.register(key, COURSE_GENERATION, OTHER_HASH))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.JOB_KEY_CONFLICT);
        assertThatThrownBy(() -> store.register(key, TASTE_ANALYSIS, HASH))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.JOB_KEY_CONFLICT);
    }

    @Test
    void 다른_키의_동종_요청에는_진행_중인_ID를_제공하고_다른_종류는_허용한다() {
        var job = store.register(key, COURSE_GENERATION, HASH).job();
        JobKey another = newKey();
        assertThatThrownBy(() -> store.register(another, COURSE_GENERATION, HASH))
                .isInstanceOfSatisfying(JobAlreadyRunningException.class, e -> assertThat(e.details())
                        .isEqualTo(new JobAlreadyRunningException.Details(
                                "JOB_ALREADY_RUNNING", key.jobId(), COURSE_GENERATION, "RUNNING", null, null)));
        store.update(job, RUNNING, () -> new Progress("GENERATING_ROUTE", "이동 순서"));
        assertThatThrownBy(() -> store.register(another, COURSE_GENERATION, OTHER_HASH))
                .isInstanceOfSatisfying(JobAlreadyRunningException.class, e -> assertThat(e.details())
                        .isEqualTo(new JobAlreadyRunningException.Details(
                                "JOB_ALREADY_RUNNING", key.jobId(), COURSE_GENERATION, "RUNNING",
                                "GENERATING_ROUTE", "이동 순서")));
        assertThat(store.register(another, TASTE_ANALYSIS, HASH).created()).isTrue();
    }

    @Test
    void 작업_조회는_사용자와_종류를_검사하고_다른_사용자의_같은_UUID는_독립적이다() {
        store.register(key, COURSE_GENERATION, HASH);
        var otherUser = new JobKey(createUser(), key.jobId());
        assertThatThrownBy(() -> store.find(otherUser, COURSE_GENERATION))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.JOB_NOT_FOUND);
        assertThatThrownBy(() -> store.find(key, TASTE_ANALYSIS))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.JOB_NOT_FOUND);
        assertThat(store.register(otherUser, COURSE_GENERATION, OTHER_HASH).created()).isTrue();
    }

    @Test
    void 동시에_동일_작업을_등록하고_완료해도_실행권과_코스_저장은_한_번이다() throws Exception {
        var starts = race(() -> store.register(key, COURSE_GENERATION, HASH));
        assertThat(starts).extracting(JobStore.Registration::created).containsExactlyInAnyOrder(true, false);
        var job = starts.getFirst().job();
        assertThat(starts.getLast().job()).isEqualTo(job);

        var results = race(() -> store.update(job, COMPLETED, this::saveCourse));
        var terminal = store.find(key, COURSE_GENERATION);
        assertThat(results).containsOnly(terminal);
        assertThat(terminal.status()).isEqualTo(COMPLETED);
        var saved = courses.findByUserIdOrderByCreatedAtDesc(key.userId());
        assertThat(saved).hasSize(1);
        assertThat(terminal.lastEvent()).containsEntry("data", Map.of("courseId", saved.getFirst().getId().toString()));

        assertThat(store.register(newKey(), COURSE_GENERATION, HASH).created()).isTrue();
        assertThat(store.register(key, COURSE_GENERATION, HASH)).isEqualTo(new JobStore.Registration(terminal, false));
    }

    @Test
    void 다른_키의_동시_등록에서도_한_작업만_실행된다() throws Exception {
        var ids = race(() -> {
            try {
                return store.register(newKey(), TASTE_ANALYSIS, HASH).job().key().jobId();
            } catch (JobAlreadyRunningException e) {
                return e.details().jobId();
            }
        });
        assertThat(ids.getFirst()).isEqualTo(ids.getLast());
        assertThat(jdbc.queryForObject("select count(*) from jobs", Integer.class)).isEqualTo(1);
    }

    private static <T> List<T> race(Callable<T> action) throws Exception {
        var barrier = new CyclicBarrier(2);
        Callable<T> start = () -> {
            barrier.await(5, TimeUnit.SECONDS);
            return action.call();
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(start);
            var second = executor.submit(start);
            return List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void 완료_기록에_실패하면_결과도_롤백하고_별도_트랜잭션에서_실패를_확정한다() {
        var job = store.register(key, COURSE_GENERATION, HASH).job();
        assertThatThrownBy(() -> store.update(job, COMPLETED, () -> {
            saveCourse();
            throw new BusinessException(ErrorCode.INTERNAL_ERROR);
        })).isInstanceOf(BusinessException.class);
        assertThat(courses.existsByUserId(key.userId())).isFalse();
        assertThat(store.find(key, COURSE_GENERATION)).isEqualTo(job);

        var failed = store.update(job, FAILED, () -> ApiResponse.error(500, "저장 실패"));
        assertThat(failed.status()).isEqualTo(FAILED);
        assertThat(failed.lastEvent()).containsEntry("data", null).containsEntry("message", "저장 실패");
        assertThat(store.register(key, COURSE_GENERATION, HASH)).isEqualTo(new JobStore.Registration(failed, false));
        assertThat(store.update(job, COMPLETED, this::saveCourse)).isEqualTo(failed);
        assertThat(courses.existsByUserId(key.userId())).isFalse();
    }

    @Test
    void 종류별_시간_제한에_도달하면_정리_작업과_늦은_응답_모두_실패로_종료한다() {
        var course = store.register(key, COURSE_GENERATION, HASH).job();
        var taste = store.register(newKey(), TASTE_ANALYSIS, HASH).job();
        when(clock.instant()).thenReturn(course.createdAt().plus(Duration.ofMinutes(2)));
        store.expireAbandoned();
        var expired = store.find(key, COURSE_GENERATION);
        assertThat(expired.status()).isEqualTo(FAILED);
        assertThat(expired.lastEvent()).containsEntry("status", 500).containsEntry("data", null);
        assertThat(store.update(course, COMPLETED, this::saveCourse)).isEqualTo(expired);
        assertThat(store.find(taste.key(), TASTE_ANALYSIS).status()).isEqualTo(RUNNING);

        when(clock.instant()).thenReturn(taste.createdAt().plus(Duration.ofMinutes(5)));
        var late = store.update(taste, COMPLETED, () -> { throw new AssertionError("만료 후 저장 시도"); });
        assertThat(late.status()).isEqualTo(FAILED);
        assertThat(courses.existsByUserId(key.userId())).isFalse();
    }

    @Test
    void 종료_24시간이_되면_정리_전에도_조회할_수_없고_코스는_남는다() {
        var job = store.register(key, COURSE_GENERATION, HASH).job();
        var completed = store.update(job, COMPLETED, this::saveCourse);
        Instant deadline = completed.updatedAt().plus(Duration.ofHours(24));
        when(clock.instant()).thenReturn(deadline.minusMillis(1));
        assertThat(store.find(key, COURSE_GENERATION)).isEqualTo(completed);
        assertThat(store.register(key, COURSE_GENERATION, HASH).job()).isEqualTo(completed);

        when(clock.instant()).thenReturn(deadline);
        assertThatThrownBy(() -> store.find(key, COURSE_GENERATION))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.JOB_NOT_FOUND);
        store.expireAbandoned();
        assertThat(jdbc.queryForObject("select count(*) from jobs", Integer.class)).isZero();
        assertThat(courses.existsByUserId(key.userId())).isTrue();
    }

    @Test
    void 만료된_키를_다시_등록해도_이전_워커가_새_작업을_덮어쓸_수_없다() {
        var old = store.register(key, COURSE_GENERATION, HASH).job();
        var failed = store.update(old, FAILED, () -> ApiResponse.error(500, "실패"));
        when(clock.instant()).thenReturn(failed.updatedAt().plus(Duration.ofHours(24)));
        var replacement = store.register(key, COURSE_GENERATION, OTHER_HASH);
        assertThat(replacement.created()).isTrue();
        assertThatThrownBy(() -> store.update(old, COMPLETED, this::saveCourse))
                .isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.JOB_NOT_FOUND);
        assertThat(store.find(key, COURSE_GENERATION)).isEqualTo(replacement.job());
        assertThat(courses.existsByUserId(key.userId())).isFalse();
    }
}
