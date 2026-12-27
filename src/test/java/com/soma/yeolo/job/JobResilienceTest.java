package com.soma.yeolo.job;

import static com.soma.yeolo.job.JobType.COURSE_GENERATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.soma.yeolo.global.response.ApiResponse;
import com.soma.yeolo.global.sse.Progress;
import com.soma.yeolo.user.domain.Provider;
import com.soma.yeolo.user.entity.User;
import com.soma.yeolo.user.repository.UserRepository;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:resilience;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "jobs.course-timeout=PT2S", "jobs.cleanup-ms=60000", "jobs.postgres-notify=false"
})
@Import(JobResilienceTest.TestRelay.class)
class JobResilienceTest {
    @TestConfiguration
    static class TestRelay {
        final JdbcTemplate notifications = mock(JdbcTemplate.class);

        @Bean
        PostgresJobRelay testJobRelay(JobStreams streams, ObjectMapper json) {
            return new PostgresJobRelay(null, notifications, streams, json) {
                @Override public void start() { /* H2에서는 발행 경로만 검증한다. */ }
            };
        }
    }

    @Autowired TestRelay relay;
    @Autowired JobStore store;
    @Autowired JobStreams streams;
    @Autowired UserRepository users;
    @Autowired TransactionTemplate transactions;
    @Autowired @Qualifier("sseTaskExecutor") ThreadPoolTaskExecutor workers;

    private JobKey key() {
        var user = users.saveAndFlush(User.createOAuthUser(Provider.GOOGLE, UUID.randomUUID().toString(),
                null, "테스트", null));
        return new JobKey(user.getId(), UUID.randomUUID());
    }

    @Test
    void 발행은_커밋_뒤에만_실행하며_전송_실패가_성공과_실패_기록을_롤백하지_않는다() {
        var job = store.register(key(), COURSE_GENERATION, "a".repeat(64)).job();
        var failed = store.register(key(), COURSE_GENERATION, "b".repeat(64)).job();
        var jdbc = relay.notifications;
        String key = job.key().jobId().toString();
        when(jdbc.queryForObject(anyString(), eq(String.class), anyString()))
                .thenThrow(new DataAccessResourceFailureException("pg_notify failed"));
        try {
            transactions.executeWithoutResult(tx -> {
                store.update(job, JobSnapshot.Status.RUNNING, () -> new Progress("step", "rollback"));
                verify(jdbc, never()).queryForObject(anyString(), eq(String.class), contains(key));
                tx.setRollbackOnly();
            });
            store.update(job, JobSnapshot.Status.COMPLETED, () -> ApiResponse.success("완료", Map.of()));
            store.update(failed, JobSnapshot.Status.FAILED, () -> ApiResponse.error(500, "실패"));
            verify(jdbc, timeout(2000)).queryForObject(anyString(), eq(String.class), contains(key));
            verify(jdbc, timeout(2000)).queryForObject(anyString(), eq(String.class), contains(failed.key().jobId().toString()));
            verify(jdbc, never()).queryForObject(anyString(), eq(String.class), contains("rollback"));
            assertThat(store.find(job.key(), COURSE_GENERATION).status()).isEqualTo(JobSnapshot.Status.COMPLETED);
            assertThat(store.find(failed.key(), COURSE_GENERATION).status()).isEqualTo(JobSnapshot.Status.FAILED);
        } finally {
            reset(jdbc);
        }
    }

    @Test
    void 같은_단계와_문구는_한번만_전달하고_둘_중_하나가_바뀌면_전달한다() {
        JobTask task = send -> {
            send.accept(new Progress("A", "처리 중"));
            send.accept(new Progress("A", "처리 중"));
            send.accept(new Progress("A", "정리 중"));
            send.accept(new Progress("B", "정리 중"));
            send.accept(new Progress("A", "처리 중"));
            return () -> ApiResponse.success("완료", Map.of());
        };
        var received = new ArrayList<Progress>();
        task.execute(received::add, save -> save.get(), failure -> { throw new AssertionError(failure); });
        assertThat(received).containsExactly(
                new Progress("A", "처리 중"), new Progress("A", "정리 중"), new Progress("B", "정리 중"));
    }

    @Test
    void 기한이_지나면_워커가_인터럽트를_삼켜도_늦은_저장을_막는다() throws Exception {
        var key = key();
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        var saved = new AtomicBoolean();
        try {
            streams.start(key.userId(), COURSE_GENERATION, key.jobId().toString(), "body", progress -> {
                started.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    interrupted.countDown();
                }
                return () -> {
                    saved.set(true);
                    return ApiResponse.success("완료", Map.of());
                };
            }, new MockHttpServletResponse());
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(interrupted.await(4, TimeUnit.SECONDS)).isTrue();
            awaitTimeout(key);
            assertThat(saved).isFalse();
        } finally {
            release.countDown();
        }
    }

    @Test
    void 기한이_지나면_워커를_회수하고_대기열의_만료된_작업도_시작하지_않는다() throws Exception {
        var key = key();
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var stopped = new CountDownLatch(1);
        var saved = new AtomicBoolean();
        try {
            streams.start(key.userId(), COURSE_GENERATION, key.jobId().toString(), "body", progress -> {
                progress.accept(new Progress("START", "작업 시작"));
                started.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    stopped.countDown();
                }
                return () -> {
                    saved.set(true);
                    return ApiResponse.success("완료", Map.of());
                };
            }, new MockHttpServletResponse());
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(stopped.await(5, TimeUnit.SECONDS)).isTrue();
            awaitTimeout(key);
            assertThat(saved).isFalse();

            var occupied = new CountDownLatch(workers.getCorePoolSize());
            for (int i = 0; i < workers.getCorePoolSize(); i++) {
                workers.execute(() -> {
                    occupied.countDown();
                    try {
                        release.await(10, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            }
            assertThat(occupied.await(2, TimeUnit.SECONDS)).isTrue();
            var queued = key();
            var called = new AtomicBoolean();
            streams.start(queued.userId(), COURSE_GENERATION, queued.jobId().toString(), "body", progress -> {
                called.set(true);
                return () -> ApiResponse.success("완료", Map.of());
            }, new MockHttpServletResponse());
            awaitTimeout(queued);
            assertThat(workers.getQueueSize()).isZero();
            assertThat(called).isFalse();
        } finally {
            release.countDown();
        }
    }

    private void awaitTimeout(JobKey key) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        JobSnapshot job;
        do {
            job = store.find(key, COURSE_GENERATION);
            if (job.terminal()) break;
            Thread.sleep(30);
        } while (System.nanoTime() < end);
        assertThat(job.status()).isEqualTo(JobSnapshot.Status.FAILED);
        assertThat(job.lastEvent()).containsEntry("message", "작업 처리 시간이 초과되었습니다.");
    }
}
