package com.soma.yeolo.course.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.course.client.ExchangeRateProperties;
import com.soma.yeolo.course.client.GoogleStaticMap;
import com.soma.yeolo.course.service.CourseAssembler;
import com.soma.yeolo.course.service.CourseQueryService;
import com.soma.yeolo.course.service.port.CourseSharing;
import com.soma.yeolo.global.config.JpaAuditingConfig;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;

@DataJpaTest
@Import(JpaAuditingConfig.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CourseItineraryPersistenceTest {

    @Autowired
    private CourseJpaRepository courses;

    @Autowired
    private EntityManager entityManager;

    @Test
    void 좌표_없는_AI_코스를_저장하고_상세_조회까지_장소_ID를_보존한다() throws Exception {
        var userId = UUID.randomUUID();
        var repository = new CourseRepositoryImpl(courses);
        var mapper = new ObjectMapper();
        var aiCourse = mapper.readTree("""
                {"title":"제주 여행","destinationCountry":"대한민국","destinationCity":"제주",
                 "startDate":"2026-08-01","totalDays":1,"totalCost":5000,"tags":["자연"],
                 "itinerary":{"days":[{"day":1,"date":"2026-08-01","stops":[
                   {"sequence":1,"stayMinutes":90,"memo":"일출","reason":"대표 명소","cost":5000,
                    "place":{"placeId":"ChIJN1t_tDeuEmsRUsoyG83frY4","placeName":"성산일출봉","category":"NATURE"}}
                 ]}]}}
                """);

        UUID courseId = repository.save(new CourseAssembler().toDomain(userId, aiCourse));
        entityManager.flush();
        entityManager.clear();

        var stored = repository.findById(courseId).orElseThrow();
        assertThat(mapper.readTree(stored.itineraryJson())).isEqualTo(aiCourse.get("itinerary"));
        var service = new CourseQueryService(repository, mock(CourseSharing.class), course -> null,
                country -> Optional.empty(), (from, to) -> Optional.empty(),
                new ExchangeRateProperties("KRW", "stub", null, null, Duration.ZERO),
                new GoogleStaticMap("", ""));
        var detail = service.getCourse(userId, courseId);
        var response = mapper.readTree(JsonMapper.builder().build().writeValueAsString(detail));
        var day = response.at("/course/itinerary/days/0");
        assertThat(day.path("mapImageUrl").isNull()).isTrue();
        assertThat(day.path("stops")).isEqualTo(aiCourse.at("/itinerary/days/0/stops"));
    }
}
