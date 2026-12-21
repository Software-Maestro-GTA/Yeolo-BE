package com.soma.yeolo.global.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.sse.Progress;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class SseStreamParserTest {
    @Test
    void 아직_닫히지_않은_스트림에서_진행을_즉시_전달한다() throws Exception {
        try (var output = new PipedOutputStream(); var input = new PipedInputStream(output)) {
            var first = new CompletableFuture<Progress>();
            var result = CompletableFuture.supplyAsync(() -> {
                try {
                    return SseStreamParser.read(input, first::complete, e -> ErrorCode.AI_ANALYSIS_ERROR);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
            output.write(": heartbeat\r\n\r\nevent: progress\r\ndata: {\"step\":\"새 단계\",\r\ndata: \"message\":\"준비 중\"}\r\n\r\n"
                    .getBytes(StandardCharsets.UTF_8));
            output.flush();
            assertThat(first.get(3, TimeUnit.SECONDS)).isEqualTo(new Progress("새 단계", "준비 중"));
            assertThat(result.isDone()).isFalse();
            output.write("event: complete\ndata: {\"course\":{}}\n\n".getBytes(StandardCharsets.UTF_8));
            output.flush();
            assertThat(result.get(3, TimeUnit.SECONDS).has("course")).isTrue();
        }
    }

    @Test
    void 반복_단계와_개행_없는_마지막_블록을_읽는다() throws Exception {
        var events = new ArrayList<Progress>();
        String sse = """
                event: progress
                data: {"step":"NEW","message":"1"}

                event: progress
                data: {"step":"NEW","message":"2"}

                event: complete
                data: {"ok":true}""";
        var result = SseStreamParser.read(input(sse), events::add, e -> ErrorCode.AI_ANALYSIS_ERROR);
        assertThat(result.get("ok").asBoolean()).isTrue();
        assertThat(events).containsExactly(new Progress("NEW", "1"), new Progress("NEW", "2"));
    }

    @Test
    void 완료_없는_EOF와_error는_실패다() {
        assertThatThrownBy(() -> SseStreamParser.read(input(":keepalive\n"), p -> {}, e -> ErrorCode.INTERNAL_ERROR))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> SseStreamParser.read(input("event: error\ndata: {}\n\n"), p -> {},
                e -> ErrorCode.AI_ANALYSIS_ERROR)).isInstanceOf(BusinessException.class);
    }

    private static ByteArrayInputStream input(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
