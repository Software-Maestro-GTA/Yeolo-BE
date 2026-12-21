package com.soma.yeolo.tasteprofile.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.tasteprofile.client.dto.AiBehaviorAnalysisRequest;
import com.soma.yeolo.tasteprofile.domain.GeoLocation;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest.ImageMetadata;
import com.soma.yeolo.tasteprofile.service.ImageMetadataPreprocessor;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GoogleReverseGeocodeClientTest {

    private static final String GEOCODE_URL = "https://maps.googleapis.com/maps/api/geocode/json";

    private static final String GEOCODE_OK = """
            {
              "results": [{
                "address_components": [
                  {"long_name": "성산읍", "types": ["sublocality_level_1","sublocality","political"]},
                  {"long_name": "서귀포시", "types": ["administrative_area_level_2","political"]},
                  {"long_name": "제주특별자치도", "types": ["administrative_area_level_1","political"]},
                  {"long_name": "대한민국", "types": ["country","political"]}
                ],
                "formatted_address": "대한민국 제주특별자치도 서귀포시 성산읍",
                "types": ["political"]
              }],
              "status": "OK"
            }
            """;

    /**
     * 특별시·광역시 응답 — {@code locality}도 {@code administrative_area_level_2}도 없다.
     * 이 두 타입만 보던 매핑에서는 {@code city}가 통째로 비었고, AI가 그 필드를 non-nullable로
     * 받으므로 서울 사진 한 장이 요청 전체를 400으로 만들었다.
     */
    private static final String GEOCODE_SEOUL = """
            {
              "results": [{
                "address_components": [
                  {"long_name": "공덕동", "types": ["sublocality","sublocality_level_2","political"]},
                  {"long_name": "마포구", "types": ["sublocality","sublocality_level_1","political"]},
                  {"long_name": "서울특별시", "types": ["administrative_area_level_1","political"]},
                  {"long_name": "대한민국", "types": ["country","political"]}
                ],
                "formatted_address": "대한민국 서울특별시 마포구 공덕동",
                "types": ["political"]
              }],
              "status": "OK"
            }
            """;

    private RestClient.Builder clientBuilder;
    private MockRestServiceServer server;
    private GoogleReverseGeocodeClient client;

    @BeforeEach
    void setUp() {
        clientBuilder = RestClient.builder();
        server = MockRestServiceServer.bindTo(clientBuilder).build();
        client = new GoogleReverseGeocodeClient(clientBuilder.build(),
                new GoogleGeocodeProperties("test-key", GEOCODE_URL, "ko", 3, 4096, true, 4, 16));
    }

    @Test
    void 역지오코딩_한_번으로_행정구역과_주소_유형을_채운다() {
        server.expect(ExpectedCount.once(), requestTo(GEOCODE_URL
                        + "?latlng=33.45,126.94&language=ko&extra_computations=ADDRESS_DESCRIPTORS&key=test-key"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(GEOCODE_OK, MediaType.APPLICATION_JSON));

        GeoLocation location = client.reverseGeocode(33.45, 126.94);

        assertThat(location.country()).isEqualTo("대한민국");
        assertThat(location.region()).isEqualTo("제주특별자치도");
        assertThat(location.city()).isEqualTo("서귀포시");
        assertThat(location.district()).isEqualTo("성산읍");
        assertThat(location.placeName()).isEqualTo("대한민국 제주특별자치도 서귀포시 성산읍");
        assertThat(location.placeTypes()).containsExactly("political");
        server.verify();
    }

    @Test
    void 주변_정보를_끄면_추가_파라미터_없이_전체_results로_보완한다() {
        var basic = new GoogleReverseGeocodeClient(clientBuilder.build(),
                new GoogleGeocodeProperties("test-key", GEOCODE_URL, "ko", 4, 4096, false, 4, 16));
        String response = GEOCODE_OK.replace("\"results\": [{", """
                "results": [{
                    "types":["park"],
                    "address_components":[{"long_name":"성산공원","types":["park"]}]
                },{
                """);
        server.expect(requestTo(GEOCODE_URL + "?latlng=33.45,126.94&language=ko&key=test-key"))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
        var location = basic.reverseGeocode(33.45, 126.94);
        assertThat(location.city()).isEqualTo("서귀포시");
        assertThat(location.placeName()).isEqualTo("성산공원");
        server.verify();
    }

    @Test
    void 한_번의_조회에서_시설과_행정구역을_결합한다() {
        String response = GEOCODE_OK.replace("\"status\": \"OK\"", """
                "address_descriptor": {"landmarks": [{
                  "display_name":{"text":"성산 미술관"},
                  "types":["museum","point_of_interest"], "spatial_relationship":"WITHIN"
                }]}, "status":"OK"
                """);
        server.expect(requestTo(containsString("extra_computations=ADDRESS_DESCRIPTORS")))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

        var location = client.reverseGeocode(33.45, 126.94);
        assertThat(location.placeName()).isEqualTo("성산 미술관");
        assertThat(location.placeTypes()).contains("museum");
        assertThat(location.city()).isEqualTo("서귀포시");
        server.verify();
    }

    @Test
    void AI_항목에는_원본_좌표를_빼고_역지오코딩_주소와_시간_맥락을_담는다() throws Exception {
        server.expect(ExpectedCount.once(), requestTo(containsString("/geocode/json")))
                .andRespond(withSuccess(GEOCODE_OK, MediaType.APPLICATION_JSON));
        var photos = IntStream.range(0, 5)
                .mapToObj(i -> new ImageMetadata("img-" + i, "2026-07-14T10:00:00Z", 33.45, 126.94))
                .toList();

        var items = new ImageMetadataPreprocessor(client).preprocess(photos, () -> {});
        var request = AiBehaviorAnalysisRequest.of(UUID.randomUUID(), "ko", items);
        ObjectMapper json = new ObjectMapper();

        assertThat(request.items()).hasSize(5);
        assertThat(json.valueToTree(request).path("items").path(0)).isEqualTo(json.readTree("""
                {
                  "sourceImageId": "img-0",
                  "location": {
                    "country": "대한민국", "city": "서귀포시", "region": "제주특별자치도", "district": "성산읍",
                    "placeName": "대한민국 제주특별자치도 서귀포시 성산읍", "placeTypes": ["political"]
                  },
                  "timeContext": {
                    "capturedAt": "2026-07-14T10:00:00Z", "dayOfWeek": "tue", "isWeekend": false,
                    "timeBucket": "morning", "season": "summer"
                  }
                }
                """));
        server.verify();
    }

    @Test
    void 주소_유형이_없으면_빈_목록을_반환한다() {
        String addressOnly = GEOCODE_OK.replace("\"types\": [\"political\"]", "\"types\": null");
        server.expect(requestTo(containsString("/geocode/json")))
                .andRespond(withSuccess(addressOnly, MediaType.APPLICATION_JSON));

        GeoLocation result = client.reverseGeocode(33.45, 126.94);

        assertThat(result.isAnalyzable()).isTrue();
        assertThat(result.placeTypes()).isEmpty();
        server.verify();
    }

    /**
     * 회귀 방지 — 기존 픽스처(제주/서귀포시)는 {@code administrative_area_level_2}가 있어서 이
     * 구멍을 못 잡았다. 서울은 그 타입이 없으므로 {@code sublocality_level_1}까지 폴백해야 한다.
     */
    @Test
    void 특별시는_locality와_admin2가_없어도_city를_채운다() {
        server.expect(requestTo(containsString("/geocode/json")))
                .andRespond(withSuccess(GEOCODE_SEOUL, MediaType.APPLICATION_JSON));

        GeoLocation location = client.reverseGeocode(37.5445, 126.9509);

        assertThat(location.country()).isEqualTo("대한민국");
        assertThat(location.region()).isEqualTo("서울특별시");
        assertThat(location.city()).isEqualTo("마포구");
        assertThat(location.district()).isEqualTo("공덕동");
        assertThat(location.isAnalyzable()).isTrue();
        server.verify();
    }

    /**
     * 실제 응답에는 레벨 없는 {@code sublocality}로 <b>도로명</b>이 섞여 온다(서초구 좌표의
     * "남부순환로"). 레벨이 붙은 {@code sublocality_level_1}(서초구)을 먼저 잡아야 도로명이
     * 행정구역 자리에 들어가지 않는다.
     */
    @Test
    void 레벨없는_sublocality_도로명은_행정구역으로_쓰지_않는다() {
        String withRoadName = """
                {
                  "results": [{
                    "address_components": [
                      {"long_name": "남부순환로", "types": ["sublocality","political"]},
                      {"long_name": "서초구", "types": ["sublocality","sublocality_level_1","political"]},
                      {"long_name": "서울특별시", "types": ["administrative_area_level_1","political"]},
                      {"long_name": "대한민국", "types": ["country","political"]}
                    ],
                    "formatted_address": "대한민국 서울특별시 서초구 남부순환로",
                    "types": ["street_address"]
                  }],
                  "status": "OK"
                }
                """;
        server.expect(requestTo(containsString("/geocode/json")))
                .andRespond(withSuccess(withRoadName, MediaType.APPLICATION_JSON));

        GeoLocation location = client.reverseGeocode(37.4839, 127.0330);

        assertThat(location.city()).isEqualTo("서초구");
        assertThat(location.district()).isEqualTo("서초구");
        assertThat(location.isAnalyzable()).isTrue();
    }

    /** 구·동까지 안 내려오는 얕은 응답이어도 region으로 폴백해 city·district를 비우지 않는다. */
    @Test
    void 광역행정구역만_내려와도_city와_district가_비지_않는다() {
        String shallow = """
                {
                  "results": [{
                    "address_components": [
                      {"long_name": "서울특별시", "types": ["administrative_area_level_1","political"]},
                      {"long_name": "대한민국", "types": ["country","political"]}
                    ],
                    "formatted_address": "대한민국 서울특별시",
                    "types": ["political"]
                  }],
                  "status": "OK"
                }
                """;
        server.expect(requestTo(containsString("/geocode/json")))
                .andRespond(withSuccess(shallow, MediaType.APPLICATION_JSON));

        GeoLocation location = client.reverseGeocode(37.5665, 126.9780);

        assertThat(location.city()).isEqualTo("서울특별시");
        assertThat(location.district()).isEqualTo("서울특별시");
        assertThat(location.isAnalyzable()).isTrue();
    }

    @Test
    void geocoding이_결과없음이면_미상_위치를_반환한다() {
        server.expect(ExpectedCount.once(), requestTo(containsString("/geocode/json")))
                .andRespond(withSuccess("{\"results\":[],\"status\":\"ZERO_RESULTS\"}",
                        MediaType.APPLICATION_JSON));

        GeoLocation location = client.reverseGeocode(0.0, 0.0);

        assertThat(location.country()).isNull();
        assertThat(location.placeName()).isNull();
        assertThat(location.placeTypes()).isEmpty();
        server.verify();
    }

    // ---- 좌표 격자 캐시 ----------------------------------------------------------------

    @Test
    void 같은_격자_칸의_좌표는_첫_사진의_원_좌표로_한_번만_조회하고_재사용한다() {
        server.expect(ExpectedCount.once(), requestTo(containsString("latlng=33.45812,126.94253")))
                .andRespond(withSuccess(GEOCODE_OK, MediaType.APPLICATION_JSON));

        GeoLocation first = client.reverseGeocode(33.45812, 126.94253);
        GeoLocation second = client.reverseGeocode(33.45834, 126.94271);   // 같은 칸 33.458,126.943

        assertThat(first.placeName()).isEqualTo("대한민국 제주특별자치도 서귀포시 성산읍");
        assertThat(second).isEqualTo(first);
        server.verify();
    }

    @Test
    void 다른_격자_칸이면_다시_조회한다() {
        server.expect(ExpectedCount.times(2), requestTo(containsString("/geocode/json")))
                .andRespond(withSuccess(GEOCODE_OK, MediaType.APPLICATION_JSON));

        client.reverseGeocode(33.45812, 126.94253);   // 33.458,126.943
        client.reverseGeocode(33.45871, 126.94198);   // 33.459,126.942

        server.verify();
    }

    /** 남반구·서경은 음수다. HALF_UP 반올림이라 절댓값 기준으로 대칭이다 — 같은 칸 판정을 고정해 둔다. */
    @Test
    void 음수_좌표도_같은_규칙으로_칸을_나눈다() {
        server.expect(ExpectedCount.once(), requestTo(containsString("latlng=-33.8688,151.2093")))
                .andRespond(withSuccess(GEOCODE_OK, MediaType.APPLICATION_JSON));

        client.reverseGeocode(-33.8688, 151.2093);   // -33.869,151.209
        client.reverseGeocode(-33.8691, 151.2087);   // -33.869,151.209

        server.verify();
    }

    @Test
    void geocoding이_결과없음이면_캐시하지_않고_같은_칸의_다음_사진은_다시_묻는다() {
        String zero = "{\"results\":[],\"status\":\"ZERO_RESULTS\"}";
        server.expect(requestTo(containsString("latlng=33.45812,126.94253")))
                .andRespond(withSuccess(zero, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("latlng=33.45834,126.94271")))
                .andRespond(withSuccess(GEOCODE_OK, MediaType.APPLICATION_JSON));

        GeoLocation atSea = client.reverseGeocode(33.45812, 126.94253);
        GeoLocation ashore = client.reverseGeocode(33.45834, 126.94271);

        assertThat(atSea.isAnalyzable()).isFalse();
        assertThat(ashore.placeName()).isEqualTo("대한민국 제주특별자치도 서귀포시 성산읍");
        server.verify();
    }

    /**
     * 연안에서는 Geocoding이 OK이면서 나라·plus_code만 주기도 한다. 나라만 보고 "뭍"으로 판정해 캐시하면 그 칸의
     * 뭍 사진까지 전부 분석에서 빠진다 — 전처리 필터와 같은 기준(시·도·구까지)으로 판정해 캐시하지 않는다.
     */
    @Test
    void 나라만_오는_반쪽_결과는_캐시하지_않는다() {
        String countryOnly = """
                {"status":"OK","results":[{
                  "formatted_address":"XR4R+2W 대한민국",
                  "address_components":[{"long_name":"대한민국","types":["country","political"]}],
                  "types":["plus_code"]
                }]}
                """;
        server.expect(requestTo(containsString("latlng=33.45812,126.94253")))
                .andRespond(withSuccess(countryOnly, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("latlng=33.45834,126.94271")))
                .andRespond(withSuccess(GEOCODE_OK, MediaType.APPLICATION_JSON));

        GeoLocation partial = client.reverseGeocode(33.45812, 126.94253);
        GeoLocation full = client.reverseGeocode(33.45834, 126.94271);

        assertThat(partial.isAnalyzable()).isFalse();
        assertThat(full.city()).isEqualTo("서귀포시");
        assertThat(full.placeName()).isEqualTo("대한민국 제주특별자치도 서귀포시 성산읍");
        server.verify();
    }

    /**
     * 적도·본초자오선 부근 좌표는 {@code Double.toString}이면 {@code 7.0E-5}로 나가 Geocoding이 INVALID_REQUEST로
     * 거부하고 요청 전체가 REVERSE_GEOCODE_FAILED가 된다 — plain 표기여야 한다.
     */
    @Test
    void 작은_좌표도_지수_표기_없이_보낸다() {
        server.expect(requestTo(containsString("latlng=51.4779,0.00007")))
                .andRespond(withSuccess(GEOCODE_OK, MediaType.APPLICATION_JSON));

        client.reverseGeocode(51.4779, 0.00007);

        server.verify();
    }

    @Test
    void 정수_좌표도_지수_표기_없이_보낸다() {
        server.expect(requestTo(containsString("latlng=40.0,120.0")))
                .andRespond(withSuccess(GEOCODE_OK, MediaType.APPLICATION_JSON));

        client.reverseGeocode(40.0, 120.0);

        server.verify();
    }

    /** 2자리 이하는 칸이 1km 이상이라 "한 칸 = 한 장소" 근사가 깨지고, 8자리 이상은 1cm 아래라 적중할 일이 없다. */
    @Test
    void 격자_자릿수가_범위를_벗어나면_기동_시_거부한다() {
        assertThatThrownBy(() -> new GoogleReverseGeocodeClient(clientBuilder.build(),
                new GoogleGeocodeProperties("test-key", GEOCODE_URL, "ko", 8, 4096, true, 4, 16)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GoogleReverseGeocodeClient(clientBuilder.build(),
                new GoogleGeocodeProperties("test-key", GEOCODE_URL, "ko", 2, 4096, true, 4, 16)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** 0으로 캐시를 끄려 해도 LruCache가 1 이상을 요구한다 — 설정 키를 넣은 메시지로 기동을 막는다. */
    @Test
    void 캐시_크기가_0이면_기동_시_거부한다() {
        assertThatThrownBy(() -> new GoogleReverseGeocodeClient(clientBuilder.build(),
                new GoogleGeocodeProperties("test-key", GEOCODE_URL, "ko", 3, 0, true, 4, 16)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cache-max-size");
    }

    @Test
    void 주소가_없는_결과는_캐시하지_않고_다음_좌표를_다시_조회한다() {
        String noFormattedAddress = GEOCODE_OK.replace("\"formatted_address\": \"대한민국 제주특별자치도 서귀포시 성산읍\",", "");
        assertThat(noFormattedAddress).doesNotContain("formatted_address");
        server.expect(ExpectedCount.once(), requestTo(containsString("/geocode/json")))
                .andRespond(withSuccess(noFormattedAddress, MediaType.APPLICATION_JSON));
        server.expect(requestTo(containsString("/geocode/json")))
                .andRespond(withSuccess(GEOCODE_OK, MediaType.APPLICATION_JSON));

        GeoLocation nameless = client.reverseGeocode(33.45, 126.94);
        GeoLocation named = client.reverseGeocode(33.45, 126.94);

        assertThat(nameless.isAnalyzable()).isFalse();
        assertThat(named.placeName()).isEqualTo("대한민국 제주특별자치도 서귀포시 성산읍");
        server.verify();
    }

    /** 실패를 캐시하면 그 칸은 재시도 없이 계속 실패한다 — 예외는 캐시하지 않는다. */
    @Test
    void geocoding_실패는_캐시하지_않고_다음_호출에서_다시_시도한다() {
        server.expect(requestTo(containsString("/geocode/json"))).andRespond(withServerError());
        server.expect(requestTo(containsString("/geocode/json")))
                .andRespond(withSuccess(GEOCODE_OK, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.reverseGeocode(33.45, 126.94)).isInstanceOf(BusinessException.class);
        assertThat(client.reverseGeocode(33.45, 126.94).city()).isEqualTo("서귀포시");
        server.verify();
    }

    @Test
    void geocoding이_OK가_아니면_REVERSE_GEOCODE_FAILED를_던진다() {
        server.expect(requestTo(containsString("/geocode/json")))
                .andRespond(withSuccess("{\"status\":\"REQUEST_DENIED\",\"error_message\":\"key\"}",
                        MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.reverseGeocode(1.0, 2.0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REVERSE_GEOCODE_FAILED);
    }

    @Test
    void geocoding이_HTTP_5xx면_REVERSE_GEOCODE_FAILED를_던진다() {
        server.expect(requestTo(containsString("/geocode/json"))).andRespond(withServerError());

        assertThatThrownBy(() -> client.reverseGeocode(1.0, 2.0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REVERSE_GEOCODE_FAILED);
    }
}
