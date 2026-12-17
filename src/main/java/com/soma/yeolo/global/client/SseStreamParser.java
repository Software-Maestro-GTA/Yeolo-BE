package com.soma.yeolo.global.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.global.sse.Progress;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.function.Function;

/** 한 프레임만 버퍼링한다. complete 원문은 내부 호출자에게만 반환한다. */
public final class SseStreamParser {
    private static final ObjectMapper JSON = new ObjectMapper();

    private SseStreamParser() {
    }

    public static JsonNode read(InputStream input, Consumer<Progress> progress,
                                Function<JsonNode, ErrorCode> failure) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8));
        String name = "";
        StringBuilder data = new StringBuilder();
        while (true) {
            JobDeadline.check();
            String line = reader.readLine();
            if (line == null || line.isEmpty()) {
                if (!data.isEmpty()) {
                    switch (name) {
                        case "progress" -> {
                            JsonNode event = JSON.readTree(data.toString());
                            if (event.path("step").isTextual() && event.path("message").isTextual()) {
                                progress.accept(new Progress(event.get("step").textValue(), event.get("message").textValue()));
                            }
                        }
                        case "complete" -> { return JSON.readTree(data.toString()); }
                        case "error" -> throw new BusinessException(failure.apply(JSON.readTree(data.toString())));
                    }
                }
                if (line == null) {
                    throw new IOException("AI stream ended without complete");
                }
                data.setLength(0);
                name = "";
            } else if (line.startsWith("event:")) {
                name = line.substring(6).trim();
            } else if (line.startsWith("data:")) {
                if (!data.isEmpty()) {
                    data.append('\n');
                }
                data.append(line.substring(line.startsWith("data: ") ? 6 : 5));
            }
        }
    }

    private static final String EVENT_PREFIX = "event:";
    private static final String DATA_PREFIX = "data:";

    /**
     * 스트림에서 주어진 이벤트명 블록의 data 페이로드를 반환한다. 없으면 {@code null}.
     * 한 이벤트에 여러 {@code data:} 라인이 있으면 개행으로 이어 붙인다(SSE 규격).
     */
    public static String dataOfEvent(String stream, String eventName) {
        if (stream == null) {
            return null;
        }
        String currentEvent = null;
        StringBuilder data = new StringBuilder();
        boolean inTarget = false;

        for (String rawLine : stream.split("\n", -1)) {
            String line = rawLine.endsWith("\r") ? rawLine.substring(0, rawLine.length() - 1) : rawLine;

            if (line.isEmpty()) { // 이벤트 경계
                if (inTarget && !data.isEmpty()) {
                    return data.toString();
                }
                currentEvent = null;
                data.setLength(0);
                inTarget = false;
                continue;
            }
            if (line.startsWith(EVENT_PREFIX)) {
                currentEvent = line.substring(EVENT_PREFIX.length()).trim();
                inTarget = eventName.equals(currentEvent);
            } else if (line.startsWith(DATA_PREFIX)) {
                if (!data.isEmpty()) {
                    data.append('\n');
                }
                data.append(line.substring(DATA_PREFIX.length()).stripLeading());
            }
        }
        // 스트림 끝에 개행이 없어 마지막 블록이 닫히지 않은 경우
        return (inTarget && !data.isEmpty()) ? data.toString() : null;
    }
}
