package com.soma.yeolo.course.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** 코스 상세의 일정. 지도 URL은 상세 응답에만 포함하고 지도 없이도 일정을 제공한다. */
public record Itinerary(List<Day> days) {

    public record Day(
            Integer day,
            String date,
            @JsonInclude(JsonInclude.Include.ALWAYS) String mapImageUrl,
            List<Stop> stops
    ) {
    }

    public record Stop(
            Integer sequence,
            Integer stayMinutes,
            String memo,
            String reason,
            Integer cost,
            Place place
    ) {
    }

    /** {@code placeId}는 AI가 반환한 Google Place ID 원문이다. */
    public record Place(String placeId, String placeName, String category) {
    }
}
