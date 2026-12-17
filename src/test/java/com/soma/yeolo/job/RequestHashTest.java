package com.soma.yeolo.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.soma.yeolo.course.dto.CourseCreationRequest;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest.ImageMetadata;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RequestHashTest {
    @Test
    void 명세의_UTF8_요청_해시와_일치한다() {
        var course = new CourseCreationRequest("일본", "도쿄", "2027-01-10", 3, new BigDecimal("1500000.00"));
        assertThat(RequestHash.of(course)).isEqualTo("a5e59750bebd6f59d751b94580778c4c040eed245c2513da4843a18fe8a78b86");
        assertThat(RequestHash.of(Map.of("a", List.of(Map.of("b", 5.0, "a", " a ")))))
                .isEqualTo(RequestHash.of(Map.of("a", List.of(Map.of("a", " a ", "b", 5)))))
                .isNotEqualTo(RequestHash.of(Map.of("a", List.of(Map.of("a", "a", "b", 5)))));
    }

    @Test
    void 선별하기_전의_사진과_배열_순서까지_비교한다() {
        var images = IntStream.range(0, 21)
                .mapToObj(i -> new ImageMetadata("photo" + i, "2026-01-01T10:00:00Z", 36.5, 128.0)).toList();
        assertThat(RequestHash.of(new BehaviorAnalysisRequest(images)))
                .isNotEqualTo(RequestHash.of(new BehaviorAnalysisRequest(images.subList(0, 20))))
                .isNotEqualTo(RequestHash.of(new BehaviorAnalysisRequest(images.reversed())));
    }
}
