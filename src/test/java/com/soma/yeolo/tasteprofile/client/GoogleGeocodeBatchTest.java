package com.soma.yeolo.tasteprofile.client;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.soma.yeolo.global.client.JobDeadline;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.tasteprofile.domain.PreprocessedImage;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest.ImageMetadata;
import com.soma.yeolo.tasteprofile.service.ImageMetadataPreprocessor;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.RestClient;

@Timeout(10)
class GoogleGeocodeBatchTest {

    @Test
    void 동시에_최대_네_건을_조회하고_빈자리를_즉시_채우며_사진_순서를_유지한다() {
        var active = new AtomicInteger();
        var peak = new AtomicInteger();
        var calls = new AtomicInteger();
        var firstFour = new CountDownLatch(4);
        var fifth = new CountDownLatch(1);
        var batch = batch(16, point -> {
            int number = calls.incrementAndGet();
            peak.accumulateAndGet(active.incrementAndGet(), Math::max);
            try {
                firstFour.countDown();
                await(firstFour);
                // 네 번째 요청만 끝내서 다음 좌표가 앞선 세 요청보다 먼저 처리되게 한다.
                if (number <= 3) await(fifth);
                if (number == 5) fifth.countDown();
                return success(point);
            } finally {
                active.decrementAndGet();
            }
        });
        var result = batch.preprocess(photos(20), () -> {});
        assertThat(calls.get()).isEqualTo(20);
        assertThat(peak.get()).isEqualTo(4);
        assertThat(result).hasSize(20);
        for (int i = 0; i < result.size(); i++) {
            assertThat(result.get(i).sourceImageId()).isEqualTo("photo-" + i);
            assertThat(result.get(i).location().placeName()).isEqualTo(i + ".0,127.0");
        }
    }

    @Test
    void 여러_분석이_조회_한도를_공유하고_같은_격자에서는_성공한_결과를_재사용한다() throws Exception {
        var active = new AtomicInteger();
        var peak = new AtomicInteger();
        var sent = new AtomicInteger();
        var start = new CountDownLatch(2);
        var firstTwo = new CountDownLatch(2);
        var batch = batch(2, point -> {
            peak.accumulateAndGet(active.incrementAndGet(), Math::max);
            try {
                sent.incrementAndGet();
                firstTwo.countDown();
                await(firstTwo);
                return success(point);
            } finally {
                active.decrementAndGet();
            }
        });
        try (var users = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = IntStream.range(0, 2).mapToObj(user -> users.submit(() -> {
                var nearby = photos(8).stream().map(p -> new ImageMetadata(p.sourceImageId(), p.capturedAt(),
                        p.latitude() + user * 0.00001, p.longitude())).toList();
                start.countDown();
                await(start);
                return batch.preprocess(nearby, () -> {});
            })).toList();
            for (var task : tasks) assertThat(task.get(5, SECONDS)).hasSize(8);
        }
        assertThat(peak.get()).isEqualTo(2);
        assertThat(sent.get()).isEqualTo(8);
    }

