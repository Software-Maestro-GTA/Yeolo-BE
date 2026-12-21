package com.soma.yeolo.tasteprofile.domain;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * API-AI-1의 location. 확인된 시설명과 유형을 쓰고, 모호하면 주소와 행정구역 유형만 사용한다.
 * 주소 유형이 없어도 방문 시각과 장소 분포는 분석할 수 있다.
 */
public record GeoLocation(
        String country,
        String city,
        String region,
        String district,
        String placeName,
        List<String> placeTypes
) {
    // AI의 behavior_statistics에서 방문 집계 전에 제외하는 미상 주소들.
    private static final Set<String> UNKNOWN_PLACES = Set.of(
            "unknown", "unknown place", "unknown_place", "알 수 없음", "미상", "미확인", "n/a", "null", "none");

    public GeoLocation {
        placeTypes = placeTypes == null ? List.of() : List.copyOf(placeTypes);
    }

    public boolean isAnalyzable() {
        return isPresent(country) && isPresent(city) && isPresent(region) && isPresent(district)
                && isPresent(placeName) && !UNKNOWN_PLACES.contains(placeName.strip().toLowerCase(Locale.ROOT));
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }
}
