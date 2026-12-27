package com.soma.yeolo.job;

import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import jakarta.persistence.Embeddable;
import java.util.UUID;

@Embeddable
public record JobKey(UUID userId, UUID jobId) {
    public static JobKey parse(UUID userId, String value) {
        if (value == null) {
            throw new BusinessException(ErrorCode.INVALID_JOB_ID);
        }
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return new JobKey(userId, id);
            }
        } catch (IllegalArgumentException ignored) {
            // UUID.fromString은 짧은 1-1-1-1-1 등도 허용하므로 정규 표기까지 검사한다.
        }
        throw new BusinessException(ErrorCode.INVALID_JOB_ID);
    }
}
