package com.soma.yeolo.global.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.soma.yeolo.global.response.ApiResponse;
import java.lang.reflect.Method;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void 매핑되지_않은_경로는_500이_아니라_404_봉투로_응답한다() {
        NoResourceFoundException e =
                new NoResourceFoundException(HttpMethod.POST, "api/auth/unknown", null);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/unknown");

        ResponseEntity<ApiResponse<Void>> response =
                handler.handleNoResource(e, request, new MockHttpServletResponse());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(404);
        assertThat(response.getBody().message()).isEqualTo("요청한 리소스를 찾을 수 없습니다.");
        assertThat(response.getBody().data()).isNull();
    }

    /**
     * 경로 변수의 타입 변환 실패는 catch-all에 걸리면 500이 된다. 잘못된 입력은 장애가 아니므로
     * 명세의 400으로 내려가는지, 메시지가 어느 값이 문제인지 알려주는지 확인한다
     * (API-COURSE-2: "잘못된 courseId").
     */
    @Test
    void 경로_변수_형식_오류는_500이_아니라_400_봉투로_응답한다() {
        MethodArgumentTypeMismatchException e = new MethodArgumentTypeMismatchException(
                "not-a-uuid", UUID.class, "courseId", null, new IllegalArgumentException());

        ResponseEntity<ApiResponse<Void>> response =
                handler.handleTypeMismatch(e, new MockHttpServletRequest(), new MockHttpServletResponse());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(400);
        assertThat(response.getBody().message()).isEqualTo("잘못된 courseId 입니다.");
        assertThat(response.getBody().data()).isNull();
    }

    /**
     * SSE 응답은 Content-Type이 {@code text/event-stream}으로 고정돼 있어 JSON 봉투를 쓸 컨버터가
     * 없다. 이 예외들이 catch-all에 걸리면 {@code HttpMessageNotWritableException} 500이 되므로,
     * 본문을 쓰지 않는 {@code void} 핸들러로 따로 받는지 확인한다.
     */
    @Test
    void 비동기_응답_불가_예외는_본문_없는_핸들러가_받는다() throws Exception {
        Method handler = GlobalExceptionHandler.class
                .getMethod("handleAsyncRequestUnusable", Exception.class);

        assertThat(handler.getReturnType()).isEqualTo(void.class);
        assertThat(handler.getAnnotation(ExceptionHandler.class).value())
                .containsExactlyInAnyOrder(
                        AsyncRequestNotUsableException.class, AsyncRequestTimeoutException.class);

        // 예외를 넘겨도 아무것도 던지지 않고 로그만 남긴다.
        handler.invoke(new GlobalExceptionHandler(),
                new AsyncRequestNotUsableException("Response not usable after response errors."));
    }

    @Test
    void 비즈니스_예외는_ErrorCode의_상태와_메시지를_그대로_내보낸다() {
        ResponseEntity<ApiResponse<ErrorCode.SessionDetails>> response =
                handler.handleBusiness(new BusinessException(ErrorCode.INVALID_REQUEST),
                        new MockHttpServletRequest(), new MockHttpServletResponse());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(400);
        assertThat(response.getBody().message()).isEqualTo(ErrorCode.INVALID_REQUEST.getMessage());
    }

    /** #107: 봉투는 요청 Accept 와 무관하게 JSON 으로 고정된다. */
    @Test
    void 봉투의_Content_Type은_JSON으로_고정된다() {
        ResponseEntity<ApiResponse<ErrorCode.SessionDetails>> response =
                handler.handleBusiness(new BusinessException(ErrorCode.INVALID_REQUEST),
                        new MockHttpServletRequest(), new MockHttpServletResponse());

        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    /** 열린 SSE 스트림(커밋된 응답)에는 JSON 을 덧붙이지 않는다 — 본문 없이 끝낸다. */
    @Test
    void 응답이_이미_커밋됐으면_봉투를_쓰지_않는다() {
        MockHttpServletResponse committed = new MockHttpServletResponse();
        committed.setCommitted(true);

        assertThat(handler.handleUnexpected(
                new IllegalStateException("emitter callback"), new MockHttpServletRequest(), committed)).isNull();
        assertThat(handler.handleBusiness(new BusinessException(ErrorCode.INTERNAL_ERROR),
                new MockHttpServletRequest(), committed)).isNull();
    }
}
