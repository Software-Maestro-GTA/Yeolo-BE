package com.soma.yeolo.course.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.course.dto.Itinerary;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ItineraryStorageJsonTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void 저장과_상세_응답에서_같은_Google_Place_ID를_사용하고_지도_URL은_응답에만_포함한다() throws Exception {
        JsonNode input = MAPPER.readTree("""
                {"days":[{"day":1,"date":"2026-08-01","stops":[
                  {"sequence":1,"stayMinutes":90,"memo":"일출","reason":"대표 명소","cost":5000,
                   "place":{"placeId":"ChIJN1t_tDeuEmsRUsoyG83frY4","placeName":"성산일출봉","category":"NATURE"}}
                ]}]}
                """);

        String storedJson = ItineraryStorageJson.write(input);
        assertThat(MAPPER.readTree(storedJson)).isEqualTo(input);
        Itinerary stored = ItineraryStorageJson.read(storedJson);

        // Spring MVC는 Jackson 3을 사용한다. 내부 직렬화에 쓰는 Jackson 2도 같은 공개 계약을 지킨다.
        for (String response : List.of(
                MAPPER.writeValueAsString(stored),
                JsonMapper.builder().build().writeValueAsString(stored))) {
            JsonNode day = MAPPER.readTree(response).at("/days/0");
            assertThat(day.path("mapImageUrl").isNull()).isTrue();
            assertThat(day.path("stops")).isEqualTo(input.at("/days/0/stops"));
            assertThat(response).doesNotContain("googlePlaceId", "latitude", "longitude", "transportToNext");
        }
    }

    @Test
    void 저장_JSON에_다른_필드가_섞여도_지도_URL이나_좌표를_내보내지_않는다() throws Exception {
        Itinerary stored = ItineraryStorageJson.read("""
                {"days":[{"day":1,"date":"2026-08-01","mapImageUrl":"https://invalid.example.com",
                  "stops":[{"place":{"placeId":"Ei_Google-1","googlePlaceId":"ignored",
                    "placeName":"성산일출봉","category":"NATURE","latitude":33.45,"longitude":126.94},
                    "transportToNext":"walking"}]}]}
                """);

        assertThat(stored.days().getFirst().mapImageUrl()).isNull();
        String response = JsonMapper.builder().build().writeValueAsString(stored);
        assertThat(MAPPER.readTree(response).at("/days/0/stops/0/place")).isEqualTo(MAPPER.readTree("""
                {"placeId":"Ei_Google-1","placeName":"성산일출봉","category":"NATURE"}
                """));
        assertThat(response).doesNotContain("transportToNext", "invalid.example.com");
    }
}
