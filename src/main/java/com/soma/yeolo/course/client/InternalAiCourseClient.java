package com.soma.yeolo.course.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.soma.yeolo.course.client.dto.AiCourseGenerationRequest;
import com.soma.yeolo.global.client.AiClientProperties;
import com.soma.yeolo.global.client.AiStreamClient;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.sse.Progress;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class InternalAiCourseClient implements AiCourseClient {
    private final AiStreamClient client;

    public InternalAiCourseClient(@Qualifier("aiRestClient") RestClient http, AiClientProperties properties) {
        this.client = new AiStreamClient(http, properties);
    }

    @Override
    public JsonNode generateCourse(AiCourseGenerationRequest request, Consumer<Progress> progress) {
        JsonNode result = client.post("/internal/ai/courses", request.language(), request, progress,
                ErrorCode.AI_COURSE_GENERATION_ERROR, ignored -> ErrorCode.AI_COURSE_GENERATION_ERROR);
        if (result == null || !result.path("course").isObject()) {
            throw new BusinessException(ErrorCode.AI_COURSE_GENERATION_ERROR);
        }
        return result.get("course");
    }
}
