package com.soma.yeolo.job;

import com.soma.yeolo.global.client.JobDeadline;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.response.ApiResponse;
import com.soma.yeolo.global.sse.Progress;
import com.soma.yeolo.global.sse.SseStream;
import java.util.HashSet;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.slf4j.LoggerFactory;

/** 외부 작업은 트랜잭션 밖에서 실행한다. 반환한 저장 함수는 종료 처리 안에서 한 번만 호출한다. */
@FunctionalInterface
public interface JobTask {
    Supplier<ApiResponse<?>> prepare(Consumer<Progress> progress);

    default void execute(Consumer<Progress> progress, Consumer<Supplier<ApiResponse<?>>> complete,
                         Consumer<ApiResponse<Void>> fail) {
        try {
            JobDeadline.check();
            // 같은 단계의 새 문구는 유지하고 동일한 (step, message)만 실행당 한 번 전달한다.
            var sent = new HashSet<Progress>();
            var save = prepare(next -> {
                JobDeadline.check();
                if (sent.add(next)) progress.accept(next);
            });
            JobDeadline.check();
            complete.accept(save);
        } catch (CancellationException e) {
            // 취소 요청자가 이미 작업을 종료한다. 중단된 워커는 DB에 재진입하지 않는다.
            if (JobDeadline.cancelled()) return;
            fail.accept(JobStore.timeout());
        } catch (BusinessException e) {
            if (JobDeadline.cancelled()) return;
            var error = e.getErrorCode();
            LoggerFactory.getLogger(JobTask.class).warn("Job failed: {}", error);
            fail.accept(ApiResponse.error(error.getHttpStatus().value(), error.getMessage()));
        } catch (Exception e) {
            if (JobDeadline.cancelled()) return;
            LoggerFactory.getLogger(JobTask.class).error("Job processing failed", e);
            fail.accept(ApiResponse.error(500, ErrorCode.INTERNAL_ERROR.getMessage()));
        }
    }

    /** 키가 없는 구버전은 재구독용 행을 만들지 않는다. */
    default void streamTo(SseStream stream) {
        execute(p -> stream.send("progress", p),
                save -> stream.finish("complete", save.get()), e -> stream.finish("error", e));
    }
}
