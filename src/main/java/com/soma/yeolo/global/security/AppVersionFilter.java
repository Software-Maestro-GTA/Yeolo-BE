package com.soma.yeolo.global.security;

import static org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.pathPattern;

import com.soma.yeolo.global.exception.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Pattern;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/** JWT 검증, OAuth 호출, SSE 작업 등록 전에 앱의 최소 지원 버전을 확인한다. */
public final class AppVersionFilter extends OncePerRequestFilter {
    private static final RequestMatcher API = pathPattern("/api/**");
    private static final RequestMatcher PREVIEW = pathPattern(HttpMethod.GET, "/api/share-links/*");
    private static final RequestMatcher IMAGE = pathPattern(HttpMethod.GET, "/api/profile-images/*/*");

    private final Version ios;
    private final Version android;

    public AppVersionFilter(String ios, String android) {
        this.ios = Version.required("APP_MIN_VERSION_IOS", ios);
        this.android = Version.required("APP_MIN_VERSION_ANDROID", android);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !API.matches(request) || HttpMethod.OPTIONS.matches(request.getMethod())
                || PREVIEW.matches(request) || IMAGE.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String platform = request.getHeader("X-Client-Platform");
        String header = request.getHeader("X-App-Version");
        Version minimum = switch (platform) {
            case "web" -> null;
            case "ios" -> ios;
            case "android" -> android;
            // 플랫폼을 보내지 않는 이전 앱은 양쪽에서 모두 지원이 끝난 버전만 차단한다.
            case null, default -> header == null ? null : (ios.compareTo(android) <= 0 ? ios : android);
        };
        if (minimum != null) {
            Version current = Version.parse(header);
            if (current == null || current.compareTo(minimum) < 0) {
                SecurityErrorWriter.write(response, ErrorCode.APP_UPDATE_REQUIRED);
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private record Version(int major, int minor, int patch) implements Comparable<Version> {
        private static final Pattern FORMAT = Pattern.compile("([0-9]{1,9})[.]([0-9]{1,9})[.]([0-9]{1,9})");

        static Version parse(String raw) {
            if (raw == null) return null;
            var match = FORMAT.matcher(raw);
            if (!match.matches()) return null;
            return new Version(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(2)),
                    Integer.parseInt(match.group(3)));
        }

        static Version required(String name, String raw) {
            Version version = parse(raw);
            if (version == null) throw new IllegalArgumentException(name + " must be major.minor.patch");
            return version;
        }

        @Override
        public int compareTo(Version other) {
            int result = Integer.compare(major, other.major);
            if (result == 0) result = Integer.compare(minor, other.minor);
            return result == 0 ? Integer.compare(patch, other.patch) : result;
        }
    }
}
