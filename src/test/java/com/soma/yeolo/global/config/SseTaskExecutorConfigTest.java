package com.soma.yeolo.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskRejectedException;

class SseTaskExecutorConfigTest {
    @Test
    void startsEightBeforeQueueingAndKeepsTheAdmissionLimit() throws InterruptedException {
        var pool = new SseTaskExecutorConfig().sseTaskExecutor();
        pool.initialize();
        var started = new CountDownLatch(8);
        var release = new CountDownLatch(1);
        Runnable work = () -> {
            started.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        try {
            for (int i = 0; i < 10; i++) pool.execute(work);
            assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
            assertThat(pool.getQueueSize()).isEqualTo(2);
            for (int i = 10; i < 80; i++) pool.execute(work);
            assertThat(pool.getQueueSize()).isEqualTo(64);
            assertThatThrownBy(() -> pool.execute(work)).isInstanceOf(TaskRejectedException.class);
        } finally {
            release.countDown();
            pool.shutdown();
        }
    }
}
