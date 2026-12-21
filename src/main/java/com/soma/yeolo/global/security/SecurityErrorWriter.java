package com.soma.yeolo.global.security;

import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.response.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;

/** MVC에 도달하기 전의 오류도 SSE 요청을 포함해 공통 JSON 형식으로 응답한다. */
final class SecurityErrorWriter {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SecurityErrorWriter() {}

    static void write(HttpServletResponse response, ErrorCode error) throws IOException {
        int status = error.getHttpStatus().value();
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(JSON.writeValueAsString(
                new ApiResponse<>(status, error.getMessage(), error.sessionDetails())));
    }
}
