package com.soma.yeolo.auth;

import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;

/** 로그인 요청의 OAuth 설정을 고르고 세션에 기록하는 값. 세션 식별에는 사용하지 않는다. */
public enum ClientPlatform {
    IOS("ios"), ANDROID("android"), WEB("web");

    private final String value;

    ClientPlatform(String value) {
        this.value = value;
    }

    public String value() {
        return value;
    }

    public static ClientPlatform parse(String header) {
        for (ClientPlatform platform : values()) {
            if (platform.value.equals(header)) {
                return platform;
            }
        }
        throw new BusinessException(ErrorCode.INVALID_CLIENT_PLATFORM);
    }
}
