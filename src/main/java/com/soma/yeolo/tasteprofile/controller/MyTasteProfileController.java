package com.soma.yeolo.tasteprofile.controller;

import com.soma.yeolo.global.response.ApiResponse;
import com.soma.yeolo.location.service.LocationLanguageResolver;
import com.soma.yeolo.tasteprofile.dto.TasteSummaryResponse;
import com.soma.yeolo.tasteprofile.service.MyTasteProfileService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * 내 성향 프로필 조회 API (API-PREF-4). 인증된 사용자가 저장해 둔 정규화 성향 프로필을 반환한다.
 */
@RestController
@RequiredArgsConstructor
public class MyTasteProfileController {

    private final MyTasteProfileService myTasteProfileService;
    private final LocationLanguageResolver languageResolver;

    /** 내 성향 프로필 조회 (API-PREF-4). 저장된 프로필이 없으면 전역 핸들러가 404로 응답한다. */
    @GetMapping("/api/users/me/taste-profile")
    public ApiResponse<TasteSummaryResponse> getMyTasteProfile(
            @AuthenticationPrincipal UUID userId,
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return ApiResponse.success("성향 프로필 조회 성공",
                myTasteProfileService.getMyTasteProfile(userId, languageResolver.resolve(acceptLanguage, userId)));
    }
}
