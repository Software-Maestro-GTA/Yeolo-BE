package com.soma.yeolo.auth.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Apple OAuth 로그인 요청 (API-AUTH-2). {@code code}, {@code redirectUri}는 필수,
 * {@code idToken}은 선택. 네이티브 앱이 보낸 {@code idToken}만 바로 검증한다.
 * 웹 요청과 앱의 {@code idToken} 없는 요청은 인가 코드를 교환한다.
 */
public record AppleLoginRequest(
        @NotBlank(message = "유효하지 않은 Apple OAuth 인가 코드입니다.") String code,
        @NotBlank(message = "리다이렉트 URI가 유효하지 않습니다.") String redirectUri,
        String idToken
) {
}
