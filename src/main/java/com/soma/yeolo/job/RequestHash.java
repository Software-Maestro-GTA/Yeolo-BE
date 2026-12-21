package com.soma.yeolo.job;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.TreeSet;

/** 인증 헤더와 서버의 부가 정보는 제외하고 검증된 DTO 전체를 사진 선별 전에 비교한다. */
final class RequestHash {
    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(JsonGenerator.Feature.WRITE_BIGDECIMAL_AS_PLAIN);

    private RequestHash() {
    }

    static String of(Object request) {
        try {
            byte[] bytes = JSON.writeValueAsBytes(canonical(JSON.valueToTree(request)));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } catch (IOException | IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, e);
        }
    }

    private static JsonNode canonical(JsonNode value) {
        if (value.isObject()) {
            ObjectNode sorted = JSON.createObjectNode();
            var names = new TreeSet<String>();
            value.fieldNames().forEachRemaining(names::add);
            for (String name : names) {
                sorted.set(name, canonical(value.get(name)));
            }
            return sorted;
        }
        if (value.isArray()) {
            var array = JSON.createArrayNode();
            value.forEach(item -> array.add(canonical(item)));
            return array;
        }
        if (value.isNumber()) {
            return JSON.getNodeFactory().numberNode(value.decimalValue().stripTrailingZeros());
        }
        return value;
    }
}
