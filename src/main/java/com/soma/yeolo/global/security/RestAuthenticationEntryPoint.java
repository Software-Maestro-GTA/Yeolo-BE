package com.soma.yeolo.global.security;

import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.logging.RequestLoggingFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

/** 공개 경로는 잘못된 토큰으로도 접근할 수 있도록 보호 경로에서만 거절 사유를 사용한다. */
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {
    static final String FAILURE = RestAuthenticationEntryPoint.class.getName() + ".failure";

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        var failure = (ErrorCode) request.getAttribute(FAILURE);
        ErrorCode code = failure == null ? ErrorCode.UNAUTHORIZED : failure;
        RequestLoggingFilter.recordClientError(request, code);
        SecurityErrorWriter.write(response, code);
    }
}
