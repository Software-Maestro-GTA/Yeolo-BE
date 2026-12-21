package com.soma.yeolo.tasteprofile.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 이미지 메타데이터 기반 취향 분석 요청 (API-PREF-3 Request Body).
 * 개인정보 수집·활용 동의 여부는 서버가 요청 처리 전에 검증한다(REQ-8) — 클라이언트 선행 안내와
 * 별개로, 미동의 요청은 컨트롤러에서 403으로 차단된다.
 */
public record BehaviorAnalysisRequest(
        @NotEmpty(message = "분석 가능한 이미지 메타데이터가 부족합니다.")
        @Valid
        List<@NotNull(message = "사진 메타데이터가 비어 있습니다.") ImageMetadata> images
) {

    /**
     * 사진 한 장의 EXIF 기반 메타데이터 (API-PREF-3).
     *
     * @param sourceImageId 클라이언트 이미지 식별자
     * @param capturedAt    ISO-8601 촬영 시각(UTC)
     * @param latitude      촬영 위도
     * @param longitude     촬영 경도
     */
    public record ImageMetadata(
            @NotBlank(message = "sourceImageId는 필수입니다.")
            String sourceImageId,

            @NotBlank(message = "capturedAt은 필수입니다.")
            String capturedAt,

            @NotNull(message = "latitude는 필수입니다.")
            @DecimalMin(value = "-90", message = "latitude는 -90 이상이어야 합니다.")
            @DecimalMax(value = "90", message = "latitude는 90 이하여야 합니다.")
            Double latitude,

            @NotNull(message = "longitude는 필수입니다.")
            @DecimalMin(value = "-180", message = "longitude는 -180 이상이어야 합니다.")
            @DecimalMax(value = "180", message = "longitude는 180 이하여야 합니다.")
            Double longitude
    ) {
        /** UTC 이외의 오프셋도 보낸 구버전 앱을 지원한다. 이 검증 결과 자체는 요청 해시에서 제외한다. */
        @JsonIgnore
        @AssertTrue(message = "capturedAt은 UTC 또는 오프셋을 포함한 ISO-8601 시각이어야 합니다.")
        public boolean isCapturedAtValid() {
            if (capturedAt == null || capturedAt.isBlank()) {
                return true;  // @NotBlank가 처리한다.
            }
            try {
                OffsetDateTime.parse(capturedAt);
                return true;
            } catch (DateTimeParseException e) {
                return false;
            }
        }
    }
}
