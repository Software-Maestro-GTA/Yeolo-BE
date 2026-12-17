package com.soma.yeolo.tasteprofile.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.soma.yeolo.global.client.AiClientProperties;
import com.soma.yeolo.global.client.AiStreamClient;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.sse.Progress;
import com.soma.yeolo.tasteprofile.client.dto.AiBehaviorAnalysisRequest;
import com.soma.yeolo.tasteprofile.client.dto.AiTasteAnalysis;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class AiTasteProfileClient {
    private final AiStreamClient client;

    public AiTasteProfileClient(@Qualifier("aiRestClient") RestClient http, AiClientProperties properties) {
        this.client = new AiStreamClient(http, properties);
    }

    public AiTasteAnalysis analyzeBehavior(AiBehaviorAnalysisRequest request, Consumer<Progress> progress) {
        JsonNode result = client.post("/internal/ai/taste-profile/analysis", request.language(), request,
                progress, ErrorCode.AI_ANALYSIS_ERROR, AiTasteProfileClient::errorCode);
        if (result == null || !result.path("tasteProfile").isObject() || !result.path("summary").isObject()) {
            throw new BusinessException(ErrorCode.AI_ANALYSIS_ERROR);
        }
        return new AiTasteAnalysis(result.get("tasteProfile"), result.get("summary"));
    }

    // AI는 유효 사진 0건과 1~4건에 서로 다른 오류를 보낸다. 일반 형식 오류와 구분한다.
    private static ErrorCode errorCode(JsonNode error) {
        if (error != null && error.path("status").asInt() == 400) {
            return switch (error.path("message").asText()) {
                case "분석 가능한 전처리 메타데이터가 부족합니다.", "분석 가능한 사진을 최소 5장 추가해 주세요.",
                        "분석 가능한 이미지 메타데이터가 부족합니다." -> ErrorCode.INSUFFICIENT_IMAGE_METADATA;
                default -> ErrorCode.AI_ANALYSIS_ERROR;
            };
        }
        return ErrorCode.AI_ANALYSIS_ERROR;
    }
}
