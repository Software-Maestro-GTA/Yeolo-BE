package com.soma.yeolo.job;

import com.soma.yeolo.global.sse.SseStream;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 서비스 단위 테스트에서 작업의 진행·종료 콜백을 SSE 이벤트로 관찰한다. */
public final class JobTaskTestSupport {
    private JobTaskTestSupport() {}

    public static void streamTo(JobTask task, SseEmitter emitter) {
        var stream = new SseStream(emitter);
        task.execute(p -> stream.send("progress", p),
                save -> stream.finish("complete", save.get()), e -> stream.finish("error", e));
    }
}
