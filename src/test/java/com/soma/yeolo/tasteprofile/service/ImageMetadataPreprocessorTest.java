package com.soma.yeolo.tasteprofile.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.tasteprofile.client.ReverseGeocodeClient;
import com.soma.yeolo.tasteprofile.domain.GeoLocation;
import com.soma.yeolo.tasteprofile.domain.PreprocessedImage;
import com.soma.yeolo.tasteprofile.domain.TimeBucket;
import com.soma.yeolo.tasteprofile.domain.Weekday;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest.ImageMetadata;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ImageMetadataPreprocessorTest {

    private static final GeoLocation LOCATION = new GeoLocation(
            "대한민국", "서귀포시", "제주특별자치도", "성산읍", "대한민국 제주특별자치도 서귀포시 성산읍",
            List.of("political"));

    @Mock
    private ReverseGeocodeClient reverseGeocodeClient;

    private ImageMetadataPreprocessor preprocessor() {
        // 실제 전송만 모의하고 포트의 요청 직전 검사 경로는 그대로 거친다.
        return new ImageMetadataPreprocessor(reverseGeocodeClient::reverseGeocode);
    }

    private List<ImageMetadata> photos(int count) {
        return IntStream.rangeClosed(1, count)
                .mapToObj(id -> new ImageMetadata("img-" + id, "2026-07-14T10:00:00+09:00", 33.45, 126.94))
                .toList();
    }

    @Test
    void 다섯_장의_위치와_시간맥락을_결합하고_중복_ID는_한_번만_처리한다() {
        when(reverseGeocodeClient.reverseGeocode(anyDouble(), anyDouble())).thenReturn(LOCATION);
        List<ImageMetadata> images = new ArrayList<>(photos(5));
        images.add(new ImageMetadata("img-1", "2026-07-20T10:00:00Z", 37.54, 126.95));

        List<PreprocessedImage> result = preprocessor().preprocess(images, () -> {});

        verify(reverseGeocodeClient, times(5)).reverseGeocode(33.45, 126.94);
        assertThat(result).extracting(PreprocessedImage::sourceImageId)
                .containsExactly("img-1", "img-2", "img-3", "img-4", "img-5");
        PreprocessedImage image = result.getFirst();
        assertThat(image.location()).isEqualTo(LOCATION);
        assertThat(image.timeContext().dayOfWeek()).isEqualTo(Weekday.TUE);
        assertThat(image.timeContext().timeBucket()).isEqualTo(TimeBucket.MORNING);
    }

    @Test
    void 중복_ID를_빼고_다섯_장_미만이면_역지오코딩도_호출하지_않는다() {
        List<ImageMetadata> images = new ArrayList<>(photos(4));
        images.add(images.getFirst());

        assertInsufficient(images);
        assertInsufficient(List.of());
        verifyNoInteractions(reverseGeocodeClient);
    }

    @Test
    void 위치가_불완전한_사진은_제외하고_나머지로_분석한다() {
        when(reverseGeocodeClient.reverseGeocode(anyDouble(), anyDouble()))
                .thenReturn(new GeoLocation(null, null, null, null, null, List.of()))
                .thenReturn(LOCATION);

        List<PreprocessedImage> result = preprocessor().preprocess(photos(6), () -> {});

        assertThat(result).extracting(PreprocessedImage::sourceImageId)
                .containsExactly("img-2", "img-3", "img-4", "img-5", "img-6");
    }

    @Test
    void 위치가_불완전한_사진을_제외한_후_다섯_장_미만이면_실패한다() {
        when(reverseGeocodeClient.reverseGeocode(anyDouble(), anyDouble()))
                .thenReturn(new GeoLocation("대한민국", null, "서울특별시", "마포구", "공덕동", List.of()))
                .thenReturn(LOCATION);

        assertInsufficient(photos(5));
        verify(reverseGeocodeClient, times(1)).reverseGeocode(anyDouble(), anyDouble());
    }

    @Test
    void 구버전_요청은_연사에_치우치지_않도록_날짜와_위치를_고려해_최대_20장만_역지오코딩한다() {
        when(reverseGeocodeClient.reverseGeocode(anyDouble(), anyDouble())).thenReturn(LOCATION);
        List<ImageMetadata> images = new ArrayList<>(photos(50));
        images.add(new ImageMetadata("다른 장소", "2026-07-14T02:00:00Z", 37.54, 126.95));
        images.add(new ImageMetadata("다른 날짜", "2026-08-01T01:00:00Z", 33.45, 126.94));
        List<ImageMetadata> original = List.copyOf(images);

        List<PreprocessedImage> result = preprocessor().preprocess(images, () -> {});

        assertThat(result).extracting(PreprocessedImage::sourceImageId)
                .hasSize(20).doesNotHaveDuplicates().contains("다른 장소", "다른 날짜");
        verify(reverseGeocodeClient, times(20)).reverseGeocode(anyDouble(), anyDouble());
        assertThat(images).containsExactlyElementsOf(original);
    }

    @Test
    void 날짜만_20일을_넘어도_처음과_마지막_날을_모두_포함하고_불완전한_위치는_추가_조회하지_않는다() {
        when(reverseGeocodeClient.reverseGeocode(anyDouble(), anyDouble()))
                .thenReturn(LOCATION)
                .thenReturn(new GeoLocation(null, null, null, null, null, List.of()))
                .thenReturn(LOCATION);
        Instant firstDay = Instant.parse("2026-06-01T02:00:00Z");
        List<ImageMetadata> images = IntStream.range(0, 40)
                .mapToObj(day -> new ImageMetadata("img-" + day, firstDay.plus(day, ChronoUnit.DAYS).toString(),
                        33.45, 126.94))
                .toList().reversed();

        List<PreprocessedImage> result = preprocessor().preprocess(images, () -> {});

        assertThat(result).extracting(PreprocessedImage::sourceImageId)
                .hasSize(19).contains("img-0", "img-39");
        verify(reverseGeocodeClient, times(20)).reverseGeocode(anyDouble(), anyDouble());
    }

    @Test
    void 촬영_시각이_잘못되면_위치_조회_전에_실패한다() {
        List<ImageMetadata> images = new ArrayList<>(photos(4));
        images.add(new ImageMetadata("img-5", "not-a-date", 33.45, 126.94));

        assertInsufficient(images);
        verifyNoInteractions(reverseGeocodeClient);
    }

    private void assertInsufficient(List<ImageMetadata> images) {
        assertThatThrownBy(() -> preprocessor().preprocess(images, () -> {}))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INSUFFICIENT_IMAGE_METADATA);
    }
}
