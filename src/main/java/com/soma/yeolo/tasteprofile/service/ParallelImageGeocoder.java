package com.soma.yeolo.tasteprofile.service;

import com.soma.yeolo.global.client.JobDeadline;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.tasteprofile.client.ReverseGeocodeClient;
import com.soma.yeolo.tasteprofile.domain.GeoLocation;
import com.soma.yeolo.tasteprofile.domain.PreprocessedImage;
import com.soma.yeolo.tasteprofile.domain.TimeContext;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest.ImageMetadata;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.extern.slf4j.Slf4j;

/** 사진 순서는 유지하되 조회가 하나 끝날 때마다 다음 좌표를 투입한다. */
@Slf4j
final class ParallelImageGeocoder {
    private record Lookup(List<Integer> indices, GeoLocation location) {}

    private final ReverseGeocodeClient.Batch batch;

    ParallelImageGeocoder(ReverseGeocodeClient.Batch batch) {
        this.batch = batch;
    }

    List<PreprocessedImage> lookup(List<ImageMetadata> images, int minimum) {
        // SSE 상위 작업과 실행기를 공유하면 모든 워커가 하위 작업을 기다릴 수 있다.
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                return collect(images, minimum, executor);
            } finally {
                // 철회·기한 만료·인증 오류가 나면 진행 중인 요청도 중단한다.
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("Photo analysis interrupted");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException failure) throw failure;
            if (e.getCause() instanceof Error error) throw error;
            throw new BusinessException(ErrorCode.REVERSE_GEOCODE_FAILED);
        }
    }

    private List<PreprocessedImage> collect(List<ImageMetadata> images, int minimum, ExecutorService executor)
            throws InterruptedException, ExecutionException {
        var completed = new ExecutorCompletionService<Lookup>(executor);
        var pending = groupByCell(images).values().iterator();
        var ordered = new PreprocessedImage[images.size()];
        int outstanding = 0;
        int missing = 0;
        int failures = 0;
        while (pending.hasNext() || outstanding > 0) {
            JobDeadline.check();
            while (pending.hasNext() && outstanding < batch.maxConcurrency()) {
                var indices = pending.next();
                var representative = images.get(indices.getFirst());
                completed.submit(JobDeadline.bind(() -> request(representative, indices)));
                outstanding++;
            }
            Lookup result = completed.take().get();
            outstanding--;
            if (result.location() == null || !result.location().isAnalyzable()) {
                if (result.location() == null) failures++;
                missing += result.indices().size();
                if (images.size() - missing < minimum) {
                    throw new BusinessException(failures > 0
                            ? ErrorCode.REVERSE_GEOCODE_FAILED : ErrorCode.INSUFFICIENT_IMAGE_METADATA);
                }
                continue;
            }
            for (int index : result.indices()) {
                var photo = images.get(index);
                ordered[index] = new PreprocessedImage(photo.sourceImageId(), result.location(),
                        TimeContext.derive(photo.capturedAt()));
            }
        }
        if (failures > 0) log.warn("역지오코딩 일시 장애로 좌표 {}건 제외", failures);
        return Arrays.stream(ordered).filter(Objects::nonNull).toList();
    }

    private Lookup request(ImageMetadata point, List<Integer> indices) {
        JobDeadline.check();
        try {
            var location = batch.lookup(point.latitude(), point.longitude());
            return new Lookup(indices, location);
        } catch (ReverseGeocodeClient.TemporaryFailure e) {
            return new Lookup(indices, null);
        }
    }

    // 같은 격자는 첫 사진의 원 좌표만 조회한다. 시간·ID는 사진별로 보존한다.
    private Map<String, List<Integer>> groupByCell(List<ImageMetadata> images) {
        var groups = new LinkedHashMap<String, List<Integer>>();
        for (int i = 0; i < images.size(); i++) {
            var image = images.get(i);
            groups.computeIfAbsent(batch.cell(image.latitude(), image.longitude()), k -> new ArrayList<>()).add(i);
        }
        return groups;
    }
}
