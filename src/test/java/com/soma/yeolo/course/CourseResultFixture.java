package com.soma.yeolo.course;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** 좌표와 지도가 없고 방문 팁이 비어 있는 정상 API-AI-2 결과. */
public final class CourseResultFixture {
    private static final ObjectMapper JSON = new ObjectMapper();

    private CourseResultFixture() {}

    public static ObjectNode valid() throws JsonProcessingException {
        return (ObjectNode) JSON.readTree("""
                {
                  "title":"2박 3일 제주 힐링 코스","destinationCountry":"대한민국","destinationCity":"제주",
                  "startDate":"2026-08-01","totalDays":3,"totalCost":350000,"tags":["힐링","카페"],
                  "itinerary":{"days":[
                    {"day":1,"date":"2026-08-01","stops":[
                      {"sequence":1,"stayMinutes":60,"memo":"","reason":"","cost":5000,
                       "place":{"placeId":"ChIJ_SEONGSAN","placeName":"성산일출봉","category":"NATURE"}}]},
                    {"day":2,"date":"2026-08-02","stops":[
                      {"sequence":1,"stayMinutes":90,"memo":"산책","reason":"풍경","cost":0,
                       "place":{"placeId":"ChIJ_HYEOPJAE","placeName":"협재해변","category":"NATURE"}}]},
                    {"day":3,"date":"2026-08-03","stops":[
                      {"sequence":1,"stayMinutes":30,"memo":"","reason":"","cost":0,
                       "place":{"placeId":"ChIJ_JEJU","placeName":"제주공항","category":"AIRPORT"}}]}
                  ]}
                }
                """);
    }
}
