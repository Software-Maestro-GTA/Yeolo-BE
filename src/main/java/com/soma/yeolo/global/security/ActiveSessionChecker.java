package com.soma.yeolo.global.security;

/** 토큰 서명 검증 후 계정 상태와 세션의 소유자, 만료 및 폐기를 함께 확인한다. */
public interface ActiveSessionChecker {

    boolean isActive(SessionIdentity session);
}
