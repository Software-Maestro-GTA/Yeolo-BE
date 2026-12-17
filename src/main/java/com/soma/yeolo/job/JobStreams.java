package com.soma.yeolo.job;

import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.response.ApiResponse;
import com.soma.yeolo.global.sse.SseEmitters;
import com.soma.yeolo.global.sse.SseHeartbeat;
import com.soma.yeolo.global.sse.SseProperties;
import com.soma.yeolo.global.sse.SseResponses;
import com.soma.yeolo.global.sse.SseStream;
import com.soma.yeolo.job.JobSnapshot.Status;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.function.SingletonSupplier;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 작업은 POST 최초 등록자가 한 번 실행하고 각 연결은 독립적으로 구독한다. */
@Slf4j
@Service
@EnableScheduling
@RequiredArgsConstructor
public class JobStreams {
    private final JobStore store;
    private final JobWorkers workers;
    private final SseProperties properties;
    private final SseHeartbeat heartbeat;
    private final Set<Subscription> open = ConcurrentHashMap.newKeySet();

    public SseEmitter start(UUID userId, JobType type, String header, Object request, JobTask task,
                            HttpServletResponse response) {
        return start(userId, type, header, request, () -> task, response);
    }

    public SseEmitter start(UUID userId, JobType type, String header, Object request, Supplier<JobTask> createTask,
                            HttpServletResponse response) {
        if (header == null) {
            JobTask task = createTask.get();
            SseEmitter emitter = emitter(userId, type, response);
            SseStream stream = new SseStream(emitter);
            workers.startLegacy(store.legacyDeadline(type), () -> {
                try (var beat = heartbeat.start(stream)) {
                    task.streamTo(stream);
                }
            }, () -> stream.finish("error", JobStore.timeout()));
            return emitter;
        }
        JobKey key = JobKey.parse(userId, header);
        // 검증과 실행 준비를 등록 직전에 한 번만 하고, 트랜잭션이 끝난 뒤 같은 작업을 실행한다.
        SingletonSupplier<JobTask> task = SingletonSupplier.of(createTask);
        var registration = store.register(key, type, RequestHash.of(request), task::obtain);
        var job = registration.job();
        try {
            return subscribe(job, response);
        } finally {
            // 최초 연결 자체가 실패해도 등록된 작업은 계속한다.
            if (registration.created()) {
                try {
                    workers.start(job, store.deadline(job), () -> run(job, task.obtain()),
                            () -> publish(job, Status.FAILED, JobStore::timeout));
                } catch (RejectedExecutionException e) {
                    publish(job, Status.FAILED, () -> ApiResponse.error(500, ErrorCode.INTERNAL_ERROR.getMessage()));
                }
            }
        }
    }

    private void run(JobSnapshot job, JobTask task) {
        task.execute(progress -> {
            if (publish(job, Status.RUNNING, () -> progress).terminal()) {
                throw new BusinessException(ErrorCode.INTERNAL_ERROR);
            }
        }, save -> publish(job, Status.COMPLETED, save), error -> publish(job, Status.FAILED, () -> error));
    }

    @TransactionalEventListener
    void afterFailure(JobSnapshot snapshot) {
        if (snapshot.status() == Status.FAILED) deliver(snapshot);
    }

    private JobSnapshot publish(JobSnapshot job, Status status, Supplier<?> payload) {
        JobSnapshot current = store.update(job, status, payload);
        deliver(current);
        return current;
    }

    void deliver(JobSnapshot current) {
        if (current.status() == Status.FAILED) workers.cancel(current);
        open.forEach(listener -> {
            if (listener.job.key().equals(current.key())) {
                listener.accept(current);
            }
        });
    }

    public SseEmitter reconnect(UUID userId, String id, JobType type, Runnable authorize,
                                HttpServletResponse response) {
        JobSnapshot job = store.find(JobKey.parse(userId, id), type);
        authorize.run();
        return subscribe(job, response);
    }

    private SseEmitter emitter(UUID user, JobType type, HttpServletResponse response) {
        SseResponses.applyStreamingHeaders(response);
        return SseEmitters.create(type.name(), properties.streamTimeoutMs(), user);
    }

    private SseEmitter subscribe(JobSnapshot job, HttpServletResponse response) {
        SseEmitter emitter = emitter(job.key().userId(), job.type(), response);
        Subscription listener = new Subscription(job, emitter);
        listener.attach();
        return emitter;
    }

    // 다른 인스턴스의 작업 및 워커가 중단된 작업도 DB에서 재확인한다.
    @Scheduled(fixedDelayString = "${jobs.reconcile-ms:5000}")
    void reconcile() {
        for (Subscription listener : open) {
            try {
                listener.refresh();
            } catch (BusinessException e) {
                listener.close();
                listener.stream.complete();
            } catch (Exception e) {
                log.warn("작업 상태 새로고침 실패", e);
            }
        }
    }

    @Scheduled(fixedDelayString = "${jobs.cleanup-ms:30000}")
    void cleanup() {
        store.expireAbandoned();
    }

    private final class Subscription {
        private final JobSnapshot job;
        private final SseStream stream;
        private final SseHeartbeat.Handle beat;
        private JobSnapshot delivered;
        private boolean closed;

        Subscription(JobSnapshot job, SseEmitter emitter) {
            this.job = job;
            this.stream = new SseStream(emitter);
            this.beat = heartbeat.start(stream);
            emitter.onCompletion(this::close);
            emitter.onTimeout(this::close);
            emitter.onError(ignored -> close());
        }

        synchronized void attach() {
            if (job.terminal()) {
                accept(job);
                return;
            }
            open.add(this);
            try {
                // 구독 등록과 스냅샷 사이에 완료되더라도 최종 이벤트를 놓치지 않는다.
                refresh();
            } catch (RuntimeException e) {
                close();
                throw e;
            }
        }

        void refresh() {
            accept(store.find(job.key(), job.type()));
        }

        synchronized void accept(JobSnapshot event) {
            if (closed || event.type() != job.type() || !event.createdAt().equals(job.createdAt())
                    || event.lastEvent() == null) {
                return;
            }
            if (!event.terminal() && delivered != null && (event.updatedAt().isBefore(delivered.updatedAt())
                    || event.lastEvent().equals(delivered.lastEvent()))) {
                return;
            }
            delivered = event;
            if (!stream.send(event.status().event, event.lastEvent()) || event.terminal()) {
                close();
                stream.complete();
            }
        }

        synchronized void close() {
            if (!closed) {
                closed = true;
                open.remove(this);
                beat.close();
            }
        }
    }
}
