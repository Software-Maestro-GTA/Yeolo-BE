package com.soma.yeolo.tasteprofile.client;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Google Reverse Geocoding 설정. API 키는 커밋 금지 — 환경변수/로컬 설정으로 주입한다.
 *
 * @param apiKey          Google Maps API 키
 * @param geocodeUrl      Reverse Geocoding 엔드포인트 URL (행정구역 추출)
 * @param language        결과 언어 (예: ko)
 * @param cacheGridDecimals 캐시 키의 좌표 소수 자릿수(3~7). 기본 4자리면 위도 약 11m.
 * @param cacheMaxSize    격자 칸→위치 결과 캐시의 최대 항목 수(LRU, 1 이상).
 * @param addressDescriptorsEnabled 주변 시설을 함께 요청한다. 끄면 기본 results만 사용한다.
 * @param maxConcurrencyPerJob 사진 분석 1건의 동시 조회 상한.
 * @param maxConcurrencyGlobal 서버 인스턴스 내 동시 Google 조회 상한.
 */
@ConfigurationProperties(prefix = "geocode.google")
public record GoogleGeocodeProperties(
        String apiKey,
        String geocodeUrl,
        String language,
        @DefaultValue("4") int cacheGridDecimals,
        @DefaultValue("4096") int cacheMaxSize,
        @DefaultValue("true") boolean addressDescriptorsEnabled,
        @DefaultValue("4") int maxConcurrencyPerJob,
        @DefaultValue("16") int maxConcurrencyGlobal
) {
    public GoogleGeocodeProperties {
        if (maxConcurrencyPerJob < 1 || maxConcurrencyPerJob > 4 || maxConcurrencyGlobal < 1) {
            throw new IllegalArgumentException("Google geocoding concurrency must be 1–4 per job and positive globally");
        }
    }
}
