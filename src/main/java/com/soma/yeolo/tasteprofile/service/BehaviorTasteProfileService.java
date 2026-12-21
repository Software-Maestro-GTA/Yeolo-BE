package com.soma.yeolo.tasteprofile.service;

import com.soma.yeolo.consent.service.PhotoAnalysisConsentService;
import com.soma.yeolo.global.client.JobDeadline;
import com.soma.yeolo.global.response.ApiResponse;
import com.soma.yeolo.global.sse.Progress;
import com.soma.yeolo.job.JobTask;
import com.soma.yeolo.tasteprofile.client.AiTasteProfileClient;
import com.soma.yeolo.tasteprofile.client.dto.AiBehaviorAnalysisRequest;
import com.soma.yeolo.tasteprofile.client.dto.AiTasteAnalysis;
import com.soma.yeolo.tasteprofile.domain.PreprocessedImage;
import com.soma.yeolo.tasteprofile.domain.TasteProfile;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisEvents.CompleteData;
import com.soma.yeolo.tasteprofile.dto.BehaviorAnalysisRequest;
import com.soma.yeolo.tasteprofile.service.port.TasteProfileRepository;
import com.soma.yeolo.user.service.UserLanguageReader;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class BehaviorTasteProfileService {

    private final ImageMetadataPreprocessor preprocessor;
    private final AiTasteProfileClient aiClient;
    private final TasteProfileAssembler assembler;
    private final TasteProfileRepository tasteProfileRepository;
    private final UserLanguageReader userLanguageReader;
    private final PhotoAnalysisConsentService consent;

    public JobTask analyze(UUID userId, BehaviorAnalysisRequest request) {
        var approval = consent.beginAnalysis(userId);
        Runnable beforeCall = () -> {
            JobDeadline.check();
            consent.checkAnalysis(approval);
            JobDeadline.check();
        };
        return progress -> {
            progress.accept(new Progress("PREPROCESSING_IMAGE_METADATA", "이미지 위치·시간 정보를 전처리 중입니다."));
            List<PreprocessedImage> items = preprocessor.preprocess(request.images(), beforeCall);
            progress.accept(new Progress("ANALYZING_PREFERENCE", "여행 취향을 분석 중입니다."));
            var input = AiBehaviorAnalysisRequest.of(userId, userLanguageReader.findLanguage(userId), items);
            beforeCall.run();
            AiTasteAnalysis analysis = aiClient.analyzeBehavior(input, progress);
            TasteProfile domain = assembler.toDomain(userId, analysis.tasteProfile(), analysis.summary());
            return () -> consent.saveIfApproved(approval, () -> ApiResponse.success(
                    "행동 데이터 기반 취향 분석 생성 성공", new CompleteData(tasteProfileRepository.save(domain).toString())));
        };
    }
}