    @Test
    void 인접한_두_매장은_기존_세자리_격자를_공유해도_네자리에서_구분한다() {
        var batch = batch(16, GoogleGeocodeBatchTest::success);
        var images = photos(6).stream().map(p -> new ImageMetadata(p.sourceImageId(), p.capturedAt(),
                p.latitude() % 2 == 0 ? 37.1231 : 37.1234, p.longitude())).toList();
        assertThat(batch.preprocess(images, () -> {})).extracting(item -> item.location().placeName())
                .containsExactly("37.1231,127.0", "37.1234,127.0", "37.1231,127.0",
                        "37.1234,127.0", "37.1231,127.0", "37.1234,127.0");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 4})
    void 일시적인_장애는_재시도_없이_제외하고_유효_사진이_부족해지면_서버_오류를_알린다(int parallelism) {
        var calls = new AtomicInteger();
        var batch = batch(parallelism, 16, point -> {
            calls.incrementAndGet();
            return point.startsWith("0.") ? response("", HttpStatus.SERVICE_UNAVAILABLE) : success(point);
        });
        assertThat(batch.preprocess(photos(6), () -> {})).extracting(PreprocessedImage::sourceImageId)
                .containsExactly("photo-1", "photo-2", "photo-3", "photo-4", "photo-5");
        assertThat(calls.get()).isEqualTo(6);
        assertThatThrownBy(() -> batch.preprocess(photos(5), () -> {}))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REVERSE_GEOCODE_FAILED);
    }

    @Test
    void 같은_격자의_결과가_없어도_첫_좌표만_조회하고_사진_부족을_알린다() {
        var calls = new AtomicInteger();
        var batch = batch(16, point -> {
            assertThat(point).isEqualTo("33.0,127.0");
            calls.incrementAndGet();
            return response("{\"status\":\"ZERO_RESULTS\"}", HttpStatus.OK);
        });
        var same = photos(8).stream()
                .map(p -> new ImageMetadata(p.sourceImageId(), p.capturedAt(), 33.0 + p.latitude() * 0.000005, 127.0))
                .toList();
        assertThatThrownBy(() -> batch.preprocess(same, () -> {}))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INSUFFICIENT_IMAGE_METADATA);
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    void 전체_동시_한도_대기_후_철회를_다시_검사하고_거절된_좌표는_보내지_않는다() {
        var sent = new AtomicInteger();
        var batch = batch(1, point -> {
            sent.incrementAndGet();
            return success(point);
        });
        assertThatThrownBy(() -> batch.preprocess(photos(10), () -> {
            if (sent.get() > 0) throw new BusinessException(ErrorCode.PHOTO_CONSENT_REQUIRED);
        })).isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.PHOTO_CONSENT_REQUIRED);
        assertThat(sent.get()).isEqualTo(1);
    }

    @Test
    void 하위_작업도_원래_기한의_취소를_감지하고_다음_요청을_보내지_않는다() {
        var deadline = new JobDeadline(Instant.now().plusSeconds(10));
        var sent = new AtomicInteger();
        var batch = batch(1, point -> {
            sent.incrementAndGet();
            deadline.cancel();
            return success(point);
        });
        assertThatThrownBy(() -> deadline.run(() -> batch.preprocess(photos(10), JobDeadline::check)))
                .isInstanceOf(CancellationException.class);
        assertThat(sent.get()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 16})
    void 할당량_초과는_사진이_충분해도_모든_후속_작업을_중지한다(int globalLimit) {
        var calls = new AtomicInteger();
        var batch = batch(globalLimit, point -> {
            calls.incrementAndGet();
            return response("{\"status\":\"OVER_QUERY_LIMIT\"}", HttpStatus.OK);
        });
        assertThatThrownBy(() -> batch.preprocess(photos(20), () -> {}))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.REVERSE_GEOCODE_FAILED);
        assertThat(calls.get()).isBetween(1, Math.min(globalLimit, 4));
    }

    private static ImageMetadataPreprocessor batch(int globalLimit, Function<String, MockClientHttpResponse> lookup) {
        return batch(4, globalLimit, lookup);
    }

    private static ImageMetadataPreprocessor batch(int perJob, int globalLimit,
                                                   Function<String, MockClientHttpResponse> lookup) {
        RestClient rest = RestClient.builder().requestInterceptor((request, body, execution) ->
                lookup.apply(request.getURI().getQuery().split("&")[0].substring("latlng=".length()))).build();
        var settings = new GoogleGeocodeProperties("test", "https://maps.example.test/geocode", "ko",
                4, 4096, true, perJob, globalLimit);
        return new ImageMetadataPreprocessor(new GoogleReverseGeocodeClient(rest, settings));
    }

    private static MockClientHttpResponse success(String point) {
        return response("""
                {"status":"OK","results":[{"formatted_address":"%s","types":["street_address"],
                  "address_components":[{"long_name":"대한민국","types":["country"]},
                    {"long_name":"서울","types":["administrative_area_level_1"]}]}]}
                """.formatted(point), HttpStatus.OK);
    }

    private static MockClientHttpResponse response(String body, HttpStatus status) {
        return new MockClientHttpResponse(body.getBytes(UTF_8), status);
    }

    private static List<ImageMetadata> photos(int size) {
        return IntStream.range(0, size)
                .mapToObj(i -> new ImageMetadata("photo-" + i, "2026-12-01T10:00:00Z", (double) i, 127.0))
                .toList();
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(4, SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        }
    }
}
