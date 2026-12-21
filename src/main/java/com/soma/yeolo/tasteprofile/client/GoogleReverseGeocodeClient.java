package com.soma.yeolo.tasteprofile.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.global.client.JobDeadline;
import com.soma.yeolo.global.client.LruCache;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.tasteprofile.domain.GeoLocation;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Google Reverse Geocoding으로 사진의 행정구역, 주소와 주변 시설을 한 번에 조회한다.
 * 같은 좌표 격자에서는 먼저 조회한 사진의 결과를 재사용한다. 불완전한 주소나 오류는 캐시하지 않는다.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "geocode.provider", havingValue = "google")
public class GoogleReverseGeocodeClient implements ReverseGeocodeClient {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final RestClient restClient;
    private final GoogleGeocodeProperties properties;
    /** 격자 칸의 좌표 소수 자릿수. */
    private final int gridDecimals;
    /** 격자 칸("위도,경도")→캐시 항목 LRU. 동시 접근을 위해 동기화 래핑되어 있다. */
    private final Map<String, GeoLocation> cache;
    private final Semaphore permits;
    private final Map<String, CountDownLatch> inFlight = new ConcurrentHashMap<>();

    public GoogleReverseGeocodeClient(@Qualifier("restClient") RestClient restClient,
                                      GoogleGeocodeProperties properties) {
        this.restClient = restClient;
        this.properties = properties;
        int decimals = properties.cacheGridDecimals();
        // 3자리 미만이면 칸이 1km 이상이라 칸 안 사진이 서로 다른 장소를 찍은 것이 되어 "한 칸 = 한 답" 근사가
        // 깨지고, 8자리 이상이면 1cm 아래라 캐시가 적중할 일이 없다.
        if (decimals < 3 || decimals > 7) {
            throw new IllegalArgumentException(
                    "geocode.google.cache-grid-decimals must be between 3 and 7, but was " + decimals);
        }

        this.gridDecimals = decimals;
        this.permits = new Semaphore(properties.maxConcurrencyGlobal(), true);
        this.cache = LruCache.newSynchronized(properties.cacheMaxSize(), "geocode.google.cache-max-size");
    }

    @Override
    public Optional<Batch> batch(Runnable beforeLookup) {
        return Optional.of(new GoogleBatch(beforeLookup));
    }

    @Override
    public GeoLocation reverseGeocode(double latitude, double longitude) {
        return reverseGeocode(latitude, longitude, JobDeadline::check);
    }

    @Override
    public GeoLocation reverseGeocode(double latitude, double longitude, Runnable beforeLookup) {
        return new GoogleBatch(beforeLookup).lookup(latitude, longitude);
    }

    private final class GoogleBatch implements Batch {
        private final Runnable beforeLookup;
        private final AtomicReference<RuntimeException> stopped = new AtomicReference<>();

        GoogleBatch(Runnable beforeLookup) {
            this.beforeLookup = beforeLookup;
        }

        @Override
        public int maxConcurrency() {
            return properties.maxConcurrencyPerJob();
        }

        @Override
        public String cell(double latitude, double longitude) {
            return BigDecimal.valueOf(latitude).setScale(gridDecimals, RoundingMode.HALF_UP).toPlainString()
                    + "," + BigDecimal.valueOf(longitude).setScale(gridDecimals, RoundingMode.HALF_UP).toPlainString();
        }

        @Override
        public GeoLocation lookup(double latitude, double longitude) {
            return cachedLookup(cell(latitude, longitude), latitude, longitude, this);
        }

        GeoLocation resolvePoint(double latitude, double longitude, GeoLocation cached) throws InterruptedException {
            if (cached == null) permits.acquire();
            try {
                // 동일 격자와 서버 전체 한도를 기다린 뒤에도 동의, 기한과 분석 중단 여부를 확인한다.
                checkActive();
                beforeLookup.run();
                checkActive();
                if (cached != null) return cached;
                GeoLocation location = geocode(BigDecimal.valueOf(latitude), BigDecimal.valueOf(longitude));
                JobDeadline.check();
                return location;
            } catch (TemporaryFailure e) {
                throw e;
            } catch (RuntimeException e) {
                // 할당량·인증 오류 시 허가를 넘기기 전에 대기 중인 같은 분석의 전송을 차단한다.
                stopped.compareAndSet(null, e);
                throw e;
            } finally {
                if (cached == null) permits.release();
            }
        }

        private void checkActive() {
            JobDeadline.check();
            var cause = stopped.get();
            if (cause != null) throw cause;
        }
    }

