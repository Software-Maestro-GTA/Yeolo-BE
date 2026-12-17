package com.soma.yeolo.course.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.course.dto.Itinerary;

/** AI 일정과 저장 JSON은 같은 장소 식별자를 사용한다. 상세 조회 전용 지도 URL은 저장하거나 읽지 않는다. */
final class ItineraryStorageJson {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    static {
        MAPPER.configOverride(Itinerary.Day.class)
                .setIgnorals(JsonIgnoreProperties.Value.forIgnoredProperties("mapImageUrl"));
    }

    private ItineraryStorageJson() {
    }

    /** 저장하기 전에 상세 응답으로 읽을 수 있는지 확인하고 계약 필드만 남긴다. */
    static String write(JsonNode itinerary) throws JsonProcessingException {
        return MAPPER.writeValueAsString(MAPPER.treeToValue(itinerary, Itinerary.class));
    }

    static Itinerary read(String itineraryJson) throws JsonProcessingException {
        return MAPPER.readValue(itineraryJson, Itinerary.class);
    }
}
