package com.soma.yeolo.tasteprofile.service;

import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.tasteprofile.client.ReverseGeocodeClient;
import com.soma.yeolo.tasteprofile.domain.GeoLocation;
import com.soma.yeolo.tasteprofile.domain.PreprocessedImage;
import com.soma.yeolo.tasteprofile.domain.TimeContext;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest.ImageMetadata;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** API-PREF-3의 대표 사진만 역지오코딩해 API-AI-1에 필요한 장소와 시간 정보를 만든다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImageMetadataPreprocessor {

    private static final int MIN_IMAGES = 5;
    private static final int MAX_IMAGES = 20;

    private final ReverseGeocodeClient reverseGeocodeClient;

    public List<PreprocessedImage> preprocess(List<ImageMetadata> images, Runnable beforeLookup) {
        if (images == null || images.size() < MIN_IMAGES) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_IMAGE_METADATA);
        }
        // 원래 요청은 수정하지 않는다. 동일한 사진 ID가 여러 번 오면 첫 기록만 사용한다.
        Map<String, ImageMetadata> unique = new LinkedHashMap<>();
        for (ImageMetadata image : images) {
            unique.putIfAbsent(image.sourceImageId(), image);
        }
        if (unique.size() < MIN_IMAGES) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_IMAGE_METADATA);
        }

        List<ImageMetadata> selected = select(List.copyOf(unique.values()));
        log.info("취향 분석 전처리 - 사진 {}장 중 {}장 역지오코딩", images.size(), selected.size());
        var batch = reverseGeocodeClient.batch(beforeLookup);
        if (batch.isPresent()) {
            return new ParallelImageGeocoder(batch.get()).lookup(selected, MIN_IMAGES);
        }
        List<PreprocessedImage> result = new ArrayList<>(selected.size());
        for (int i = 0; i < selected.size(); i++) {
            // 남은 사진을 모두 처리해도 5장을 채울 수 없다면 추가 지오코딩을 중단한다.
            if (result.size() + selected.size() - i < MIN_IMAGES) {
                break;
            }
            ImageMetadata image = selected.get(i);
            GeoLocation location = reverseGeocodeClient.reverseGeocode(
                    image.latitude(), image.longitude(), beforeLookup);
            if (location.isAnalyzable()) {
                result.add(new PreprocessedImage(image.sourceImageId(), location, TimeContext.derive(image.capturedAt())));
            }
        }
        // 위치를 찾지 못한 항목을 추가 조회로 보충하지 않아 작업당 20건 상한을 지킨다.
        if (result.size() < MIN_IMAGES) {
            throw new BusinessException(ErrorCode.INSUFFICIENT_IMAGE_METADATA);
        }
        return List.copyOf(result);
    }

    /**
     * 구버전 앱의 대량 요청은 UTC 날짜와 약 100m 위치 격자로 묶는다.
     * 각 묶음의 첫 사진을 먼저 뽑고 자리가 남으면 다음 사진을 뽑는다.
     * 한 차례의 후보가 남은 자리보다 많으면 첫날부터 마지막 날까지 균등 간격으로 뽑는다.
     */
    private List<ImageMetadata> select(List<ImageMetadata> images) {
        record Visit(LocalDate day, long latitudeCell, long longitudeCell) {}
        Map<Visit, ArrayDeque<ImageMetadata>> visits = new LinkedHashMap<>();
        for (ImageMetadata image : images) {
            LocalDate day;
            try {
                day = OffsetDateTime.parse(image.capturedAt()).withOffsetSameInstant(ZoneOffset.UTC).toLocalDate();
            } catch (DateTimeParseException e) {
                throw new BusinessException(ErrorCode.INSUFFICIENT_IMAGE_METADATA);
            }
            Visit key = new Visit(day, Math.round(image.latitude() * 1000), Math.round(image.longitude() * 1000));
            visits.computeIfAbsent(key, ignored -> new ArrayDeque<>()).add(image);
        }
        if (images.size() <= MAX_IMAGES) {
            return images;
        }

        var queues = visits.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(Visit::day)))
                .map(Map.Entry::getValue)
                .toList();
        List<ImageMetadata> selected = new ArrayList<>(MAX_IMAGES);
        while (selected.size() < MAX_IMAGES) {
            var round = queues.stream().filter(queue -> !queue.isEmpty()).map(ArrayDeque::removeFirst).toList();
            int count = Math.min(MAX_IMAGES - selected.size(), round.size());
            for (int i = 0; i < count; i++) {
                int index = count == 1 ? round.size() / 2 : i * (round.size() - 1) / (count - 1);
                selected.add(round.get(index));
            }
        }
        return selected;
    }
}
