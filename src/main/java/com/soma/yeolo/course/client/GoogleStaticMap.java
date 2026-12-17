package com.soma.yeolo.course.client;

import com.soma.yeolo.course.dto.Itinerary.Stop;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 상세 조회 전용 Maps Static API 서명 URL. 좌표 조회와 이미지 다운로드를 하지 않는다. */
@Slf4j
@Component
public final class GoogleStaticMap {
    private static final String HOST = "https://maps.googleapis.com";
    private static final String PATH = "/maps/api/staticmap?size=640x320&scale=2&language=ko";
    private static final String HMAC = "HmacSHA1"; // Google Maps URL 서명 규격
    // Place ID로 위치를 지정하면 요청당 최대 15곳, 마커 라벨은 한 글자만 허용된다.
    private static final int MAX_MARKERS = 15;
    private static final String LABELS = "123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final Pattern URL_TOKEN = Pattern.compile("[a-zA-Z0-9_-]+");
    private static final Pattern LEGACY_UUID = Pattern.compile("(?i)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private final String apiKey;
    private final SecretKeySpec key;

    public GoogleStaticMap(@Value("${course.static-map.api-key:}") String apiKey,
                           @Value("${course.static-map.signing-secret:}") String secret) {
        this.apiKey = apiKey.strip();
        this.key = signingKey(secret.strip());
    }

    private SecretKeySpec signingKey(String secret) {
        if (apiKey.isEmpty() && secret.isEmpty()) return null;
        if (URL_TOKEN.matcher(apiKey).matches() && !secret.isEmpty()) {
            try {
                return new SecretKeySpec(Base64.getUrlDecoder().decode(secret), HMAC);
            } catch (IllegalArgumentException ignored) {
                // 설정 오류가 있어도 코스 상세와 나머지 API는 계속 제공한다.
            }
        }
        log.warn("코스 정적 지도 전용 키 또는 서명 설정을 확인하세요. 지도 URL을 생략합니다.");
        return null;
    }

    /** 공항을 제외한 방문지를 일정의 원래 번호로 표시할 수 있을 때만 서명한다. */
    public String urlFor(List<Stop> stops) {
        if (key == null || stops == null || stops.isEmpty()) return null;
        for (Stop stop : stops) {
            if (stop == null || stop.sequence() == null || stop.place() == null) return null;
        }
        var ordered = stops.stream().sorted(Comparator.comparingInt(Stop::sequence)).toList();
        var path = new StringBuilder(PATH);
        int markerCount = 0;
        for (int i = 0; i < ordered.size(); i++) {
            Stop stop = ordered.get(i);
            if (stop.sequence() != i + 1) return null;
            String category = Objects.toString(stop.place().category(), "").strip();
            if ("AIRPORT".equalsIgnoreCase(category) || "공항".equals(category)) continue;
            if (++markerCount > MAX_MARKERS || i >= LABELS.length()) return null;
            String id = stop.place().placeId();
            if (id == null || !URL_TOKEN.matcher(id).matches() || LEGACY_UUID.matcher(id).matches()) return null;
            // 마커 구분자까지 인코딩한 최종 경로와 쿼리에 서명한다.
            path.append("&markers=label%3A").append(LABELS.charAt(i))
                    .append("%7Cplace_id%3A").append(id);
        }
        if (markerCount == 0) return null;
        path.append("&key=").append(apiKey);
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(key);
            byte[] signature = mac.doFinal(path.toString().getBytes(StandardCharsets.UTF_8));
            String url = HOST + path + "&signature=" + Base64.getUrlEncoder().encodeToString(signature);
            return url.length() <= 16_384 ? url : null;
        } catch (GeneralSecurityException e) {
            log.warn("코스 정적 지도 URL 서명에 실패했습니다.");
            return null;
        }
    }
}
