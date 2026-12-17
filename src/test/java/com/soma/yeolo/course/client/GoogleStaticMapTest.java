package com.soma.yeolo.course.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.soma.yeolo.course.dto.Itinerary.Place;
import com.soma.yeolo.course.dto.Itinerary.Stop;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class GoogleStaticMapTest {
    // 독립적인 Python hmac 계산으로 확인한 합성 테스트 키와 서명이다.
    private static final String SECRET = "7u_w8fLz9PX29_j5-vv8_f7_";
    private final GoogleStaticMap maps = new GoogleStaticMap("test-static-key", SECRET);

    private Stop stop(int sequence, String id) {
        return new Stop(sequence, 30, "", "", 0, new Place(id, "장소", "자연"));
    }

    @Test
    void 공항만_건너뛰고_일정의_방문_번호를_유지한다() {
        var arrival = new Stop(1, 30, "", "", 0, new Place("ICN", "인천국제공항", "AIRPORT"));
        var hotel = new Stop(2, 30, "", "", 0, new Place("Hotel", "공항 호텔", "LODGING"));
        var middle = new Stop(3, 30, "", "", 0, new Place("PUS", "김해공항", "공항"));
        var departure = new Stop(5, 30, "", "", 0, new Place("CJU", "제주공항", "airport"));
        assertThat(maps.urlFor(List.of(departure, arrival, hotel, middle, stop(4, "Shop"))))
                .containsSubsequence("label%3A2%7Cplace_id%3AHotel", "label%3A4%7Cplace_id%3AShop", "&signature=")
                .doesNotContain("place_id%3AICN", "place_id%3APUS", "place_id%3ACJU");
        assertThat(maps.urlFor(List.of(arrival))).isNull();
    }

    @Test
    void 지도_장소_한도와_ID_검사는_공항을_제외한_뒤_적용한다() {
        var stops = IntStream.rangeClosed(1, 16).mapToObj(i -> i == 1
                ? new Stop(i, 10, "", "", 0, new Place(null, "공항", "AIRPORT"))
                : stop(i, "Stop" + i)).toList();
        assertThat(maps.urlFor(stops)).contains("label%3AG%7Cplace_id%3AStop16");
    }

    @Test
    void 방문_순서대로_인코딩한_경로와_쿼리에_서명하고_원본을_보존한다() {
        var stops = List.of(stop(2, "ChIJ-other"), stop(1, "Ei_first"));
        assertThat(maps.urlFor(stops)).isEqualTo(
                "https://maps.googleapis.com/maps/api/staticmap?size=640x320&scale=2&language=ko"
                        + "&markers=label%3A1%7Cplace_id%3AEi_first"
                        + "&markers=label%3A2%7Cplace_id%3AChIJ-other"
                        + "&key=test-static-key&signature=gKd-4jaenjjoECiQQlZc1quYLFc=");
        assertThat(stops.getFirst().sequence()).isEqualTo(2);
    }

    @Test
    void 한_장소와_재방문도_표시하며_15곳을_넘으면_잘린_지도를_보내지_않는다() {
        var stops = IntStream.rangeClosed(1, 16).mapToObj(i -> stop(i, "Same")).toList();
        assertThat(maps.urlFor(stops.subList(0, 1))).containsOnlyOnce("markers=").doesNotContain(SECRET);
        assertThat(maps.urlFor(stops.subList(0, 15))).contains("label%3A9%7C", "label%3AA%7C", "label%3AF%7C");
        assertThat(maps.urlFor(stops)).isNull();
        assertThat(maps.urlFor(List.of(stop(1, "A".repeat(16_384))))).isNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "places/ChIJ", "abc|place_id:extra", "x&key=fake",
            "50b5aac6-a2af-453c-8d77-8e7ae6e266b6"})
    void 잘못된_ID가_있는_날만_지도를_생략한다(String id) {
        assertThat(maps.urlFor(List.of(stop(1, "A"), stop(2, id)))).isNull();
        assertThat(maps.urlFor(List.of(stop(1, "B")))).contains("place_id%3AB");
    }

    @Test
    void 옛날_일정이나_누락된_설정은_서명_없는_요청으로_대체하지_않는다() {
        assertThat(maps.urlFor(null)).isNull();
        assertThat(maps.urlFor(List.of())).isNull();
        assertThat(maps.urlFor(List.of(stop(1, "A"), stop(1, "B")))).isNull();
        assertThat(maps.urlFor(List.of(new Stop(1, 5, null, null, null, null)))).isNull();
        var stops = List.of(stop(1, "A"));
        assertThat(new GoogleStaticMap("", SECRET).urlFor(stops)).isNull();
        assertThat(new GoogleStaticMap("test-key", "").urlFor(stops)).isNull();
        assertThat(new GoogleStaticMap("test-key", "!!").urlFor(stops)).isNull();
        assertThat(new GoogleStaticMap("key&foo=1", SECRET).urlFor(stops)).isNull();
    }
}
