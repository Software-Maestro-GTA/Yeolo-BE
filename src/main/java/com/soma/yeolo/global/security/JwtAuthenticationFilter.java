package com.soma.yeolo.global.security;

import com.soma.yeolo.global.exception.ErrorCode;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Bearer Access Token을 검증하고 사용자 식별자(UUID)를 인증 주체로 SecurityContext에 채운다.
 * 토큰이 없거나 유효하지 않으면 컨텍스트를 비운 채 통과시키고, 최종 인가 판단은
 * SecurityFilterChain + {@link RestAuthenticationEntryPoint}에 위임한다. (docs/architecture.md 3)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenProvider jwtTokenProvider;
    private final ActiveSessionChecker sessions;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String token = resolveToken(request);
        if (token != null && SecurityContextHolder.getContext().getAuthentication() == null) {
            SessionIdentity session = parseAccessToken(request, token);
            if (session != null && sessions.isActive(session)) {
                // 기존 컨트롤러의 @AuthenticationPrincipal UUID 계약은 그대로 유지한다.
                var authentication = new UsernamePasswordAuthenticationToken(session.userId(), null, List.of());
                authentication.setDetails(session);
                SecurityContextHolder.getContext().setAuthentication(authentication);
            } else if (session != null) {
                request.setAttribute(RestAuthenticationEntryPoint.FAILURE, sessions.inactiveReason(session));
            }
        }
        filterChain.doFilter(request, response);
    }

    private SessionIdentity parseAccessToken(HttpServletRequest request, String token) {
        try {
            return jwtTokenProvider.parseAccessToken(token);
        } catch (ExpiredJwtException expired) {
            request.setAttribute(RestAuthenticationEntryPoint.FAILURE, ErrorCode.ACCESS_TOKEN_EXPIRED);
            return null;
        } catch (JwtException | IllegalArgumentException e) {
            // 인증 실패는 SecurityFilterChain이 처리한다. 토큰이나 클레임은 로그에 남기지 않는다.
            log.debug("Invalid access token");
            return null;
        }
    }

    private String resolveToken(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (StringUtils.hasText(header) && header.startsWith(BEARER_PREFIX)) {
            return header.substring(BEARER_PREFIX.length()).trim();
        }
        return null;
    }
}
