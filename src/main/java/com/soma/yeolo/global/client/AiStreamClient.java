package com.soma.yeolo.global.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.sse.Progress;
import java.util.function.Consumer;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/** RestClient의 응답이 열린 동안 UTF-8 SSE를 읽는다. 요청 및 AI 원문은 로그에 남기지 않는다. */
@RequiredArgsConstructor
public final class AiStreamClient {
    private final RestClient http;
    private final AiClientProperties properties;
    private static final ObjectMapper JSON = new ObjectMapper();

    public JsonNode post(String path, String language, Object request, Consumer<Progress> progress,
                         ErrorCode fallback, Function<JsonNode, ErrorCode> errorCode) {
        try {
            JobDeadline.check();
            // Jackson 2 JsonNode(취향)를 Boot 4의 Jackson 3 컨버터가 POJO로 재해석하지 않도록 한다.
            return http.post().uri(properties.baseUrl() + path)
                    .header("X-Internal-Api-Key", properties.apiKey())
                    .header(HttpHeaders.ACCEPT_LANGUAGE, language)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.TEXT_EVENT_STREAM, MediaType.APPLICATION_JSON)
                    .body(JSON.writeValueAsBytes(request))
                    .exchange((req, res) -> {
                        JobDeadline.check();
                        if (res.getStatusCode().value() == 400) {
                            throw new BusinessException(errorCode.apply(JSON.readTree(res.getBody())));
                        }
                        if (!res.getStatusCode().is2xxSuccessful()) {
                            throw new BusinessException(fallback);
                        }
                        return SseStreamParser.read(res.getBody(), progress, errorCode);
                    });
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(fallback, e);
        }
    }
}
