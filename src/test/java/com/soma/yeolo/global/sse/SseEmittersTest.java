package com.soma.yeolo.global.sse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.soma.yeolo.global.exception.GlobalExceptionHandler;
import java.io.IOException;
import java.net.SocketException;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.SseEventBuilder;

@ExtendWith(MockitoExtension.class)
class SseEmittersTest {

    @Mock
    private SseEmitter emitter;

    private final Logger logger = (Logger) LoggerFactory.getLogger(SseEmitters.class);
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();
    private final Level original = logger.getLevel();

    @BeforeEach
    void capture() {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
        events.start();
        logger.setLevel(Level.DEBUG);
        logger.addAppender(events);
    }

    @AfterEach
    void stopCapture() {
        RequestContextHolder.resetRequestAttributes();
        logger.detachAppender(events);
        logger.setLevel(original);
        events.stop();
    }

    @Test
    void 진행_중_서블릿의_클라이언트_종료_통지는_장애로_집계하지_않는다() {
        SseEmitters.registerCallbacks(emitter, "COURSE_GENERATION");

        errorCallback().accept(new AsyncRequestNotUsableException(
                "Servlet container error notification for disconnected client", new IOException("Broken pipe")));

        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.INFO);
            assertThat(event.getFormattedMessage()).contains("event=sse_client_disconnect",
                    "stream=COURSE_GENERATION", "phase=active").doesNotContain("userId", "Broken pipe");
        });
    }

    @Test
    void 원인이_확인되지_않은_전송_오류를_숨기거나_오류_원문을_남기지_않는다() {
        SseEmitters.registerCallbacks(emitter, "TASTE_ANALYSIS");
        errorCallback().accept(new IOException("private input"));

        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage()).contains("event=sse_failure", "exception=IOException")
                    .doesNotContain("private input", "userId");
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"complete", "error"})
    void 최종_결과_전송_중_연결이_끊기면_재디스패치해도_DEBUG_한_건만_기록한다(String event) throws Exception {
        var stream = new SseStream(emitter, "COURSE_GENERATION");
        var error = new AsyncRequestNotUsableException("Servlet container error notification for disconnected client");
        doThrow(error).when(emitter).send(any(SseEventBuilder.class));

        assertThat(stream.send(event, "payload")).isFalse();
        errorCallback().accept(error);
        new GlobalExceptionHandler().handleAsyncRequestUnusable(error);

        assertThat(events.list).singleElement().satisfies(entry -> {
            assertThat(entry.getLevel()).isEqualTo(Level.DEBUG);
            assertThat(entry.getFormattedMessage()).contains("event=sse_client_disconnect", "phase=terminal");
        });
        verify(emitter, never()).complete();
    }

    @Test
    void 최종_전송이_끝난_응답의_소켓_종료는_재디스패치에서도_500을_기록하지_않는다() {
        var stream = new SseStream(emitter, "COURSE_GENERATION");
        assertThat(stream.send("complete", "payload")).isTrue();
        stream.complete();
        var error = new SocketException("Broken pipe");
        var response = new MockHttpServletResponse();
        response.setCommitted(true);
        var handler = new GlobalExceptionHandler();
        assertThat(handler.handleUnexpected(error, new MockHttpServletRequest(), response)).isNull();
        errorCallback().accept(error);

        assertThat(events.list).singleElement().satisfies(entry -> {
            assertThat(entry.getLevel()).isEqualTo(Level.DEBUG);
            assertThat(entry.getFormattedMessage()).contains("event=sse_client_disconnect", "phase=terminal");
        });
        assertThat(response.getContentAsByteArray()).isEmpty();
    }

    @Test
    void 구독이_없는_비동기_서버_오류는_SSE_이탈로_간주하지_않는다() {
        var error = new AsyncRequestNotUsableException("private input");
        new GlobalExceptionHandler().handleAsyncRequestUnusable(error);
        assertThat(events.list).singleElement().satisfies(entry -> {
            assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
            assertThat(entry.getFormattedMessage()).doesNotContain("sse_client_disconnect", "private input");
        });
    }

    @Test
    void 최종_전송_이후의_실제_서버_오류까지_이탈로_처리하지_않는다() {
        var stream = new SseStream(emitter, "TASTE_ANALYSIS");
        assertThat(stream.send("complete", "payload")).isTrue();
        var error = new AsyncRequestNotUsableException("write failed", new IOException("unexpected"));
        errorCallback().accept(error);
        new GlobalExceptionHandler().handleAsyncRequestUnusable(error);
        assertThat(events.list).singleElement().satisfies(entry -> {
            assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
            assertThat(entry.getFormattedMessage()).contains("event=sse_failure", "stream=TASTE_ANALYSIS");
        });
    }

    @Test
    void 하트비트_전송_중_원격_연결_종료를_구분하고_별개_서버_오류는_유지한다() throws Exception {
        var stream = new SseStream(emitter, "TASTE_ANALYSIS");
        doThrow(new AsyncRequestNotUsableException("write failed", new SocketException("Connection reset by peer")))
                .when(emitter).send(any(SseEventBuilder.class));
        assertThat(stream.sendHeartbeat()).isFalse();
        errorCallback().accept(new IllegalStateException("upstream failure", new IOException("Broken pipe")));
        assertThat(events.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.INFO, Level.ERROR);
    }

    @Test
    void 에러_콜백은_complete를_부르지_않는다() {
        SseEmitters.registerCallbacks(emitter, "taste-profile");

        errorCallback().accept(new IllegalStateException("Broken pipe"));

        // 이 시점의 complete()는 AsyncRequestNotUsableException을 던지고, 그 예외가 서블릿
        // 에러 디스패치를 타고 전역 핸들러까지 올라가 500이 된다.
        verify(emitter, never()).complete();
    }

    @Test
    void 타임아웃_콜백은_스트림을_정상_종료한다() {
        SseEmitters.registerCallbacks(emitter, "course");

        timeoutCallback().run();
        new GlobalExceptionHandler().handleAsyncRequestUnusable(new AsyncRequestTimeoutException());

        verify(emitter, times(1)).complete();
        assertThat(events.list).singleElement().satisfies(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("event=sse_timeout");
        });
    }

    @Test
    void 타임아웃_콜백의_complete가_실패해도_예외를_던지지_않는다() {
        // AsyncRequestNotUsableException은 checked라 doThrow로는 스텁이 안 된다.
        // (Spring도 complete() 선언과 무관하게 이 예외를 흘려보낸다.)
        doAnswer(invocation -> {
            throw new AsyncRequestNotUsableException("Response not usable after response errors.");
        }).when(emitter).complete();
        SseEmitters.registerCallbacks(emitter, "course");

        timeoutCallback().run();
        assertThat(events.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN);
    }

    private Consumer<Throwable> errorCallback() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Consumer<Throwable>> captor = ArgumentCaptor.forClass(Consumer.class);
        verify(emitter).onError(captor.capture());
        return captor.getValue();
    }

    private Runnable timeoutCallback() {
        ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);
        verify(emitter).onTimeout(captor.capture());
        return captor.getValue();
    }

    @Test
    void 완료_콜백도_함께_등록한다() {
        SseEmitters.registerCallbacks(emitter, "course");

        verify(emitter).onCompletion(any(Runnable.class));
    }
}
