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
}
