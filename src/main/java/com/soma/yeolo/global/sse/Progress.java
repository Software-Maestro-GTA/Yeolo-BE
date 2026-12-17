package com.soma.yeolo.global.sse;

/** 같은 단계의 새 문구와 알 수 없는 단계도 원문을 유지한다. */
public record Progress(String step, String message) {
}
