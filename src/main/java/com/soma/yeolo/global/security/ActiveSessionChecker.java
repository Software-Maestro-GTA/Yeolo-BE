package com.soma.yeolo.global.security;

import com.soma.yeolo.global.exception.ErrorCode;

/** 토큰 서명 검증 후 계정 상태와 세션의 소유자, 만료 및 폐기를 함께 확인한다. */
public interface ActiveSessionChecker {

    boolean isActive(SessionIdentity session);

    /** 검증한 JWT의 세션이 유효하지 않을 때만 호출한다. */
    ErrorCode inactiveReason(SessionIdentity session);
}
