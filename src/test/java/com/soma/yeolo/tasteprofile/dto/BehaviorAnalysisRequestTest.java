package com.soma.yeolo.tasteprofile.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest.ImageMetadata;
import jakarta.validation.Validation;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class BehaviorAnalysisRequestTest {

    @Test
    void 누락된_항목과_잘못된_촬영시각_또는_좌표는_요청_검증에서_거절한다() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            String valid = "2026-01-01T00:00:00Z";
            assertThat(validator.validate(new BehaviorAnalysisRequest(Collections.singletonList(null)))).isNotEmpty();
            for (ImageMetadata invalid : List.of(
                    new ImageMetadata(" ", valid, 0.0, 0.0),
                    new ImageMetadata("A", "2026-01-01T00:00:00", 0.0, 0.0),
                    new ImageMetadata("A", "2026-02-30T00:00:00Z", 0.0, 0.0),
                    new ImageMetadata("A", valid, 90.01, 0.0),
                    new ImageMetadata("A", valid, 0.0, -180.01),
                    new ImageMetadata("A", valid, Double.NaN, 0.0))) {
                assertThat(validator.validate(new BehaviorAnalysisRequest(List.of(invalid)))).isNotEmpty();
            }
        }
    }

    @Test
    void 구버전_20건_초과_호환과_해시에_사용하는_원본_필드를_보존한다() {
        List<ImageMetadata> images = IntStream.range(0, 21)
                .mapToObj(i -> new ImageMetadata("id-" + i, "2026-01-01T09:00:00+09:00", -90.0, 180.0))
                .toList();
        var request = new BehaviorAnalysisRequest(images);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(request)).isEmpty();
        }
        var tree = new ObjectMapper().valueToTree(request);
        assertThat(tree.path("images").size()).isEqualTo(21);
        assertThat(tree.path("images").path(0).properties()).extracting(java.util.Map.Entry::getKey)
                .containsExactlyInAnyOrder("sourceImageId", "capturedAt", "latitude", "longitude");
    }
}
