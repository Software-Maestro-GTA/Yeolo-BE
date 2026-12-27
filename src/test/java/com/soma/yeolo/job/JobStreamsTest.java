package com.soma.yeolo.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.soma.yeolo.consent.dto.PhotoConsentRequest;
import com.soma.yeolo.consent.service.PhotoAnalysisConsentService;
import com.soma.yeolo.course.CourseResultFixture;
import com.soma.yeolo.course.client.AiCourseClient;
import com.soma.yeolo.course.dto.CourseCreationEvents.CompleteData;
import com.soma.yeolo.course.repository.CourseJpaRepository;
import com.soma.yeolo.global.response.ApiResponse;
import com.soma.yeolo.auth.ClientPlatform;
import com.soma.yeolo.auth.service.RefreshTokenService;
import com.soma.yeolo.global.sse.Progress;
import com.soma.yeolo.preference.dto.UserPreferenceRequest;
import com.soma.yeolo.preference.service.UserPreferenceService;
import com.soma.yeolo.tasteprofile.TasteAnalysisFixture;
import com.soma.yeolo.tasteprofile.client.AiTasteProfileClient;
import com.soma.yeolo.tasteprofile.client.ReverseGeocodeClient;
import com.soma.yeolo.tasteprofile.client.dto.AiTasteAnalysis;
import com.soma.yeolo.tasteprofile.domain.GeoLocation;
import com.soma.yeolo.tasteprofile.repository.TasteProfileJpaRepository;
import com.soma.yeolo.user.domain.Provider;
import com.soma.yeolo.user.entity.User;
import com.soma.yeolo.user.repository.UserRepository;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Answers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:streams;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "location.seed.enabled=true",
        "course.static-map.api-key=test-static-key",
        "course.static-map.signing-secret=dGVzdC1zaWduaW5nLXNlY3JldA=="
})
@AutoConfigureMockMvc
class JobStreamsTest {
    private static final String COURSES = "/api/courses";
    private static final String COURSE_EVENTS = COURSES + "/generation/{id}/events";
    private static final String TASTE = "/api/users/me/taste-profile/analysis";
    private static final String TASTE_EVENTS = TASTE + "/{id}/events";
    private static final String BODY = """
            {"destinationCountry":"대한민국","destinationCity":"제주","startDate":"2026-08-01",
             "totalDays":3,"budget":1500000}
            """;
    private String bearer;
    private final UUID id = UUID.randomUUID();
    private UUID userId;

    @Autowired MockMvc mvc;
    @Autowired TasteProfileJpaRepository profiles;
    @Autowired UserRepository users;
    @Autowired UserPreferenceService preference;
    @Autowired PhotoAnalysisConsentService consent;
    @Autowired CourseJpaRepository courses;
    @Autowired JobStore jobs;
    @Autowired RefreshTokenService sessions;
    @MockitoBean AiCourseClient ai;
    @MockitoBean AiTasteProfileClient taste;
    @MockitoBean(answers = Answers.CALLS_REAL_METHODS) ReverseGeocodeClient geocoding;

    @BeforeEach
    void setup() {
        userId = users.saveAndFlush(User.createOAuthUser(Provider.GOOGLE, UUID.randomUUID().toString(),
                null, "사용자", null)).getId();
        bearer = "Bearer " + sessions.issue(userId, ClientPlatform.IOS).accessToken();
        preference.updateMbti(userId, new UserPreferenceRequest("ENFP"));
    }

