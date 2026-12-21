package com.soma.yeolo.tasteprofile.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.tasteprofile.domain.GeoLocation;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GooglePlaceMatcherTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final GeoLocation ADDRESS = new GeoLocation(
            "대한민국", "성동구", "서울특별시", "성수동", "서울특별시 성동구 1번지", List.of("street_address"));

    @Test
    void 추가정보가_없어도_두번째_결과에서_이름과_공원_유형을_얻는다() throws Exception {
        GeoLocation result = match("""
                {"results":[
                  {"types":["street_address"],"address_components":[{"long_name":"1","types":["premise"]}]},
                  {"types":["park","point_of_interest"],"address_components":[
                    {"long_name":"서울숲 거울연못","types":["park","point_of_interest"]}]}
                ]}
                """);
        assertThat(result.placeName()).isEqualTo("서울숲 거울연못");
        assertThat(result.placeTypes()).containsExactly("park", "point_of_interest");
        assertThat(result.district()).isEqualTo(ADDRESS.district());
    }

    @Test
    void 건물명을_세입자_업종과_섞지_않고_이름이_일치하는_시설을_우선한다() throws Exception {
        GeoLocation result = match("""
                {
                  "results":[{"types":["cafe","food"],"address_components":[
                    {"long_name":"국립현대미술관 서울관","types":["establishment","point_of_interest"]}]}],
                  "address_descriptor":{"landmarks":[
                    {"display_name":{"text":"카페"},"types":["cafe"],"spatial_relationship":"BESIDE",
                     "straight_line_distance_meters":4},
                    {"display_name":{"text":"국립현대미술관 서울"},"types":["museum"],"spatial_relationship":"NEAR",
                     "straight_line_distance_meters":32.4}
                  ]}
                }
                """);
        assertThat(result.placeName()).isEqualTo("국립현대미술관 서울");
        assertThat(result.placeTypes()).containsExactly("museum");
    }

    @Test
    void 가까운_가게보다_시설_내부를_우선한다() throws Exception {
        GeoLocation result = match(landmarks(
                landmark("카페", "cafe", "BESIDE", 2.5),
                landmark("우에노 공원", "park", "WITHIN", 69.5)));
        assertThat(result.placeName()).isEqualTo("우에노 공원");
        assertThat(result.placeTypes()).containsExactly("park");
    }

    @Test
    void 양쪽_거리_상한까지_후보가_유일할_때만_선정한다() throws Exception {
        String cafe = landmark("카페", "cafe", "BESIDE", 15);
        String bakery = landmark("빵집", "bakery", "NEAR", 10);
        assertThat(match(landmarks(cafe, landmark("다른 빵집", "bakery", "NEAR", 10.01)))
                .placeName()).isEqualTo("카페");
        assertThat(match(landmarks(bakery, landmark("다른 카페", "cafe", "BESIDE", 15.01)))
                .placeName()).isEqualTo("빵집");
        assertThat(match(landmarks(cafe, bakery))).isEqualTo(ADDRESS);
    }

    @Test
    void 내부에_여러_매장이면_주소는_유지하고_첫_결과의_업종을_제거한다() throws Exception {
        GeoLocation cafe = new GeoLocation("대한민국", "성동구", "서울특별시", "성수동",
                ADDRESS.placeName(), List.of("cafe", "store", "food", "point_of_interest"));
        GeoLocation result = GooglePlaceMatcher.match(JSON.readTree(landmarks(
                landmark("카페", "cafe", "WITHIN", 1),
                landmark("빵집", "bakery", "WITHIN", 2))), cafe);
        assertThat(result.placeName()).isEqualTo(cafe.placeName());
        assertThat(result.placeTypes()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ACROSS_THE_ROAD", "BEHIND", "DOWN_THE_ROAD", "AROUND_THE_CORNER", "UNKNOWN"})
    void 이름이_일치해도_길_건너편이나_관계가_불분명하면_제외한다(String relation) throws Exception {
        assertThat(match("""
                {"results":[{"types":["museum"],"address_components":[
                    {"long_name":"미술관","types":["museum","point_of_interest"]}]}],
                 "address_descriptor":{"landmarks":[%s]}}
                """.formatted(landmark("미술관", "museum", relation, 3)))).isEqualTo(ADDRESS);
    }

    @Test
    void 정류장명과_일반_주소를_시설_근거로_쓰지_않는다() throws Exception {
        assertThat(match("""
                {"results":[
                  {"types":["transit_station","point_of_interest"],"address_components":[
                    {"long_name":"박물관","types":["point_of_interest"]}]},
                  {"types":["street_address"],"address_components":[{"long_name":"공원","types":["route"]}]}],
                 "address_descriptor":{"landmarks":[%s,%s]}}
                """.formatted(landmark("박물관", "museum", "NEAR", 32),
                        landmark("공원", "park", "NEAR", 42)))).isEqualTo(ADDRESS);
    }

    @Test
    void 불완전한_거리나_민감시설은_취향_근거로_채택하지_않는다() throws Exception {
        assertThat(match(landmarks(
                landmark("병원", "hospital", "WITHIN", 1),
                landmark("정류장", "transit_station", "WITHIN", 1),
                landmark("미상 거리", "restaurant", "NEAR", -1),
                """
                {"display_name":{"text":"거리 누락"},"types":["cafe"],"spatial_relationship":"BESIDE"}
                """))).isEqualTo(ADDRESS);
    }

    private static GeoLocation match(String json) throws Exception {
        return GooglePlaceMatcher.match(JSON.readTree(json), ADDRESS);
    }

    private static String landmarks(String... items) {
        return """
                {"address_descriptor":{"landmarks":[%s]}}
                """.formatted(String.join(",", items));
    }

    private static String landmark(String name, String type, String relation, double distance) {
        return """
                {"display_name":{"text":"%s"},"types":["%s"],"spatial_relationship":"%s",
                 "straight_line_distance_meters":%s}
                """.formatted(name, type, relation, distance);
    }
}
