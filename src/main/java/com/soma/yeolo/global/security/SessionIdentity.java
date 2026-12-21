package com.soma.yeolo.global.security;

import java.util.UUID;

/** 하나의 로그인에 속하는 JWT의 sub와 sid. */
public record SessionIdentity(UUID userId, UUID sessionId) {
}
