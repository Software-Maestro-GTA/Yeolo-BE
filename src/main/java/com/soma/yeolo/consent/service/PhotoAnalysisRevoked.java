package com.soma.yeolo.consent.service;

import com.soma.yeolo.global.exception.ErrorCode;
import java.util.UUID;

/** 철회·탈퇴 트랜잭션이 사용자 행을 잠근 상태에서 전달하는 분석 중단 통지. */
public record PhotoAnalysisRevoked(UUID userId, ErrorCode reason) {}
