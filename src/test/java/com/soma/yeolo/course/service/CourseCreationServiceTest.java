package com.soma.yeolo.course.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.course.CourseResultFixture;
import com.soma.yeolo.course.client.AiCourseClient;
import com.soma.yeolo.course.client.dto.AiCourseGenerationRequest;
import com.soma.yeolo.course.domain.Course;
import com.soma.yeolo.course.dto.CourseCreationRequest;
import com.soma.yeolo.course.service.port.CourseRepository;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.sse.Progress;
import com.soma.yeolo.global.sse.SseStream;
import com.soma.yeolo.location.service.DestinationReader.Destination;
import java.util.function.Consumer;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.soma.yeolo.preference.domain.Mbti;
import com.soma.yeolo.preference.service.UserMbtiReader;
import com.soma.yeolo.tasteprofile.domain.SavedTasteProfile;
import com.soma.yeolo.tasteprofile.domain.SourceType;
import com.soma.yeolo.tasteprofile.domain.TasteProfile;
import com.soma.yeolo.tasteprofile.service.port.TasteProfileRepository;
import com.soma.yeolo.user.service.UserLanguageReader;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.SseEventBuilder;

@ExtendWith(MockitoExtension.class)
class CourseCreationServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Mock
    private SseEmitter emitter;

    /** 성향 프로필 영속 포트 fake: 미리 정해둔 최신 프로필을 돌려준다. */
    private static final class FakeTasteProfileRepository implements TasteProfileRepository {
        private Optional<SavedTasteProfile> latest = Optional.empty();

        @Override
        public UUID save(TasteProfile profile) {
            throw new UnsupportedOperationException("코스 생성 테스트에서는 저장을 사용하지 않는다.");
        }

        @Override
        public Optional<SavedTasteProfile> findLatestByUserId(UUID userId) {
            return latest;
        }

        @Override
        public boolean existsByUserId(UUID userId) {
            return latest.isPresent();
        }

        @Override
        public void deleteByUserId(UUID userId) {
            throw new UnsupportedOperationException("코스 생성 테스트에서는 성향 프로필 삭제를 사용하지 않는다.");
        }
    }

    /** 코스 영속 포트 fake: 저장된 도메인을 기록하고 미리 정해둔 id를 돌려준다. */
    private static final class FakeCourseRepository implements CourseRepository {
        private final UUID assignedId = UUID.randomUUID();
        private final List<Course> saved = new ArrayList<>();

        @Override
        public UUID save(Course course) {
            saved.add(course);
            return assignedId;
        }

        @Override
        public java.util.List<com.soma.yeolo.course.domain.SavedCourse> findByUserIdLatestFirst(UUID userId) {
            throw new UnsupportedOperationException("코스 생성 테스트에서는 조회를 사용하지 않는다.");
        }

        @Override
        public java.util.List<com.soma.yeolo.course.domain.SavedCourse> findAllByIdsLatestFirst(
                java.util.Collection<UUID> courseIds) {
            throw new UnsupportedOperationException("코스 생성 테스트에서는 조회를 사용하지 않는다.");
        }

        @Override
        public java.util.Optional<UUID> findRecentCourseId(UUID userId,
                                                           java.util.Collection<UUID> sharedCourseIds) {
            throw new UnsupportedOperationException("코스 생성 테스트에서는 조회를 사용하지 않는다.");
        }

        @Override
        public java.util.Optional<com.soma.yeolo.course.domain.SavedCourse> findById(UUID courseId) {
            throw new UnsupportedOperationException("코스 생성 테스트에서는 조회를 사용하지 않는다.");
        }

        @Override
        public void deleteById(UUID courseId) {
            throw new UnsupportedOperationException("코스 생성 테스트에서는 삭제를 사용하지 않는다.");
        }

        @Override
        public boolean existsByUserId(UUID userId) {
            throw new UnsupportedOperationException("코스 생성 테스트에서는 존재 조회를 사용하지 않는다.");
        }
    }

    /** AI 코스 생성 포트 fake: 정해둔 노드를 반환하거나, 설정 시 예외를 던진다. */
    private static final class FakeAiCourseClient implements AiCourseClient {
        private JsonNode result;
        private BusinessException failure;
        private AiCourseGenerationRequest lastRequest;

        @Override
        public JsonNode generateCourse(AiCourseGenerationRequest request, Consumer<Progress> progress) {
            lastRequest = request;
            if (failure != null) {
                throw failure;
            }
            return result;
        }
    }

    /** MBTI 조회 포트 fake: 미리 정해둔 값을 돌려준다(미입력이면 빈 값). */
    private static final class FakeUserMbtiReader implements UserMbtiReader {
        private Mbti mbti;

        @Override
        public Optional<Mbti> findMbti(UUID userId) {
            return Optional.ofNullable(mbti);
        }
    }

    private final FakeTasteProfileRepository tasteProfiles = new FakeTasteProfileRepository();
    private final FakeCourseRepository courses = new FakeCourseRepository();
    private final FakeAiCourseClient aiClient = new FakeAiCourseClient();
    private final FakeUserMbtiReader mbtiReader = new FakeUserMbtiReader();
    /** 언어 설정 포트 fake: 고정 언어를 돌려준다(기본 ko). */
    private String userLanguage = "ko";
    private final UserLanguageReader languageReader = new UserLanguageReader() {
        @Override
        public String findLanguage(UUID userId) {
            return userLanguage;
        }

        @Override
        public Optional<String> findStoredLanguage(UUID userId) {
            return Optional.ofNullable(userLanguage);
        }
    };

    private CourseCreationService service() {
        return new CourseCreationService(mbtiReader, tasteProfiles, languageReader, aiClient,
                new CourseAssembler(), courses, (country, city) -> Optional.of(new Destination(country, city)));
    }

    private CourseCreationRequest request() {
        return new CourseCreationRequest("대한민국", "제주", "2026-08-01", 3, BigDecimal.valueOf(500_000));
    }

    private SavedTasteProfile savedProfile(UUID userId) {
        return new SavedTasteProfile(UUID.randomUUID(), userId, SourceType.BEHAVIOR, Instant.now(),
                "{\"sourceType\":\"behavior\"}", null);
    }

    @Test
    void 성공하면_두_progress와_complete를_보내고_코스를_저장한다() throws Exception {
        UUID userId = UUID.randomUUID();
        tasteProfiles.latest = Optional.of(savedProfile(userId));
        aiClient.result = CourseResultFixture.valid();

        service().create(userId, request()).streamTo(new SseStream(emitter));

        // LOADING_TASTE_PREFERENCE + GENERATING_COURSE + complete = send 3회, 정상 종료
        verify(emitter, times(3)).send(any(SseEventBuilder.class));
        assertThat(courses.saved).hasSize(1);
        assertThat(courses.saved.getFirst().userId()).isEqualTo(userId);
        assertThat(courses.saved.getFirst().title()).isEqualTo("2박 3일 제주 힐링 코스");
        assertThat(courses.saved.getFirst().totalCost()).isEqualTo(350_000L);
        // AI 계약(API-AI-2 개정)에서 대표 이미지가 빠졌으므로 없으면 null로 저장된다.
        assertThat(courses.saved.getFirst().coverImageUrl()).isNull();
        verify(emitter).complete();
    }

    @Test
    void 좌표가_없어도_Google_Place_ID를_그대로_저장한다() throws Exception {
        UUID userId = UUID.randomUUID();
        tasteProfiles.latest = Optional.of(savedProfile(userId));
        aiClient.result = CourseResultFixture.valid();

        service().create(userId, request()).streamTo(new SseStream(emitter));

        JsonNode place = MAPPER.readTree(courses.saved.getFirst().itineraryJson())
                .path("days").get(0).path("stops").get(0).path("place");
        assertThat(place.path("placeId").asText()).isEqualTo("ChIJ_SEONGSAN");
        assertThat(place.has("latitude")).isFalse();
        assertThat(place.has("longitude")).isFalse();
    }

    @Test
    void 저장_후에도_AI가_준_stop_비용이_보존된다() throws Exception {
        UUID userId = UUID.randomUUID();
        tasteProfiles.latest = Optional.of(savedProfile(userId));
        aiClient.result = CourseResultFixture.valid();

        service().create(userId, request()).streamTo(new SseStream(emitter));

        JsonNode stop = MAPPER.readTree(courses.saved.getFirst().itineraryJson())
                .path("days").get(0).path("stops").get(0);
        assertThat(stop.path("cost").asInt()).isEqualTo(5000);
    }

    /** DOM-3: MBTI·취향 분석 결과가 <b>둘 다</b> 없을 때만 생성할 수 없다. */
    @Test
    void MBTI와_성향_프로필이_모두_없으면_error를_보내고_AI를_호출하지_않는다() throws Exception {
        UUID userId = UUID.randomUUID();
        tasteProfiles.latest = Optional.empty();
        mbtiReader.mbti = null;

        service().create(userId, request()).streamTo(new SseStream(emitter));

        // LOADING progress(1) + error(1) = send 2회
        verify(emitter, times(2)).send(any(SseEventBuilder.class));
        assertThat(aiClient.lastRequest).isNull();
        assertThat(courses.saved).isEmpty();
        verify(emitter).complete();
    }

    /** 명세 개정(2026-10): 예산은 유형이 아니라 금액({@code budget})으로 AI에 전달된다. */
    @Test
    void 예산_금액이_AI_요청의_budget으로_실린다() throws Exception {
        UUID userId = UUID.randomUUID();
        tasteProfiles.latest = Optional.of(savedProfile(userId));
        aiClient.result = CourseResultFixture.valid();

        service().create(userId, request()).streamTo(new SseStream(emitter));

        assertThat(aiClient.lastRequest.tripCondition().budget()).isEqualByComparingTo(BigDecimal.valueOf(500_000));
    }

    /** 2026-10 개정(API-AI-2): 사용자의 선호 언어가 AI 요청의 language 로 실린다. */
    @Test
    void 사용자_언어가_AI_요청의_language로_실린다() throws Exception {
        UUID userId = UUID.randomUUID();
        tasteProfiles.latest = Optional.of(savedProfile(userId));
        aiClient.result = CourseResultFixture.valid();
        userLanguage = "en";

        service().create(userId, request()).streamTo(new SseStream(emitter));

        assertThat(aiClient.lastRequest.language()).isEqualTo("en");
    }

    /** 인수 기준: 저장된 MBTI가 내부 AI 코스 생성 요청에 포함된다. */
    @Test
    void 저장된_MBTI가_AI_요청에_실린다() throws Exception {
        UUID userId = UUID.randomUUID();
        tasteProfiles.latest = Optional.of(savedProfile(userId));
        mbtiReader.mbti = Mbti.ENFP;
        aiClient.result = CourseResultFixture.valid();

        service().create(userId, request()).streamTo(new SseStream(emitter));

        assertThat(aiClient.lastRequest.mbti()).isEqualTo("ENFP");
        assertThat(aiClient.lastRequest.tasteProfile()).isNotNull();
    }

    /** DOM-3: 둘 중 하나만 있어도 생성한다 — 취향 분석 없이 MBTI만 입력한 사용자(FUN-8 경로). */
    @Test
    void 성향_프로필이_없어도_MBTI가_있으면_코스를_생성한다() throws Exception {
        UUID userId = UUID.randomUUID();
        tasteProfiles.latest = Optional.empty();
        mbtiReader.mbti = Mbti.INTJ;
        aiClient.result = CourseResultFixture.valid();

        service().create(userId, request()).streamTo(new SseStream(emitter));

        assertThat(aiClient.lastRequest.mbti()).isEqualTo("INTJ");
        assertThat(aiClient.lastRequest.tasteProfile()).isNull();
        assertThat(courses.saved).hasSize(1);
        verify(emitter).complete();
    }

    /** MBTI 미입력 사용자는 기존처럼 취향 분석 결과만으로 생성한다 — mbti는 명세대로 null. */
    @Test
    void MBTI가_없으면_AI_요청의_mbti는_null이다() throws Exception {
        UUID userId = UUID.randomUUID();
        tasteProfiles.latest = Optional.of(savedProfile(userId));
        mbtiReader.mbti = null;
        aiClient.result = CourseResultFixture.valid();

        service().create(userId, request()).streamTo(new SseStream(emitter));

        assertThat(aiClient.lastRequest.mbti()).isNull();
        assertThat(aiClient.lastRequest.tasteProfile()).isNotNull();
        assertThat(courses.saved).hasSize(1);
    }

    @Test
    void AI_생성_실패시_error를_보내고_저장하지_않는다() throws Exception {
        UUID userId = UUID.randomUUID();
        tasteProfiles.latest = Optional.of(savedProfile(userId));
        aiClient.failure = new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR);

        service().create(userId, request()).streamTo(new SseStream(emitter));

        // LOADING(1) + GENERATING(2) + error(3) = send 3회
        verify(emitter, times(3)).send(any(SseEventBuilder.class));
        assertThat(courses.saved).isEmpty();
        verify(emitter).complete();
    }

    @Test
    void AI가_목적지_국가를_변경하면_코스를_저장하지_않는다() throws Exception {
        mbtiReader.mbti = Mbti.ENFP;
        aiClient.result = CourseResultFixture.valid().put("destinationCountry", "일본");
        assertThatThrownBy(() -> service().create(UUID.randomUUID(), request()).prepare(p -> {}))
                .isInstanceOfSatisfying(BusinessException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_COURSE_GENERATION_ERROR));
        assertThat(courses.saved).isEmpty();
    }

    @Test
    void 입력과_기간이_다른_정상_형식의_일정도_거절한다() throws Exception {
        UUID userId = UUID.randomUUID();
        mbtiReader.mbti = Mbti.ENFP;
        aiClient.result = CourseResultFixture.valid();
        var otherDays = new CourseCreationRequest("대한민국", "제주", "2026-08-01", 2, BigDecimal.TEN);
        var otherStart = new CourseCreationRequest("대한민국", "제주", "2026-08-02", 3, BigDecimal.TEN);
        for (var different : List.of(otherDays, otherStart)) {
            assertThatThrownBy(() -> service().create(userId, different).prepare(p -> {}))
                    .isInstanceOfSatisfying(BusinessException.class, e ->
                            assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_COURSE_GENERATION_ERROR));
        }
        assertThat(courses.saved).isEmpty();
    }

    /** 형식(정규식)은 통과하지만 달력에 없는 날짜는 정규화 단계에서 400으로 끊는다. */
    @Test
    void 잘못된_날짜는_스트림을_열기_전에_거절한다() throws Exception {
        UUID userId = UUID.randomUUID();
        CourseCreationRequest invalid =
                new CourseCreationRequest("대한민국", "제주", "2026-13-40", 3, BigDecimal.valueOf(500_000));

        assertThatThrownBy(() -> service().create(userId, invalid))
                .isInstanceOfSatisfying(BusinessException.class, e ->
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_COURSE_CONDITION));
        assertThat(aiClient.lastRequest).isNull();
        assertThat(courses.saved).isEmpty();
    }
}
