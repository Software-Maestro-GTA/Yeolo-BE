package com.soma.yeolo.global.client;

import java.time.Instant;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;

/** 실행 중인 작업에만 적용되는 절대 기한. 같은 워커의 다음 작업에는 전파되지 않는다. */
public final class JobDeadline {
    private static final ScopedValue<JobDeadline> CURRENT = ScopedValue.newInstance();

    private final Instant end;
    private volatile boolean cancelled;

    public JobDeadline(Instant end) {
        this.end = end;
    }

    public Instant end() {
        return end;
    }

    public void run(Runnable task) {
        ScopedValue.where(CURRENT, this).run(task);
    }

    /** 별도 실행기로 넘기는 작업에도 현재 기한과 취소 상태를 공유한다. */
    public static <T> Callable<T> bind(Callable<T> task) {
        if (!CURRENT.isBound()) return task;
        var scope = ScopedValue.where(CURRENT, CURRENT.get());
        return () -> scope.call(task::call);
    }

    public void cancel() {
        cancelled = true;
    }

    public static boolean cancelled() {
        return CURRENT.isBound() && CURRENT.get().cancelled;
    }

    /** HTTP 호출 직전과 SSE 주석을 포함한 각 줄에서 확인한다. */
    public static void check() {
        JobDeadline deadline = CURRENT.isBound() ? CURRENT.get() : null;
        if (Thread.currentThread().isInterrupted()
                || (deadline != null && (deadline.cancelled || !Instant.now().isBefore(deadline.end)))) {
            throw new CancellationException("Job cancelled or timed out");
        }
    }
}
