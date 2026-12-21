package com.soma.yeolo.course.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.soma.yeolo.course.domain.Course;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * AI가 산출한 {@code course} JSON을 저장용 {@link Course} 도메인으로 조립한다. 목록·상세에 쓰이는
 * 상위 정보는 승격 추출하고, 일자·방문지는 API-AI-2의 일정 구조로 저장한다.
 *
 * <p>필수 값 누락·형식 오류 등 AI 응답이 저장 가능한 형태가 아니면
 * {@code AI_COURSE_GENERATION_ERROR}(500)로 노출한다.
 */
@Slf4j
@Component
public class CourseAssembler {

    /** AI 코스 노드를 소유자에 연결된 코스 도메인으로 변환한다. */
    public Course toDomain(UUID userId, JsonNode course) {
        if (course == null || !course.isObject()) {
            throw new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR);
        }
        LocalDate startDate = parseDate(requireText(course, "startDate"));
        int totalDays = requireInteger(course, "totalDays", 1);
        return new Course(
                userId,
                requireText(course, "title"),
                requireText(course, "destinationCountry"),
                requireText(course, "destinationCity"),
                // 대표 이미지는 AI 계약(API-AI-2 개정)에서 빠졌지만 목록 응답에는 남아 있다.
                // AI가 주면 담고 아니면 null — 없다고 코스 생성을 실패시키지 않는다.
                text(course, "coverImageUrl"),
                startDate,
                totalDays,
                // 총 비용은 계획용 예상치(DOM-5)라 없어도 코스는 성립한다.
                longValue(course, "totalCost"),
                stringList(course, "tags"),
                itineraryJson(course.path("itinerary"), startDate, totalDays)
        );
    }

    private String requireText(JsonNode node, String field) {
        String value = node.path(field).textValue();
        if (value == null || value.isBlank()) {
            throw new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR);
        }
        return value;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return (value == null || value.isNull()) ? null : value.asText();
    }

    private int requireInteger(JsonNode node, String field, int minimum) {
        JsonNode value = node.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < minimum) {
            throw new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR);
        }
        return value.intValue();
    }

    /**
     * 없거나 null이면 null. 숫자(소수는 0 방향으로 절삭)와 숫자 문자열("350000")은 받고, 그 밖의 값은
     * 계약 이탈이므로 경고를 남기고 null로 둔다 — 비용은 예상치라 코스 생성을 실패시키지는 않는다.
     */
    private Long longValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isNumber()) {
            return value.longValue();
        }
        if (value.isTextual()) {
            try {
                return new BigDecimal(value.asText().strip()).longValue();
            } catch (NumberFormatException ignored) {
                // 아래 경고로 떨어진다.
            }
        }
        log.warn("AI 코스의 {} 값이 숫자가 아니라 무시한다: {}", field, value);
        return null;
    }

    private LocalDate parseDate(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR, e);
        }
    }

    private List<String> stringList(JsonNode node, String field) {
        JsonNode array = node.get(field);
        if (array == null || !array.isArray()) {
            return List.of();
        }
        List<String> result = new ArrayList<>(array.size());
        array.forEach(item -> result.add(item.asText()));
        return result;
    }

    /** AI의 일차와 방문 순서는 각각 1부터 시작한다. 날짜와 일수는 코스 전체 기간과 맞아야 한다. */
    private String itineraryJson(JsonNode itinerary, LocalDate startDate, int totalDays) {
        JsonNode days = itinerary.path("days");
        if (!days.isArray() || days.size() != totalDays) {
            throw new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR);
        }
        for (int i = 0; i < days.size(); i++) {
            JsonNode day = days.get(i);
            JsonNode stops = day.path("stops");
            if (requireInteger(day, "day", 1) != i + 1
                    || !startDate.plusDays(i).toString().equals(day.path("date").textValue())
                    || !stops.isArray() || stops.isEmpty()) {
                throw new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR);
            }
            for (int j = 0; j < stops.size(); j++) {
                validateStop(stops.get(j), j + 1);
            }
        }
        try {
            return ItineraryStorageJson.write(itinerary);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR, e);
        }
    }

    private void validateStop(JsonNode stop, int sequence) {
        // 팁이나 추천 사유를 생성하지 못한 정상 코스에서는 두 값이 빈 문자열일 수 있다.
        if (requireInteger(stop, "sequence", 1) != sequence
                || !stop.path("memo").isTextual() || !stop.path("reason").isTextual()) {
            throw new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR);
        }
        requireInteger(stop, "stayMinutes", 1);
        requireInteger(stop, "cost", 0);
        JsonNode place = stop.path("place");
        String placeId = requireText(place, "placeId");
        if (placeId.startsWith("places/") || placeId.chars().anyMatch(Character::isWhitespace)) {
            throw new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR);
        }
        requireText(place, "placeName");
        requireText(place, "category");
    }
}
