package com.soma.yeolo.job;

import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

/**
 * 다른 파드에 연결된 구독자에게도 짧은 연속 단계들을 전달한다.
 * NOTIFY는 작업 트랜잭션의 커밋 뒤에만 전달되며, 리스너 재연결 중에는 DB 스냅샷으로 복구한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "jobs.postgres-notify", havingValue = "true")
class PostgresJobRelay {
    private final DataSource dataSource;
    private final JdbcTemplate jdbc;
    private final JobStreams streams;
    private final ObjectMapper json;
    private final UUID instance = UUID.randomUUID();
    // 발행 순서를 유지하고 커밋 스레드가 추가 DB 연결을 기다리지 않게 한다.
    private final ThreadPoolExecutor publisher = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(512), Thread.ofVirtual().name("job-notifier").factory());
    private volatile boolean stopping;
    private Thread listener;

    record Message(UUID source, JobSnapshot snapshot) {}

    @TransactionalEventListener
    public void notifySubscribers(JobSnapshot job) {
        try {
            publisher.execute(() -> publish(job));
        } catch (RejectedExecutionException e) {
            log.warn("작업 알림 대기열 사용 불가, DB 조회로 복구합니다.");
        }
    }

    private void publish(JobSnapshot job) {
        try {
            String payload = json.writeValueAsString(new Message(instance, job));
            // PG의 NOTIFY 한도보다 큰 이벤트는 로컬 전달과 DB 재조회로 처리한다.
            if (payload.getBytes(StandardCharsets.UTF_8).length < 8000) {
                jdbc.queryForObject("select pg_notify('yeolo_job', ?)", String.class, payload);
            }
        } catch (RuntimeException e) {
            log.warn("작업 알림 발행 실패, DB 조회로 복구합니다. ({})", e.getClass().getSimpleName());
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        listener = Thread.ofVirtual().name("job-listener").start(() -> {
            while (!stopping) {
                try {
                    listen();
                } catch (SQLException e) {
                    if (!stopping) {
                        log.warn("작업 알림 연결 실패, DB 조회로 복구 중: {}", e.getSQLState());
                        try {
                            Thread.sleep(Duration.ofSeconds(5));
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                }
            }
        });
    }

    private void listen() throws SQLException {
        try (Connection connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            PGConnection pg = connection.unwrap(PGConnection.class);
            statement.execute("LISTEN yeolo_job");
            try {
                while (!stopping) {
                    PGNotification[] messages = pg.getNotifications(1000);
                    if (messages == null) {
                        continue;
                    }
                    for (PGNotification notification : messages) {
                        if ("yeolo_job".equals(notification.getName())) {
                            receive(notification.getParameter());
                        }
                    }
                }
            } finally {
                statement.execute("UNLISTEN yeolo_job");
            }
        }
    }

    private void receive(String payload) {
        try {
            Message message = json.readValue(payload, Message.class);
            if (!instance.equals(message.source())) {
                streams.deliver(message.snapshot());
            }
        } catch (RuntimeException e) {
            log.warn("처리할 수 없는 작업 알림을 건너뜁니다.");
        }
    }

    @PreDestroy
    public void stop() throws InterruptedException {
        stopping = true;
        publisher.shutdown();
        if (!publisher.awaitTermination(1, TimeUnit.SECONDS)) publisher.shutdownNow();
        if (listener != null) {
            listener.join(1500);
        }
    }
}