    private GeoLocation cachedLookup(String cell, double latitude, double longitude, GoogleBatch batch) {
        // 다른 사용자의 철회·실패는 전파하지 않고 성공한 값만 공유한다.
        var done = new CountDownLatch(1);
        try {
            CountDownLatch pending;
            while ((pending = inFlight.putIfAbsent(cell, done)) != null) {
                pending.await();
                JobDeadline.check();
            }
            try {
                GeoLocation cached = cache.get(cell);
                // 격자는 캐시 키에만 쓰고 Google에는 원 좌표를 보낸다.
                GeoLocation location = batch.resolvePoint(latitude, longitude, cached);
                if (cached == null && location.isAnalyzable()) cache.put(cell, location);
                return location;
            } finally {
                inFlight.remove(cell, done);
                done.countDown();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CancellationException("Google lookup interrupted");
        }
    }

    private GeoLocation geocode(BigDecimal latitude, BigDecimal longitude) {
        // 호출 횟수만 기록하고 API 키, 좌표, 주소를 로그에 남기지 않는다.
        log.info("Google Geocoding 호출");
        var query = UriComponentsBuilder.fromUriString(properties.geocodeUrl())
                .queryParam("latlng", latitude.toPlainString() + "," + longitude.toPlainString())
                .queryParam("language", properties.language());
        if (properties.addressDescriptorsEnabled()) {
            query.queryParam("extra_computations", "ADDRESS_DESCRIPTORS");
        }
        String uri = query.queryParam("key", properties.apiKey()).build().toUriString();
        try {
            String body = restClient.get().uri(uri).retrieve().body(String.class);
            JsonNode root = OBJECT_MAPPER.readTree(body);
            return switch (root.path("status").asText()) {
                case "ZERO_RESULTS" -> new GeoLocation(null, null, null, null, null, List.of());
                case "OK" -> resolve(root);
                case "UNKNOWN_ERROR" -> throw new TemporaryFailure();
                default -> throw new BusinessException(ErrorCode.REVERSE_GEOCODE_FAILED);
            };
        } catch (BusinessException e) {
            throw e;
        } catch (ResourceAccessException e) {
            JobDeadline.check();
            throw new TemporaryFailure();
        } catch (RestClientResponseException e) {
            log.error("Google geocode rejected: {}", e.getStatusCode());
            if (e.getStatusCode().is5xxServerError()) throw new TemporaryFailure();
            throw new BusinessException(ErrorCode.REVERSE_GEOCODE_FAILED);
        } catch (Exception e) {
            log.error("Google geocode failed: {}", e.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.REVERSE_GEOCODE_FAILED);
        }
    }

    private GeoLocation resolve(JsonNode root) {
        JsonNode results = root.path("results");
        GeoLocation address = toLocation(results.path(0));
        // 첫 결과가 시설/건물만 담으면 뒤의 완전한 주소에서 행정구역을 얻는다.
        for (int i = 1; i < results.size() && !address.isAnalyzable(); i++) {
            address = toLocation(results.path(i));
        }
        return GooglePlaceMatcher.match(root, address);
    }

    /**
     * 특별시·광역시 등 locality나 administrative_area_level_2가 없는 곳도 있다.
     * 주소 구성 요소를 모아 region은 시·도, city는 시·군·구, district는 읍·면·동 순으로 채운다.
     */
    private GeoLocation toLocation(JsonNode result) {
        String country = null;
        String region = null;          // administrative_area_level_1: 서울특별시, 경상북도
        String adminLevel2 = null;     // administrative_area_level_2: 서귀포시
        String locality = null;        // locality: 칠곡군, 大阪市, San Francisco
        String sublocalityL1 = null;   // sublocality_level_1: 마포구, 서초구
        String sublocalityL2 = null;   // sublocality_level_2: 공덕동, 왜관읍
        String sublocality = null;     // 레벨 없는 sublocality: 남부순환로, 군청1길 (도로명)

        for (JsonNode component : result.path("address_components")) {
            List<String> types = textList(component.path("types"));
            String longName = text(component.path("long_name"));
            // 한 컴포넌트가 여러 타입을 갖는다(세종특별자치시 = locality + administrative_area_level_1,
            // 마포구 = sublocality + sublocality_level_1). 넓은 단계부터 판정해 광역 행정구역이
            // 아래 단계로 내려앉지 않게 하고, 레벨이 붙은 sublocality를 레벨 없는 쪽보다 먼저 잡는다.
            if (types.contains("country")) {
                country = longName;
            } else if (types.contains("administrative_area_level_1")) {
                region = longName;
            } else if (types.contains("administrative_area_level_2")) {
                adminLevel2 = longName;
            } else if (types.contains("locality")) {
                locality = longName;
            } else if (types.contains("sublocality_level_1")) {
                sublocalityL1 = longName;
            } else if (types.contains("sublocality_level_2")) {
                sublocalityL2 = longName;
            } else if (types.contains("sublocality")) {
                sublocality = longName;
            }
        }

        // 레벨 없는 sublocality는 도로명이 오기도 하므로 행정구역 후보 중 가장 뒤에 둔다.
        String city = firstNonBlank(locality, adminLevel2, sublocalityL1, region);
        String district = firstNonBlank(sublocalityL2, sublocalityL1, sublocality, adminLevel2, city);

        return new GeoLocation(country, city, region, district,
                text(result.path("formatted_address")), textList(result.path("types")));
    }

    /** 노드의 텍스트를 읽되 빈 문자열은 {@code null}로 취급한다(폴백 체인이 빈 값을 고르지 않도록). */
    private String text(JsonNode node) {
        String value = node.textValue();
        return (value == null || value.isBlank()) ? null : value;
    }

    /** 폴백 체인 — 앞에서부터 비어 있지 않은 첫 값을 고른다. 전부 비면 {@code null}. */
    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return null;
    }

    private List<String> textList(JsonNode array) {
        if (array == null || !array.isArray()) {
            return List.of();
        }
        List<String> values = new ArrayList<>(array.size());
        for (JsonNode node : array) {
            if (node.isTextual() && !node.asText().isBlank()) {
                values.add(node.asText());
            }
        }
        return values;
    }
}
