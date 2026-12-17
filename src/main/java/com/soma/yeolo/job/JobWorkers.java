package com.soma.yeolo.job;

import com.soma.yeolo.global.client.JobDeadline;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ScheduledFuture;
import lombok.RequiredArgsConstructor;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

/** 구독 연결과 독립적인 로컬 실행. 대기열에서 보낸 시간도 작업 기한에 포함한다. */
@Component
@RequiredArgsConstructor
public class JobWorkers {
    private final AsyncTaskExecutor sseTaskExecutor;
    private final TaskScheduler scheduler;
    private final ConcurrentMap<JobKey, Execution> running = new ConcurrentHashMap<>();

    void start(JobSnapshot job, Instant end, Runnable work, Runnable timeout) {
        new Execution(job, end, work).start(timeout);
    }

    void startLegacy(Instant end, Runnable work, Runnable timeout) {
        // 키가 없는 요청에도 같은 기한을 적용하되 작업 레지스트리에는 넣지 않는다.
        new Execution(null, end, work).start(timeout);
    }

    void cancel(JobSnapshot failed) {
        Execution execution = running.get(failed.key());
        if (execution != null && execution.job.createdAt().equals(failed.createdAt())) {
            execution.stop();
        }
    }

    private final class Execution implements Runnable {
        private final JobSnapshot job;
        private final JobDeadline deadline;
        private final Runnable work;
        private ScheduledFuture<?> timer;
        private Thread worker;
        private boolean finished;

        Execution(JobSnapshot job, Instant end, Runnable work) {
            this.job = job;
            this.deadline = new JobDeadline(end);
            this.work = work;
        }

        synchronized void start(Runnable timeout) {
            if (job != null) running.put(job.key(), this);
            try {
                timer = scheduler.schedule(() -> {
                    if (stop()) timeout.run();
                }, deadline.end());
                sseTaskExecutor.execute(this);
            } catch (RuntimeException e) {
                finish();
                throw e;
            }
        }

        @Override
        public void run() {
            synchronized (this) {
                if (finished) return;
                worker = Thread.currentThread();
            }
            try {
                deadline.run(work);
            } finally {
                finish();
            }
        }

        // 종료와 interrupt를 직렬화해 같은 워커를 재사용하는 다음 작업을 중단하지 않는다.
        synchronized boolean stop() {
            if (finished || worker == Thread.currentThread()) return false;
            deadline.cancel();
            if (worker != null) {
                worker.interrupt();
            } else if (sseTaskExecutor instanceof ThreadPoolTaskExecutor pool) {
                pool.getThreadPoolExecutor().remove(this);
            }
            finish();
            return true;
        }

        private synchronized void finish() {
            finished = true;
            worker = null;
            if (job != null) running.remove(job.key(), this);
            if (timer != null) timer.cancel(false);
        }
    }
}
