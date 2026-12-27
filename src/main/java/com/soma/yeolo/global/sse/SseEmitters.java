package com.soma.yeolo.global.sse;

import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.util.DisconnectedClientHelper;

/** 한 구독에서 전송 실패, 서블릿 콜백, 비동기 재디스패치로 반복되는 같은 종료 신호를 한 번만 기록한다. */
@Slf4j
public final class SseEmitters {
    private static final String ATTRIBUTE = SseEmitters.class.getName();

    private final String stream;
    private volatile boolean terminal;
    private boolean disconnected;
    private boolean timedOut;
    private boolean failed;

    private SseEmitters(String stream) {
        this.stream = stream;
    }

    static SseEmitters registerCallbacks(SseEmitter emitter, String stream) {
        var signals = new SseEmitters(stream);
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null) {
            request.setAttribute(ATTRIBUTE, signals, RequestAttributes.SCOPE_REQUEST);
        }
        emitter.onTimeout(() -> {
            signals.timeout();
            try {
                emitter.complete();
            } catch (Exception e) {
                signals.error(e);
            }
        });
        // 에러 상태에서 complete()를 호출하면 이미 닫힌 응답에 다시 쓰게 된다.
        emitter.onError(signals::error);
        emitter.onCompletion(() -> log.debug("SSE completed stream={}", stream));
        return signals;
    }

    /** 서블릿에서 같은 요청을 예외로 다시 디스패치할 때 기존 구독의 기록을 재사용한다. */
    public static boolean reportIfStreaming(Exception error) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null && request.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST)
                instanceof SseEmitters signals) {
            signals.error(error);
            return true;
        }
        return false;
    }

    /** 구독 생성 전이나 SSE 이외의 비동기 요청도 원인 불명 오류를 이탈로 간주하지 않는다. */
    public static void reportAsyncError(Exception error) {
        if (reportIfStreaming(error)) return;
        if (error instanceof AsyncRequestTimeoutException) {
            log.warn("Async response timed out");
        } else if (isDisconnect(error)) {
            log.debug("Async client disconnected");
        } else {
            log.error("Async response failed exception={}", error.getClass().getSimpleName());
        }
    }

    void markTerminal() {
        terminal = true;
    }

    private synchronized void timeout() {
        if (!timedOut) {
            timedOut = true;
            log.warn("event=sse_timeout stream={}", stream);
        }
    }

    synchronized void error(Throwable error) {
        if (error instanceof AsyncRequestTimeoutException) {
            timeout();
        } else if (isDisconnect(error)) {
            if (disconnected || timedOut || failed) return;
            disconnected = true;
            boolean done = terminal;
            (done ? log.atDebug() : log.atInfo()).log(
                    "event=sse_client_disconnect stream={} phase={} exception={}",
                    stream, done ? "terminal" : "active", error.getClass().getSimpleName());
        } else if (!failed) {
            failed = true;
            log.error("event=sse_failure stream={} exception={}", stream, error.getClass().getSimpleName());
        }
    }

    private static boolean isDisconnect(Throwable error) {
        // Spring은 모든 AsyncRequestNotUsableException을 이탈로 분류한다.
        // 원인 불명의 응답 쓰기 실패는 숨기지 않고, 확인된 종료 신호만 제외한다.
        while (error instanceof AsyncRequestNotUsableException) {
            String message = error.getMessage();
            if (error.getCause() == null) {
                return "Servlet container error notification for disconnected client".equals(message)
                        || "Response not usable after async request completion.".equals(message)
                        || "Response not usable after response errors.".equals(message);
            }
            error = error.getCause();
        }
        if (error instanceof IOException) return DisconnectedClientHelper.isClientDisconnectedException(error);
        return error instanceof IllegalStateException && error.getMessage() != null
                && error.getMessage().startsWith("ResponseBodyEmitter has already completed");
    }
}
