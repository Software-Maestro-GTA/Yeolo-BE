package com.soma.yeolo.global.logging;

import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.exception.GlobalExceptionHandler;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 모든 HTTP 요청의 진입과 처리 결과를 한 줄씩 남기는 기본 접근 로그 필터.
 * "요청이 들어왔다 / 이렇게 처리됐다(상태코드·소요시간)"를 확인할 수 있게 한다.
 * 요청마다 짧은 요청 ID를 발급해 진입/완료 두 줄을 짝지을 수 있게 한다.
 * 상태코드에 따라 로그 레벨을 달리한다: 5xx=error, 4xx=warn, 그 외=info.
 *
 * <p>4xx·5xx 완료 로그에는 수집기·Discord 요약에서 "어디서·어떤 API로·왜" 실패했는지 추적할 수 있도록
 * 정규화된 경로 패턴({@code route}), 출처({@code client}, {@code origin}, {@code app}), 세부 사유
 * ({@code reason}, {@code detail})와 서버 예외 위치({@code error}, {@code at})를 함께 남긴다.
 * 요청 본문·쿼리·토큰·예외 메시지 원문은 포함하지 않는다.
 *
 * <p>앱이 보내는 {@code X-App-Version}(2026-11 명세 개정으로 FE→BE 전 API 의 공통 헤더)은 진입 로그에 함께
 * 남긴다 — 장애 재현 시 "어느 앱 버전이 보낸 요청인가"를 가르기 위해서다. 지원 여부는 AppVersionFilter가 판정한다. 값은 로그 한 줄에
 * 들어가므로 길이를 자르고 허용 문자(문자·숫자·{@code . _ + ( ) -}·공백) 밖은 지운다 — 금지 목록(제어 문자)
 * 방식은 유니코드 줄 구분자(U+2028, NEL)를 놓쳐 가짜 로그 줄을 만들 수 있다(로그 인젝션 방지).
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestLoggingFilter extends OncePerRequestFilter {

    private static final String MDC_REQUEST_ID = "requestId";
    private static final String CLIENT_ERROR = RequestLoggingFilter.class.getName() + ".clientError";
    private static final String CLIENT_ERROR_DETAIL = RequestLoggingFilter.class.getName() + ".clientErrorDetail";
    private static final String SERVER_ERROR = RequestLoggingFilter.class.getName() + ".serverError";
    static final String APP_VERSION_HEADER = "X-App-Version";
    static final String CLIENT_PLATFORM_HEADER = "X-Client-Platform";
    private static final String APP_PACKAGE_PREFIX = "com.soma.yeolo.";
    private static final Set<String> EXCLUDED_FRAME_CLASSES = Set.of(
            GlobalExceptionHandler.class.getName(),
            RequestLoggingFilter.class.getName()
    );
    private static final Set<String> ALLOWED_PLATFORMS = Set.of("ios", "android", "web");
    private static final Set<String> KNOWN_ORIGINS = Set.of(
            "www.yeolo.app",
            "yeolo.app",
            "api.yeolo.app",
            "yeolo.vercel.app"
    );
    private static final int APP_VERSION_MAX_LENGTH = 32;
    private static final int DETAIL_MAX_LENGTH = 48;
    private static final int ROUTE_MAX_LENGTH = 80;
    private static final int ERROR_NAME_MAX_LENGTH = 64;
    private static final int LOCATION_MAX_LENGTH = 80;
    private static final int MAX_CAUSE_DEPTH = 8;
    /** 허용 문자 밖(공백 포함)은 연속 구간마다 공백 하나로 — 한 번의 치환으로 정리와 공백 축약을 같이 한다. 매번 컴파일하지 않는다. */
    private static final Pattern APP_VERSION_NOISE = Pattern.compile("[^\\p{L}\\p{N}._+()-]+");
    private static final Pattern REASON_TOKEN = Pattern.compile("[A-Z0-9_]{1,64}");
    private static final Pattern DETAIL_NOISE = Pattern.compile("[^A-Za-z0-9_.-]+");
    private static final Pattern ROUTE_NOISE = Pattern.compile("[^A-Za-z0-9/_{}.-]+");
    private static final Pattern SEGMENT_NOISE = Pattern.compile("[^A-Za-z0-9._-]+");
    private static final Pattern ERROR_NAME_NOISE = Pattern.compile("[^A-Za-z0-9_$]+");
    private static final Pattern LOCATION_NOISE = Pattern.compile("[^A-Za-z0-9_.$:-]+");
    private static final Pattern HOST_ALLOWED = Pattern.compile("[a-z0-9.-]{1,64}");
    private static final Pattern UUID_SEGMENT = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern NUMERIC_SEGMENT = Pattern.compile("[0-9]+");

    private record ClientError(String reason, String detail) {}

    private record ServerError(String reason, String error, String location) {}

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        MDC.put(MDC_REQUEST_ID, newRequestId());
        String method = request.getMethod();
        // 쿼리에는 인증 코드 등 민감한 값이 포함될 수 있다.
        String path = request.getRequestURI();
        long start = System.nanoTime();

        String appVersion = appVersion(request);
        if (appVersion == null) {
            log.info("--> {} {}", method, path);
        } else {
            log.info("--> {} {} app={}", method, path, appVersion);
        }
        Throwable unhandled = null;
        try {
            filterChain.doFilter(request, response);
        } catch (Throwable t) {
            unhandled = t;
            recordServerError(request, t);
            throw t;
        } finally {
            long tookMs = (System.nanoTime() - start) / 1_000_000;
            int status = response.getStatus();
            if (unhandled != null && status < 500) {
                status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
            }
            logCompletion(request, method, path, status, tookMs);
            MDC.remove(MDC_REQUEST_ID);
        }
    }

    /** 요청별 최종 거절 사유만 보관한다. 공개 API가 무시한 토큰 검증 실패와 구분한다. */
    public static void recordClientError(HttpServletRequest request, ErrorCode code) {
        if (request == null || code == null) {
            return;
        }
        request.setAttribute(CLIENT_ERROR, code);
    }

    /**
     * ErrorCode 외 4xx 거절 사유(헤더 누락, 필드 검증 실패, 미매핑 API 등)와 안전한 식별자(필드·헤더명)를 기록한다.
     * 사용자 입력값 원문은 전달하지 않는다.
     */
    public static void recordClientError(HttpServletRequest request, String reason, String detail) {
        if (request == null || reason == null || !REASON_TOKEN.matcher(reason).matches()) {
            return;
        }
        request.setAttribute(CLIENT_ERROR_DETAIL, new ClientError(reason, sanitizeDetail(detail)));
    }

    /** 5xx 처리 중 발생한 예외의 클래스명과 앱 코드 발생 위치를 완료 로그용으로 보관한다. */
    public static void recordServerError(HttpServletRequest request, Throwable error) {
        recordServerError(request, null, error);
    }

    /** 5xx BusinessException 또는 일반 예외의 사유 코드·예외 클래스명·앱 코드 위치를 보관한다. */
    public static void recordServerError(HttpServletRequest request, ErrorCode code, Throwable error) {
        if (request == null || (code == null && error == null)) {
            return;
        }
        String reason = code != null ? code.name() : null;
        String errorName = errorName(error);
        String location = extractAppFrame(error);
        request.setAttribute(SERVER_ERROR, new ServerError(reason, errorName, location));
    }

    private void logCompletion(HttpServletRequest request, String method, String path, int status, long tookMs) {
        if (status >= 500) {
            StringBuilder line = new StringBuilder();
            line.append("<-- ").append(method).append(' ').append(path)
                    .append(' ').append(status).append(" (").append(tookMs).append("ms)");
            ServerError serverError = request.getAttribute(SERVER_ERROR) instanceof ServerError se ? se : null;
            appendField(line, "route", route(request, null));
            if (serverError != null) {
                appendField(line, "reason", serverError.reason());
                appendField(line, "error", serverError.error());
                appendField(line, "at", serverError.location());
            }
            appendClientContext(line, request);
            log.error("{}", line);
        } else if (status >= 400) {
            String reason = clientReason(request, status);
            StringBuilder line = new StringBuilder();
            line.append("<-- ").append(method).append(' ').append(path)
                    .append(' ').append(status).append(" (").append(tookMs).append("ms)")
                    .append(" reason=").append(reason);
            appendField(line, "detail", clientDetail(request, status));
            appendField(line, "route", route(request, reason));
            appendClientContext(line, request);
            log.warn("{}", line);
        } else {
            log.info("<-- {} {} {} ({}ms)", method, path, status, tookMs);
        }
    }

    /** 헬스 프로브(k8s readiness/liveness)는 초당 다수 호출되어 로그를 오염시키므로 제외한다. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/actuator/health");
    }

    private static void appendClientContext(StringBuilder line, HttpServletRequest request) {
        appendField(line, "client", clientPlatform(request));
        appendField(line, "origin", clientOrigin(request));
        appendField(line, "app", appToken(request));
    }

    private static void appendField(StringBuilder line, String key, String value) {
        if (value != null && !value.isEmpty()) {
            line.append(' ').append(key).append('=').append(value);
        }
    }

    private static String clientReason(HttpServletRequest request, int status) {
        if (status == 429) return "RATE_LIMITED";
        if (request.getAttribute(CLIENT_ERROR) instanceof ErrorCode code && code.getHttpStatus().value() == status) {
            if (code == ErrorCode.INVALID_CLIENT_PLATFORM) {
                String platform = request.getHeader(CLIENT_PLATFORM_HEADER);
                if (platform == null || platform.isBlank()) return "MISSING_CLIENT_PLATFORM";
            }
            return code.name();
        }
        if (request.getAttribute(CLIENT_ERROR_DETAIL) instanceof ClientError detail) {
            return detail.reason();
        }
        return switch (status) {
            case 400 -> "INVALID_REQUEST";
            case 401 -> "UNAUTHORIZED";
            case 403 -> "FORBIDDEN";
            case 404 -> "RESOURCE_NOT_FOUND";
            case 405 -> "METHOD_NOT_ALLOWED";
            case 426 -> "APP_UPDATE_REQUIRED";
            default -> "OTHER_4XX";
        };
    }

    private static String clientDetail(HttpServletRequest request, int status) {
        if (status == 429 && request.getAttribute(CLIENT_ERROR) instanceof ErrorCode code) {
            return code.name();
        }
        if (request.getAttribute(CLIENT_ERROR_DETAIL) instanceof ClientError detail) {
            return detail.detail();
        }
        return null;
    }

    /**
     * Spring MVC 매칭 패턴({@code /api/courses/{courseId}})을 우선 사용하고, 미매핑·필터 차단 요청은
     * ID·토큰 세그먼트를 치환해 정규화한다. 비-API 스캔 경로는 {@code /other}로 묶는다.
     */
    static String route(HttpServletRequest request, String reason) {
        if ("UNMAPPED_OTHER".equals(reason)) {
            return "/other";
        }
        if (!"UNMAPPED_API".equals(reason)) {
            Object attr = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            String pattern = attr == null ? null : attr.toString();
            if (pattern != null && !pattern.isBlank() && !pattern.contains("*")) {
                String cleaned = ROUTE_NOISE.matcher(pattern).replaceAll("");
                if (!cleaned.isEmpty()) {
                    return truncate(cleaned, ROUTE_MAX_LENGTH);
                }
            }
        }
        return normalizeApiPath(request.getRequestURI());
    }

    static String normalizeApiPath(String uri) {
        if (uri == null || uri.isBlank()) {
            return "/other";
        }
        if (!uri.equals("/api") && !uri.startsWith("/api/")) {
            return "/other";
        }
        String[] segments = uri.split("/");
        StringBuilder normalized = new StringBuilder();
        for (int i = 1; i < segments.length; i++) {
            String segment = segments[i];
            if (segment.isEmpty()) {
                continue;
            }
            String mapped;
            if (i == 3 && segments.length > 2 && "share-links".equals(segments[2])) {
                mapped = "{shareToken}";
            } else if ((i == 3 || i == 4) && segments.length > 2 && "profile-images".equals(segments[2])) {
                mapped = "{id}";
            } else if (UUID_SEGMENT.matcher(segment).matches() || NUMERIC_SEGMENT.matcher(segment).matches()) {
                mapped = "{id}";
            } else if (segment.length() > 32) {
                mapped = "{token}";
            } else {
                String cleaned = SEGMENT_NOISE.matcher(segment).replaceAll("");
                mapped = cleaned.isEmpty() ? "{invalid}" : cleaned;
            }
            normalized.append('/').append(mapped);
        }
        return normalized.isEmpty() ? "/api" : truncate(normalized.toString(), ROUTE_MAX_LENGTH);
    }

    /** 허용 플랫폼({@code ios}, {@code android}, {@code web})만 기록하고 그 외 값은 {@code invalid}로 대체한다. */
    static String clientPlatform(HttpServletRequest request) {
        String raw = request.getHeader(CLIENT_PLATFORM_HEADER);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return ALLOWED_PLATFORMS.contains(normalized) ? normalized : "invalid";
    }

    /** {@code Origin} 또는 {@code Referer}의 호스트만 허용 목록 기준으로 분류한다(경로·쿼리·임의 도메인 원문 제외). */
    static String clientOrigin(HttpServletRequest request) {
        String host = extractHost(request.getHeader("Origin"));
        if (host == null) {
            host = extractHost(request.getHeader("Referer"));
        }
        if (host == null) {
            return null;
        }
        if (KNOWN_ORIGINS.contains(host)) {
            return host;
        }
        if ("localhost".equals(host) || "127.0.0.1".equals(host)) {
            return "localhost";
        }
        if (host.endsWith(".vercel.app") && host.contains("yeolo") && HOST_ALLOWED.matcher(host).matches()) {
            return host;
        }
        return "external";
    }

    private static String extractHost(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(headerValue.trim());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null) {
                return null;
            }
            String lowerScheme = scheme.toLowerCase(Locale.ROOT);
            if (!"http".equals(lowerScheme) && !"https".equals(lowerScheme)) {
                return null;
            }
            return host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    static String extractAppFrame(Throwable error) {
        if (error == null) {
            return null;
        }
        StackTraceElement fallback = null;
        IdentityHashMap<Throwable, Boolean> seen = new IdentityHashMap<>();
        Throwable current = error;
        for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH && seen.put(current, Boolean.TRUE) == null; depth++) {
            StackTraceElement[] trace = current.getStackTrace();
            if (trace != null) {
                if (fallback == null && trace.length > 0) {
                    fallback = trace[0];
                }
                for (StackTraceElement frame : trace) {
                    String className = frame.getClassName();
                    if (className != null
                            && className.startsWith(APP_PACKAGE_PREFIX)
                            && !EXCLUDED_FRAME_CLASSES.contains(className)) {
                        return formatFrame(frame);
                    }
                }
            }
            current = current.getCause();
        }
        return fallback == null ? null : formatFrame(fallback);
    }

    private static String formatFrame(StackTraceElement frame) {
        String raw;
        String fileName = frame.getFileName();
        if (fileName != null && !fileName.isBlank() && frame.getLineNumber() > 0) {
            raw = fileName + ":" + frame.getLineNumber();
        } else {
            String className = frame.getClassName();
            int dot = className == null ? -1 : className.lastIndexOf('.');
            String simple = dot >= 0 ? className.substring(dot + 1) : (className == null ? "Unknown" : className);
            raw = simple + "." + frame.getMethodName();
        }
        String cleaned = LOCATION_NOISE.matcher(raw).replaceAll("");
        return cleaned.isEmpty() ? null : truncate(cleaned, LOCATION_MAX_LENGTH);
    }

    private static String errorName(Throwable error) {
        if (error == null) {
            return null;
        }
        String simple = error.getClass().getSimpleName();
        if (simple.isEmpty()) {
            String full = error.getClass().getName();
            int dot = full.lastIndexOf('.');
            simple = dot >= 0 ? full.substring(dot + 1) : full;
        }
        String cleaned = ERROR_NAME_NOISE.matcher(simple).replaceAll("");
        return cleaned.isEmpty() ? null : truncate(cleaned, ERROR_NAME_MAX_LENGTH);
    }

    static String sanitizeDetail(String detail) {
        if (detail == null || detail.isBlank()) {
            return null;
        }
        String cleaned = DETAIL_NOISE.matcher(detail.trim()).replaceAll("");
        return cleaned.isEmpty() ? null : truncate(cleaned, DETAIL_MAX_LENGTH);
    }

    private static String appToken(HttpServletRequest request) {
        String version = appVersion(request);
        return version == null ? null : version.replace(' ', '_');
    }

    private static String truncate(String value, int maxLength) {
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }

    /** 헤더가 없거나 비면 null. 로그용이므로 허용 문자 밖을 지우고 공백을 정리한 뒤 길이를 자른다. */
    static String appVersion(HttpServletRequest request) {
        String raw = request.getHeader(APP_VERSION_HEADER);
        if (raw == null) {
            return null;
        }
        String cleaned = APP_VERSION_NOISE.matcher(raw).replaceAll(" ").strip();
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > APP_VERSION_MAX_LENGTH ? cleaned.substring(0, APP_VERSION_MAX_LENGTH) : cleaned;
    }

    private String newRequestId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}