    private MockHttpServletRequestBuilder start(String path, String key, String body) {
        return post(path).header("Authorization", bearer).header("Idempotency-Key", key)
                .accept(MediaType.TEXT_EVENT_STREAM).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletRequestBuilder events(String path) {
        return get(path, id).header("Authorization", bearer).accept(MediaType.TEXT_EVENT_STREAM);
    }

    private MvcResult stream(MockHttpServletRequestBuilder requestBuilder) throws Exception {
        return mvc.perform(requestBuilder).andExpect(request().asyncStarted()).andReturn();
    }

    private String result(MvcResult result) throws Exception {
        result.getAsyncResult(5000);
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void 미등록_국가명으로_도시_목록을_요청하면_404를_반환한다() throws Exception {
        mvc.perform(get("/api/locations/cities").param("countryName", "타이완"))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @CsvSource({"ko,대만,타이베이", "en,Taiwan,Taipei"})
    void 영문_접두어를_검색하고_응답_그대로_코스를_생성해_저장한다(String language, String country, String city) throws Exception {
        var search = mvc.perform(get("/api/locations/search").param("keyword", "taipe")
                        .header("Authorization", bearer).header("Accept-Language", language))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.results[0].countryName").value(country))
                .andExpect(jsonPath("$.data.results[0].cities[0].cityName").value(city))
                .andReturn();
        var match = new ObjectMapper().readTree(search.getResponse().getContentAsByteArray()).at("/data/results/0");
        String body = BODY.replace("대한민국", match.get("countryName").asText())
                .replace("제주", match.at("/cities/0/cityName").asText());
        when(ai.generateCourse(any(), any())).thenReturn(CourseResultFixture.valid()
                .put("destinationCountry", country).put("destinationCity", city));
        assertThat(result(stream(start(COURSES, id.toString(), body)))).contains("event:complete");
        var saved = courses.findByUserIdOrderByCreatedAtDesc(userId).getFirst();
        assertThat(saved.getDestinationCountry()).isEqualTo(country);
        assertThat(saved.getDestinationCity()).isEqualTo(city);
    }

    @Test
    void 다른_국가의_도시와_일부_이름은_작업_등록과_AI_호출_전에_거절한다() throws Exception {
        for (String body : List.of(BODY.replace("대한민국", "일본"), BODY.replace("제주", "Tokyo"),
                BODY.replace("제주", "제"), BODY.replace("대한민국", "없는나라"))) {
            mvc.perform(start(COURSES, id.toString(), body))
                    .andExpect(status().isBadRequest()).andExpect(request().asyncNotStarted())
                    .andExpect(jsonPath("$.status").value(400));
        }
        mvc.perform(events(COURSE_EVENTS)).andExpect(status().isNotFound());
        verifyNoInteractions(ai);
        assertThat(courses.findByUserIdOrderByCreatedAtDesc(userId)).isEmpty();
    }

    @Test
    void AI에는_등록된_목적지_표시명만_보낸다() throws Exception {
        when(ai.generateCourse(any(), any())).thenReturn(CourseResultFixture.valid());
        String body = BODY.replace("대한민국", " 대한 민국 ").replace("제주", " 제 주 ");
        var generated = stream(start(COURSES, id.toString(), body));
        assertThat(result(generated)).contains("event:complete");
        verify(ai).generateCourse(argThat(input ->
                input.tripCondition().destinationCountry().equals("대한민국")
                        && input.tripCondition().destinationCity().equals("제주")), any());
    }

    @Test
    void 목록에서_사라진_목적지도_기존_작업은_같은_키로_재생한다() throws Exception {
        String prior = BODY.replace("대한민국", "예전국가");
        String hash = RequestHash.of(new ObjectMapper().readTree(prior));
        var previous = jobs.register(new JobKey(userId, id), JobType.COURSE_GENERATION, hash);
        String courseId = UUID.randomUUID().toString();
        jobs.update(previous.job(), JobSnapshot.Status.COMPLETED,
                () -> ApiResponse.success("여행 코스 생성 성공", new CompleteData(courseId)));

        var replay = result(stream(start(COURSES, id.toString(), prior)));
        assertThat(replay).containsOnlyOnce("event:complete").contains(courseId);
        assertThat(result(stream(events(COURSE_EVENTS)))).isEqualTo(replay);
        mvc.perform(start(COURSES, id.toString(), prior.replace("제주", "서울")))
                .andExpect(status().isConflict());
        verifyNoInteractions(ai);
    }

    @Test
    void AI가_다른_도시를_반환하면_저장하지_않고_실패만_재생한다() throws Exception {
        when(ai.generateCourse(any(), any())).thenReturn(CourseResultFixture.valid().put("destinationCity", "서울"));
        assertFailed(result(stream(start(COURSES, id.toString(), BODY))), COURSE_EVENTS);
        assertThat(courses.findByUserIdOrderByCreatedAtDesc(userId)).isEmpty();
        verify(ai).generateCourse(any(), any());
    }

    @Test
    void 좌표_없는_코스를_생성하면_상세에서만_일차별_서명_지도를_제공한다() throws Exception {
        when(ai.generateCourse(any(), any())).thenReturn(CourseResultFixture.valid());
        String events = result(stream(start(COURSES, id.toString(), BODY)));
        assertThat(events).contains("event:complete").doesNotContain("staticmap", "test-static-key");
        var saved = courses.findByUserIdOrderByCreatedAtDesc(userId).getFirst();
        assertThat(saved.getItinerary()).doesNotContain("mapImageUrl", "staticmap", "test-static-key");
        String path = "$.data.course.itinerary.days";
        mvc.perform(get(COURSES + "/{id}", saved.getId()).header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath(path + "[0].mapImageUrl").value(Matchers.startsWith(
                        "https://maps.googleapis.com/maps/api/staticmap?")))
                .andExpect(jsonPath(path + "[0].mapImageUrl").value(Matchers.containsString("ChIJ_SEONGSAN")))
                .andExpect(jsonPath(path + "[1].mapImageUrl").value(Matchers.containsString("ChIJ_HYEOPJAE")))
                .andExpect(jsonPath(path + "[1].mapImageUrl").value(Matchers.containsString("&signature=")))
                .andExpect(jsonPath(path + "[2].mapImageUrl").value(Matchers.nullValue()))
                .andExpect(jsonPath(path + "[2].stops[0].place.placeId").value("ChIJ_JEJU"))
                .andExpect(jsonPath(path + "[2].stops[0].place.category").value("AIRPORT"))
                .andExpect(jsonPath(path + "[0].stops[0].place.placeId").value("ChIJ_SEONGSAN"));
        verifyNoInteractions(geocoding);
    }

    @Test
    void 여러_구독자가_있어도_한_번만_생성하고_최종_이벤트를_각각_전달한다() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(ai.generateCourse(any(), any())).thenAnswer(call -> {
            Consumer<Progress> progress = call.getArgument(1);
            progress.accept(new Progress("NEW_STEP", "진행 중"));
            started.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("테스트 시간 초과");
            }
            progress.accept(new Progress("NEW_STEP", "저장 준비"));
            progress.accept(new Progress("NEW_STEP", "저장 준비"));
            progress.accept(new Progress("NEW_STEP", "진행 중"));
            return CourseResultFixture.valid();
        });
        var first = stream(start(COURSES, id.toString(), BODY));
        MvcResult duplicate;
        MvcResult reconnected;
        try {
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            duplicate = stream(start(COURSES, id.toString(), BODY.replace("1500000", "1500000.0")));
            reconnected = stream(events(COURSE_EVENTS));
            mvc.perform(start(COURSES, id.toString(), BODY.replace("제주", "서울")))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.data").value(Matchers.nullValue()));
            mvc.perform(start(COURSES, UUID.randomUUID().toString(), BODY))
                    .andExpect(status().isConflict()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.data.code").value("JOB_ALREADY_RUNNING"))
                    .andExpect(jsonPath("$.data.jobId").value(id.toString()))
                    .andExpect(jsonPath("$.data.jobStatus").value("RUNNING"))
                    .andExpect(jsonPath("$.data.jobType").value("COURSE_GENERATION"))
                    .andExpect(jsonPath("$.data.step").value("NEW_STEP"))
                    .andExpect(jsonPath("$.data.message").value("진행 중"));
        } finally {
            release.countDown();
        }
        for (var sub : new MvcResult[]{first, duplicate, reconnected}) {
            assertThat(result(sub)).containsSubsequence("진행 중", "저장 준비", "event:complete")
                    .containsOnlyOnce("진행 중").containsOnlyOnce("저장 준비")
                    .containsOnlyOnce("event:complete").contains("courseId").doesNotContain("ChIJ_SEONGSAN");
        }
        var saved = courses.findByUserIdOrderByCreatedAtDesc(userId);
        assertThat(saved).hasSize(1);
        assertThat(saved.getFirst().getItinerary()).contains("ChIJ_SEONGSAN").doesNotContain("latitude");
        String replay = result(stream(events(COURSE_EVENTS)));
        assertThat(replay).containsOnlyOnce("event:complete").contains(saved.getFirst().getId().toString())
                .doesNotContain("event:progress");
        assertThat(result(stream(start(COURSES, id.toString(), BODY)))).isEqualTo(replay);
        verify(ai).generateCourse(any(), any());
    }

    @Test
    void 부족한_사진은_재실행_없이_실패_이벤트를_복구하고_동의를_다시_확인한다() throws Exception {
        consent.save(userId, new PhotoConsentRequest(true, "v1"));
        String photo = """
                {"images":[{"sourceImageId":"photo1","capturedAt":"2026-01-01T10:00:00Z",
                 "latitude":37.5,"longitude":127.0}]}
                """;
        String first = result(stream(start(TASTE, id.toString(), photo)));
        assertThat(first).contains("event:error", "400", "분석 가능한 이미지 메타데이터가 부족합니다.");
        String replay = result(stream(events(TASTE_EVENTS)));
        assertThat(replay).containsOnlyOnce("event:error").contains("400").doesNotContain("progress");
        mvc.perform(events(COURSE_EVENTS)).andExpect(status().isNotFound());
        consent.save(userId, new PhotoConsentRequest(false, "v1"));
        mvc.perform(events(TASTE_EVENTS)).andExpect(status().isForbidden());
        UUID other = users.saveAndFlush(User.createOAuthUser(Provider.GOOGLE, UUID.randomUUID().toString(),
                null, "다른 사용자", null)).getId();
        bearer = "Bearer " + sessions.issue(other, ClientPlatform.WEB).accessToken();
        mvc.perform(events(TASTE_EVENTS)).andExpect(status().isNotFound());
        verifyNoInteractions(taste, geocoding);
    }

    @ParameterizedTest
    @ValueSource(strings = {COURSES, TASTE})
    void 멱등성_키가_없으면_작업을_시작하지_않고_400_JSON을_반환한다(String path) throws Exception {
        String body = path.equals(COURSES) ? BODY : tasteRequest();
        mvc.perform(post(path).header("Authorization", bearer)
                        .accept(MediaType.TEXT_EVENT_STREAM).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(request().asyncNotStarted())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(Matchers.containsString("Idempotency-Key")))
                .andExpect(jsonPath("$.data").value(Matchers.nullValue()));
        verifyNoInteractions(ai, taste, geocoding);
    }

    @ParameterizedTest
    @ValueSource(strings = {COURSES, TASTE})
    void 잘못된_멱등성_키는_SSE_전에_거절한다(String path) throws Exception {
        String body = path.equals(COURSES) ? BODY : tasteRequest();
        for (String invalid : new String[]{"", " ", "1-1-1-1-1", "not-uuid"}) {
            mvc.perform(start(path, invalid, body))
                    .andExpect(status().isBadRequest())
                    .andExpect(request().asyncNotStarted())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.message").value("작업 ID 형식이 올바르지 않습니다."));
        }
        verifyNoInteractions(ai, taste, geocoding);
    }

    @Test
    void 재구독할_때_잘못된_키와_없는_작업은_SSE_전에_거절한다() throws Exception {
        mvc.perform(get(COURSE_EVENTS, "invalid").header("Authorization", bearer))
                .andExpect(status().isBadRequest());
        mvc.perform(events(COURSE_EVENTS)).andExpect(status().isNotFound());
        verifyNoInteractions(ai);
    }

    @Test
    void 빈_일정은_저장하지_않고_실패만_재생한다() throws Exception {
        var invalid = CourseResultFixture.valid();
        invalid.withArray("/itinerary/days").removeAll();
        when(ai.generateCourse(any(), any())).thenReturn(invalid);
        var first = result(stream(start(COURSES, id.toString(), BODY)));
        assertFailed(first, COURSE_EVENTS);
        assertThat(courses.findByUserIdOrderByCreatedAtDesc(userId)).isEmpty();
        verify(ai).generateCourse(any(), any());
    }

    @Test
    void 조회할_수_없는_요약은_저장하지_않고_실패만_재생한다() throws Exception {
        String body = tasteRequest();
        var malformed = new ObjectMapper().readTree("{\"types\":\"format-error\"}");
        when(taste.analyzeBehavior(any(), any())).thenReturn(
                new AiTasteAnalysis(TasteAnalysisFixture.valid().tasteProfile(), malformed));
        var first = result(stream(start(TASTE, id.toString(), body)));
        assertFailed(first, TASTE_EVENTS);
        assertThat(profiles.existsByUserId(userId)).isFalse();
        verify(taste).analyzeBehavior(any(), any());
    }

    private void assertFailed(String first, String path) throws Exception {
        assertThat(first).containsOnlyOnce("event:error").contains("500").doesNotContain("event:complete");
        assertThat(result(stream(events(path)))).containsOnlyOnce("event:error").contains("500")
                .doesNotContain("event:progress", "event:complete");
    }

    private String tasteRequest() {
        consent.save(userId, new PhotoConsentRequest(true, "v1"));
        when(geocoding.reverseGeocode(anyDouble(), anyDouble())).thenReturn(
                new GeoLocation("대한민국", "서울", "서울", "마포구", "마포구 공덕동", List.of("political")));
        return IntStream.range(0, 5).mapToObj(i ->
                """
                {"sourceImageId":"photo%d","capturedAt":"2026-01-01T10:00:00Z","latitude":37.5,"longitude":127.0}
                """.formatted(i)).collect(Collectors.joining(",", "{\"images\":[", "]}"));
    }

    @Test
    void 취향_분석을_한번만_저장하고_결과_ID만_재생한다() throws Exception {
        String body = tasteRequest();
        when(taste.analyzeBehavior(any(), any())).thenAnswer(call -> {
            Consumer<Progress> progress = call.getArgument(1);
            progress.accept(new Progress("SUMMARY", "요약 중"));
            var analysis = TasteAnalysisFixture.valid();
            ((ObjectNode) analysis.summary().get("recommendCity"))
                    .put("countryName", "Taiwan").put("cityName", "Taipei");
            return analysis;
        });
        var start = result(stream(start(TASTE, id.toString(), body)));
        var saved = profiles.findFirstByUserIdOrderByUpdatedAtDesc(userId).orElseThrow();
        assertThat(saved.getSummary()).contains("분석 결과 원문");
        mvc.perform(get("/api/users/me/taste-profile").header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.intro").value("분석 결과 원문"))
                .andExpect(jsonPath("$.data.recommendCity.countryName").value("대만"))
                .andExpect(jsonPath("$.data.recommendCity.cityName").value("타이베이"));
        mvc.perform(get("/api/users/me/taste-profile").header("Authorization", bearer)
                        .header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recommendCity.countryName").value("Taiwan"))
                .andExpect(jsonPath("$.data.recommendCity.cityName").value("Taipei"));
        mvc.perform(get("/api/locations/cities").param("countryName", "Taiwan")
                        .header("Authorization", bearer).header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cities[*].cityName", Matchers.hasItem("Taipei")));
        assertThat(start).contains("요약 중", "tasteProfileId", saved.getId().toString())
                .doesNotContain("분석 결과 원문", "sourceType", "photo0");
        String replay = result(stream(start(TASTE, id.toString(), body)));
        assertThat(replay).containsOnlyOnce("event:complete").contains(saved.getId().toString())
                .doesNotContain("progress", "분석 결과 원문");
        assertThat(result(stream(events(TASTE_EVENTS)))).isEqualTo(replay);
        verify(geocoding, times(5)).reverseGeocode(anyDouble(), anyDouble());
        verify(taste).analyzeBehavior(any(), any());
    }
}
