package com.soma.yeolo.course.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.course.client.AiCourseClient;
import com.soma.yeolo.course.client.dto.AiCourseGenerationRequest;
import com.soma.yeolo.course.domain.Course;
import com.soma.yeolo.course.domain.TripCondition;
import com.soma.yeolo.course.dto.CourseCreationEvents.CompleteData;
import com.soma.yeolo.course.dto.CourseCreationRequest;
import com.soma.yeolo.course.service.port.CourseRepository;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.response.ApiResponse;
import com.soma.yeolo.global.sse.Progress;
import com.soma.yeolo.job.JobTask;
import com.soma.yeolo.location.service.DestinationReader;
import com.soma.yeolo.preference.domain.Mbti;
import com.soma.yeolo.preference.service.UserMbtiReader;
import com.soma.yeolo.tasteprofile.domain.SavedTasteProfile;
import com.soma.yeolo.tasteprofile.service.port.TasteProfileRepository;
import com.soma.yeolo.user.service.UserLanguageReader;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 사용자 선호를 불러오고 AI 코스를 검증한 뒤 저장 함수를 반환한다. */
@Service
@RequiredArgsConstructor
public class CourseCreationService {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final UserMbtiReader userMbtiReader;
    private final TasteProfileRepository tasteProfileRepository;
    private final UserLanguageReader userLanguageReader;
    private final AiCourseClient aiCourseClient;
    private final CourseAssembler courseAssembler;
    private final CourseRepository courseRepository;
    private final DestinationReader destinations;

    public JobTask create(UUID userId, CourseCreationRequest request) {
        TripCondition condition = normalize(request);
        return progress -> {
            progress.accept(new Progress("LOADING_TASTE_PREFERENCE", "사용자 정보를 불러오는 중입니다."));
            // DOM-3: MBTI 또는 취향 분석 결과 중 하나 이상이면 생성할 수 있고, 둘 다 있으면 함께
            // 반영한다. 따라서 각각은 없어도 되고, 둘 다 없을 때만 404로 끊는다.
            Mbti mbti = userMbtiReader.findMbti(userId).orElse(null);
            JsonNode tasteProfile = tasteProfileRepository.findLatestByUserId(userId)
                    .map(SavedTasteProfile::profileJson)
                    .map(this::parseProfile)
                    .orElse(null);
            if (mbti == null && tasteProfile == null) {
                throw new BusinessException(ErrorCode.USER_PREFERENCE_NOT_FOUND);
            }

            progress.accept(new Progress("GENERATING_COURSE", "개인 맞춤형 여행 코스를 생성 중입니다."));
            var input = AiCourseGenerationRequest.of(userId, userLanguageReader.findLanguage(userId),
                    mbti, tasteProfile, condition);
            JsonNode courseNode = aiCourseClient.generateCourse(input, progress);
            Course course = courseAssembler.toDomain(userId, courseNode);
            // API-AI-2는 전달한 목적지 표시명과 기간을 그대로 돌려준다.
            if (!course.destinationCountry().equals(condition.destinationCountry())
                    || !course.destinationCity().equals(condition.destinationCity())
                    || course.totalDays() != condition.totalDays() || !course.startDate().equals(condition.startDate())) {
                throw new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR);
            }
            return () -> ApiResponse.success("여행 코스 생성 성공",
                    new CompleteData(courseRepository.save(course).toString()));
        };
    }

    /** 요청 문자열 조건을 검증·파싱된 도메인 조건으로 정규화한다. (FUN-6) */
    private TripCondition normalize(CourseCreationRequest request) {
        var destination = destinations.findDestination(request.destinationCountry(), request.destinationCity())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_COURSE_CONDITION));
        try {
            return new TripCondition(
                    destination.countryName(),
                    destination.cityName(),
                    LocalDate.parse(request.startDate()),
                    request.totalDays(),
                    request.budget()
            );
        } catch (DateTimeParseException | IllegalArgumentException e) {
            // 달력에 없는 날짜, 양수가 아닌 예산(TripCondition 불변식) 모두 잘못된 입력이다.
            throw new BusinessException(ErrorCode.INVALID_COURSE_CONDITION, e);
        }
    }

    private JsonNode parseProfile(String profileJson) {
        try {
            return OBJECT_MAPPER.readTree(profileJson);
        } catch (Exception e) {
            // 저장된 성향 JSON이 손상된 예외적 상황 — 500으로 노출한다.
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, e);
        }
    }
}
