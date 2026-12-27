package com.soma.yeolo.global.sse;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.soma.yeolo.job.JobSnapshot;
import com.soma.yeolo.job.JobStore;
import com.soma.yeolo.job.JobStreams;
import com.soma.yeolo.job.JobWorkers;
import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration
public class SseSliceTestConfig {

    @Bean
    JobStore jobStore() {
        var store = mock(JobStore.class);
        // 컨트롤러 슬라이스에서는 작업 등록과 최초 구독만 재현한다. 워커 실행은 JobStreamsTest에서 검증한다.
        when(store.register(any(), any(), any(), any())).thenAnswer(call -> {
            call.getArgument(3, Runnable.class).run();
            var job = store.find(call.getArgument(0), call.getArgument(1));
            return new JobStore.Registration(job, true);
        });
        when(store.find(any(), any())).thenAnswer(call -> new JobSnapshot(call.getArgument(0), call.getArgument(1),
                JobSnapshot.Status.RUNNING, null, Instant.EPOCH, Instant.EPOCH));
        return store;
    }

    @Bean
    JobStreams jobStreams(JobStore store, SseProperties properties) {
        var heartbeat = mock(SseHeartbeat.class);
        when(heartbeat.start(any())).thenReturn(() -> {});
        return new JobStreams(store, mock(JobWorkers.class), properties, heartbeat);
    }

    @Bean
    SseProperties sseProperties() {
        return new SseProperties(600_000L);
    }
}
