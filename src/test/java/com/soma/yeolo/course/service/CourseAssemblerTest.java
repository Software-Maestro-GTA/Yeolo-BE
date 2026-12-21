package com.soma.yeolo.course.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.soma.yeolo.course.CourseResultFixture;
import com.soma.yeolo.course.domain.Course;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CourseAssemblerTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final CourseAssembler assembler = new CourseAssembler();

    @Test
    void 승격_필드를_추출하고_itinerary를_JSON으로_보존한다() throws Exception {
        UUID userId = UUID.randomUUID();

        Course course = assembler.toDomain(userId, CourseResultFixture.valid());

        assertThat(course.userId()).isEqualTo(userId);
        assertThat(course.title()).isEqualTo("2박 3일 제주 힐링 코스");
        assertThat(course.destinationCountry()).isEqualTo("대한민국");
        assertThat(course.destinationCity()).isEqualTo("제주");
        assertThat(course.startDate()).isEqualTo(LocalDate.of(2026, 8, 1));
        assertThat(course.totalDays()).isEqualTo(3);
        assertThat(course.tags()).containsExactly("힐링", "카페");
        assertThat(course.totalCost()).isEqualTo(350_000L);
        assertThat(course.coverImageUrl()).isNull();
        assertThat(MAPPER.readTree(course.itineraryJson()).get("days")).hasSize(3);
    }

    @Test
    void 좌표와_지도_없이_방문지의_Google_Place_ID와_표시_정보를_보존한다() throws Exception {
        JsonNode itinerary = MAPPER.readTree("""
                {"days":[{"day":1,"date":"2026-08-01","stops":[
                  {"sequence":1,"stayMinutes":60,"memo":"일출","reason":"대표 명소","cost":5000,
                   "place":{"placeId":"ChIJ_Seongsan-01","placeName":"성산일출봉","category":"NATURE"}}
                ]}]}
                """);
        ObjectNode node = CourseResultFixture.valid().put("totalDays", 1);
        node.set("itinerary", itinerary);

        Course course = assembler.toDomain(UUID.randomUUID(), node);

        assertThat(MAPPER.readTree(course.itineraryJson())).isEqualTo(itinerary);
    }

    @Test
    void 일정의_계약_외_필드는_저장하지_않는다() throws Exception {
        ObjectNode node = CourseResultFixture.valid().put("totalDays", 1);
        node.set("itinerary", MAPPER.readTree("""
                {"days":[{"day":1,"date":"2026-08-01","mapImageUrl":"https://invalid.example.com","stops":[
                  {"sequence":1,"stayMinutes":60,"memo":"","reason":"","cost":5000,
                   "place":{"placeId":"Ei_Example","placeName":"성산일출봉","category":"NATURE",
                            "googlePlaceId":"deprecated","latitude":33.45,"longitude":126.94,"rating":5},
                   "transportToNext":{"cost":999}}
                ]}]}
                """));

        Course course = assembler.toDomain(UUID.randomUUID(), node);
        JsonNode day = MAPPER.readTree(course.itineraryJson()).at("/days/0");

        assertThat(day.has("mapImageUrl")).isFalse();
        assertThat(day.at("/stops/0").has("transportToNext")).isFalse();
        assertThat(day.at("/stops/0/cost").asInt()).isEqualTo(5000);
        assertThat(day.at("/stops/0/place")).isEqualTo(MAPPER.readTree("""
                {"placeId":"Ei_Example","placeName":"성산일출봉","category":"NATURE"}
                """));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "{\"days\":[]}", "{\"days\":{}}", "{\"days\":[null]}", "{\"days\":[{\"stops\":{}}]}",
            "{\"days\":[{\"stops\":[{}]}]}"
    })
    void 일자나_방문지_구조가_잘못되면_저장하지_않는다(String invalid) throws Exception {
        ObjectNode node = CourseResultFixture.valid().put("totalDays", 1);
        node.set("itinerary", MAPPER.readTree(invalid));
        assertThatThrownBy(() -> assembler.toDomain(UUID.randomUUID(), node))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.AI_COURSE_GENERATION_ERROR);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"googlePlaceId\":\"ChIJ_Deprecated\"", "\"placeId\":null", "\"placeId\":\"  \"",
            "\"placeId\":123", "\"placeId\":{}", "\"placeId\":\"\"", "\"placeId\":\"places/ChIJ_not_a_bare_id\""
    })
    void 장소_ID가_없거나_유효하지_않으면_저장하지_않는다(String field) throws Exception {
        ObjectNode node = CourseResultFixture.valid().put("totalDays", 1);
        node.set("itinerary", MAPPER.readTree("""
                {"days":[{"day":1,"date":"2026-08-01","stops":[
                  {"sequence":1,"stayMinutes":60,"memo":"","reason":"","cost":5000,
                   "place":{%s,"placeName":"성산일출봉","category":"NATURE"}}
                ]}]}
                """.formatted(field)));
        assertThatThrownBy(() -> assembler.toDomain(UUID.randomUUID(), node))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.AI_COURSE_GENERATION_ERROR);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/totalDays", "/itinerary/days/0/day", "/itinerary/days/0/date",
            "/itinerary/days/0/stops/0/sequence", "/itinerary/days/0/stops/0/stayMinutes",
            "/itinerary/days/0/stops/0/memo", "/itinerary/days/0/stops/0/reason", "/itinerary/days/0/stops/0/cost"
    })
    void 필수_일정_필드가_누락되면_저장하지_않는다(String path) throws Exception {
        ObjectNode node = CourseResultFixture.valid();
        int split = path.lastIndexOf('/');
        ((ObjectNode) node.at(path.substring(0, split))).remove(path.substring(split + 1));
        assertInvalid(node);
    }

    @Test
    void 일수와_날짜와_방문_순서는_일정과_정확히_일치해야_한다() throws Exception {
        assertInvalid(CourseResultFixture.valid().put("totalDays", 2));
        assertInvalid(CourseResultFixture.valid().put("totalDays", 3.5));
        ObjectNode wrongDay = CourseResultFixture.valid();
        ((ObjectNode) wrongDay.at("/itinerary/days/1")).put("day", 1);
        assertInvalid(wrongDay);
        ObjectNode wrongDate = CourseResultFixture.valid();
        ((ObjectNode) wrongDate.at("/itinerary/days/1")).put("date", "2026-08-03");
        assertInvalid(wrongDate);
        ObjectNode empty = CourseResultFixture.valid();
        empty.withArray("/itinerary/days/1/stops").removeAll();
        assertInvalid(empty);
        ObjectNode duplicate = CourseResultFixture.valid();
        var stops = duplicate.withArray("/itinerary/days/1/stops");
        stops.add(stops.get(0).deepCopy());
        assertInvalid(duplicate);
    }

    @Test
    void 방문지_시간과_비용과_설명_타입을_검사한다() throws Exception {
        ObjectNode node = CourseResultFixture.valid();
        ObjectNode stop = (ObjectNode) node.at("/itinerary/days/0/stops/0");
        stop.put("stayMinutes", 0);
        assertInvalid(node);
        stop.put("stayMinutes", 30).put("cost", -1);
        assertInvalid(node);
        stop.put("cost", 0).put("memo", 123);
        assertInvalid(node);
    }

    private void assertInvalid(ObjectNode node) {
        assertThatThrownBy(() -> assembler.toDomain(UUID.randomUUID(), node))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.AI_COURSE_GENERATION_ERROR);
    }

    /** 총 비용은 계획용 예상치(DOM-5)라 AI가 못 줘도 코스는 성립한다 — 개정 전 AI 응답 호환. */
    @Test
    void totalCost가_없으면_null로_두고_코스는_조립한다() throws Exception {
        ObjectNode noCost = CourseResultFixture.valid();
        noCost.remove("totalCost");

        assertThat(assembler.toDomain(UUID.randomUUID(), noCost).totalCost()).isNull();
    }

    /** 숫자 문자열은 받고, 숫자로 읽을 수 없는 값은 비용만 비우고 코스는 조립한다. */
    @Test
    void totalCost가_숫자_문자열이면_받고_아니면_null로_둔다() throws Exception {
        JsonNode textual = CourseResultFixture.valid().put("totalCost", "350000");
        JsonNode garbage = CourseResultFixture.valid().put("totalCost", "약 35만원");

        assertThat(assembler.toDomain(UUID.randomUUID(), textual).totalCost()).isEqualTo(350_000L);
        assertThat(assembler.toDomain(UUID.randomUUID(), garbage).totalCost()).isNull();
    }

    /** 전환기에 AI가 아직 대표 이미지를 주면(DOM-5) 목록 응답(API-COURSE-3)용으로 담아 둔다. */
    @Test
    void AI가_coverImageUrl을_주면_그대로_담는다() throws Exception {
        JsonNode withCover = CourseResultFixture.valid().put("coverImageUrl", "https://cdn.example.com/cover.jpg");

        assertThat(assembler.toDomain(UUID.randomUUID(), withCover).coverImageUrl())
                .isEqualTo("https://cdn.example.com/cover.jpg");
    }

    @Test
    void 필수값이_없으면_AI_생성_오류로_노출한다() throws Exception {
        ObjectNode noTitle = CourseResultFixture.valid();
        noTitle.remove("title");

        assertThatThrownBy(() -> assembler.toDomain(UUID.randomUUID(), noTitle))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.AI_COURSE_GENERATION_ERROR);
    }

    @Test
    void itinerary가_없으면_AI_생성_오류로_노출한다() throws Exception {
        JsonNode noItinerary = MAPPER.readTree("""
                {"title":"t","destinationCountry":"대한민국","destinationCity":"제주",
                 "startDate":"2026-08-01","totalDays":3}
                """);

        assertThatThrownBy(() -> assembler.toDomain(UUID.randomUUID(), noItinerary))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.AI_COURSE_GENERATION_ERROR);
    }
}
