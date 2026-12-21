package com.soma.yeolo.tasteprofile.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.soma.yeolo.consent.service.PhotoAnalysisConsentService;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.sse.SseStream;
import com.soma.yeolo.tasteprofile.TasteAnalysisFixture;
import com.soma.yeolo.tasteprofile.client.AiTasteProfileClient;
import com.soma.yeolo.tasteprofile.domain.GeoLocation;
import com.soma.yeolo.tasteprofile.domain.PreprocessedImage;
import com.soma.yeolo.tasteprofile.domain.SourceType;
import com.soma.yeolo.tasteprofile.domain.TasteProfile;
import com.soma.yeolo.tasteprofile.domain.TimeContext;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest.ImageMetadata;
import com.soma.yeolo.tasteprofile.service.port.TasteProfileRepository;
import java.io.IOException;
import com.soma.yeolo.user.service.UserLanguageReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter.SseEventBuilder;

@ExtendWith(MockitoExtension.class)
class BehaviorTasteProfileServiceTest {

    @Mock
    private ImageMetadataPreprocessor preprocessor;
    @Mock
    private AiTasteProfileClient aiClient;
    @Mock
    private TasteProfileAssembler assembler;
    @Mock
    private SseEmitter emitter;
    @Mock
    private PhotoAnalysisConsentService consent;

    /** 영속 포트 fake: 저장된 도메인을 기록하고 미리 정해둔 id를 돌려준다(JPA·리플렉션 불필요). */
    private static final class FakeTasteProfileRepository implements TasteProfileRepository {
        private final UUID assignedId = UUID.randomUUID();
        private final List<TasteProfile> saved = new ArrayList<>();

        @Override
        public UUID save(TasteProfile profile) {
            saved.add(profile);
            return assignedId;
        }

        @Override
        public java.util.Optional<com.soma.yeolo.tasteprofile.domain.SavedTasteProfile> findLatestByUserId(UUID userId) {
            throw new UnsupportedOperationException("행동 분석 테스트에서는 조회를 사용하지 않는다.");
        }

        @Override
        public boolean existsByUserId(UUID userId) {
            throw new UnsupportedOperationException("행동 분석 테스트에서는 존재 조회를 사용하지 않는다.");
        }

        @Override
        public void deleteByUserId(UUID userId) {
            saved.clear();
        }
    }

    private final FakeTasteProfileRepository store = new FakeTasteProfileRepository();

    /** 언어 설정 포트 fake: 항상 ko. */
    private static final UserLanguageReader KOREAN_USER = new UserLanguageReader() {
        @Override
        public String findLanguage(UUID userId) {
            return "ko";
        }

        @Override
        public Optional<String> findStoredLanguage(UUID userId) {
            return Optional.of("ko");
        }
    };

    private BehaviorTasteProfileService service() {
        return new BehaviorTasteProfileService(preprocessor, aiClient, assembler, store, KOREAN_USER, consent);
    }

    private BehaviorAnalysisRequest request() {
        return new BehaviorAnalysisRequest(List.of(
                new ImageMetadata("img-1", "2026-07-14T10:00:00+09:00", 33.45, 126.94)));
    }

    private PreprocessedImage preprocessed() {
        return new PreprocessedImage("img-1",
                new GeoLocation("대한민국", "제주", "서귀포", "성산읍", "성산일출봉", List.of("tourist_attraction")),
                TimeContext.derive("2026-07-14T10:00:00+09:00"));
    }

    @Test
    void 성공하면_두_progress와_complete를_보내고_저장한다() throws Exception {
        when(consent.saveIfApproved(any(), any())).thenAnswer(call -> call.getArgument(1, Supplier.class).get());
        UUID userId = UUID.randomUUID();
        TasteProfile domain = new TasteProfile(userId, SourceType.BEHAVIOR, "{}", null, null, null, List.of(), null);

        when(preprocessor.preprocess(any(), any())).thenReturn(List.of(preprocessed()));
        when(aiClient.analyzeBehavior(any(), any()))
                .thenReturn(TasteAnalysisFixture.valid());
        when(assembler.toDomain(any(), any(), any())).thenReturn(domain);

        service().analyze(userId, request()).streamTo(new SseStream(emitter));

        // progress x2 + complete x1 = send 3회, 정상 종료
        verify(emitter, times(3)).send(any(SseEventBuilder.class));
        assertThat(store.saved).containsExactly(domain);
        verify(emitter).complete();
    }

    @Test
    void 전처리_실패시_error_이벤트를_보내고_AI를_호출하지_않는다() throws Exception {
        UUID userId = UUID.randomUUID();
        when(preprocessor.preprocess(any(), any()))
                .thenThrow(new BusinessException(ErrorCode.INSUFFICIENT_IMAGE_METADATA));

        service().analyze(userId, request()).streamTo(new SseStream(emitter));

        // 첫 progress(1) + error(1) = send 2회
        verify(emitter, times(2)).send(any(SseEventBuilder.class));
        verify(aiClient, never()).analyzeBehavior(any(), any());
        assertThat(store.saved).isEmpty();
        verify(emitter).complete();
    }

    @Test
    void 클라이언트가_먼저_끊겨도_분석_결과는_저장하고_예외를_던지지_않는다() throws Exception {
        when(consent.saveIfApproved(any(), any())).thenAnswer(call -> call.getArgument(1, Supplier.class).get());
        UUID userId = UUID.randomUUID();
        TasteProfile domain = new TasteProfile(userId, SourceType.BEHAVIOR, "{}", null, null, null, List.of(), null);

        // 첫 progress 전송 시점에 이미 클라이언트가 떠난 상황(프록시 idle timeout 등).
        doThrow(new IOException("Broken pipe")).when(emitter).send(any(SseEventBuilder.class));
        when(preprocessor.preprocess(any(), any())).thenReturn(List.of(preprocessed()));
        when(aiClient.analyzeBehavior(any(), any()))
                .thenReturn(TasteAnalysisFixture.valid());
        when(assembler.toDomain(any(), any(), any())).thenReturn(domain);

        service().analyze(userId, request()).streamTo(new SseStream(emitter));

        // 끊긴 뒤로는 emitter를 더 건드리지 않는다. 재전송하면 IllegalStateException →
        // completeWithError → 서블릿 재디스패치 → 전역 핸들러 500 경로로 번진다.
        verify(emitter, times(1)).send(any(SseEventBuilder.class));
        verify(emitter, never()).completeWithError(any());
        // 분석은 이미 끝났으므로 저장은 그대로 진행한다.
        assertThat(store.saved).containsExactly(domain);
    }

    @Test
    void 이미_완료된_스트림에_error를_보내려다_실패해도_전파하지_않는다() throws Exception {
        UUID userId = UUID.randomUUID();
        // onError 콜백이 먼저 emitter를 완료 처리한 뒤 워커가 error 이벤트를 시도하는 상황.
        doThrow(new IllegalStateException("ResponseBodyEmitter has already completed"))
                .when(emitter).send(any(SseEventBuilder.class));
        when(preprocessor.preprocess(any(), any()))
                .thenThrow(new BusinessException(ErrorCode.INSUFFICIENT_IMAGE_METADATA));

        service().analyze(userId, request()).streamTo(new SseStream(emitter));

        verify(emitter, times(1)).send(any(SseEventBuilder.class));
        verify(emitter, never()).completeWithError(any());
    }
}
