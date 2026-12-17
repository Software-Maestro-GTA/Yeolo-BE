package com.soma.yeolo.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/**
 * 명세의 Error Code/HTTP status를 코드로 표현. 메시지는 명세 문구를 그대로 사용한다.
 */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    INVALID_JOB_ID(HttpStatus.BAD_REQUEST, "작업 ID 형식이 올바르지 않습니다."),
    JOB_KEY_CONFLICT(HttpStatus.CONFLICT, "같은 작업 ID에 다른 작업 종류 또는 요청 본문을 사용할 수 없습니다."),
    JOB_NOT_FOUND(HttpStatus.NOT_FOUND, "재연결할 작업을 찾을 수 없습니다."),

    APP_UPDATE_REQUIRED(HttpStatus.UPGRADE_REQUIRED, "최신 버전으로 업데이트해주세요."),
    INVALID_CLIENT_PLATFORM(HttpStatus.BAD_REQUEST, "X-Client-Platform은 ios, android, web 중 하나여야 합니다."),
    INVALID_REDIRECT_URI(HttpStatus.BAD_REQUEST, "리다이렉트 URI가 유효하지 않습니다."),

    // Auth / Google OAuth (API-AUTH-1)
    INVALID_GOOGLE_CODE(HttpStatus.BAD_REQUEST, "유효하지 않은 Google OAuth 인가 코드입니다."),
    GOOGLE_AUTH_FAILED(HttpStatus.UNAUTHORIZED, "Google 인증에 실패했습니다."),
    GOOGLE_AUTH_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Google 인증 처리 중 오류가 발생했습니다."),

    // Auth / Apple OAuth (API-AUTH-2)
    INVALID_APPLE_CODE(HttpStatus.BAD_REQUEST, "유효하지 않은 Apple OAuth 인가 코드입니다."),
    APPLE_AUTH_FAILED(HttpStatus.UNAUTHORIZED, "Apple 인증에 실패했습니다."),
    APPLE_AUTH_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Apple 인증 처리 중 오류가 발생했습니다."),

    // Auth / 토큰 재발급 (API-AUTH-3)
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "Refresh Token이 유효하지 않거나 만료되었습니다."),

    // Auth / JWT (보호 리소스 공통)
    ACCESS_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "Access Token이 만료되었습니다."),
    SESSION_REVOKED(HttpStatus.UNAUTHORIZED, "로그인 세션이 종료되었습니다."),
    ACCOUNT_WITHDRAWN(HttpStatus.UNAUTHORIZED, "탈퇴한 계정입니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "인증이 필요합니다."),

    // 사용자 선호 - MBTI (API-PREF-1 / FUN-8)
    INVALID_MBTI(HttpStatus.BAD_REQUEST, "MBTI 입력값을 확인해주세요."),

    // 사용자 프로필 (API-USER-1 / DOM-1)
    INVALID_USER_PROFILE(HttpStatus.BAD_REQUEST, "사용자 프로필 입력값을 확인해주세요."),
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다."),

    // User - 언어 설정 (API-USER-4). 누락·빈 값·미지원 코드를 명세의 한 문구로 거절한다.
    UNSUPPORTED_LANGUAGE(HttpStatus.BAD_REQUEST, Messages.UNSUPPORTED_LANGUAGE),
    // API-USER-1의 409(이미 사용 중인 이메일)는 명세 개정으로 도달할 수 없게 됐다 — 요청에서
    // email이 빠져 사용자가 이메일을 바꿀 수단이 없다. 에러 코드 목록에는 아직 남아 있으나
    // 구현하지 않는다(발생시킬 입력이 없다).
    PROFILE_IMAGE_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, "프로필 이미지 용량이 너무 큽니다."),
    UNSUPPORTED_PROFILE_IMAGE_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 이미지 형식입니다."),
    PROFILE_IMAGE_READ_FAILED(HttpStatus.BAD_GATEWAY, "프로필 이미지를 불러오지 못했습니다."),
    PROFILE_IMAGE_UPLOAD_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "프로필 이미지 저장에 실패했습니다."),
    // 회원탈퇴(API-USER-2)의 개인정보 파기 실패. 명세의 500(서버 오류)으로 노출한다.
    PROFILE_IMAGE_DELETE_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "프로필 이미지 파기에 실패했습니다."),

    // 사진 데이터 분석 동의 (API-PREF-2 / FUN-3 / REQ-8)
    PHOTO_CONSENT_SAVE_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "사진 데이터 분석 동의 저장에 실패했습니다."),
    PHOTO_CONSENT_REQUIRED(HttpStatus.FORBIDDEN, "개인정보 수집·활용 동의가 필요합니다."),

    // Taste Profile - Behavior 분석 (API-FB-2 / API-BA-6)
    INSUFFICIENT_IMAGE_METADATA(HttpStatus.BAD_REQUEST, "분석 가능한 이미지 메타데이터가 부족합니다."),
    REVERSE_GEOCODE_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "위치 정보 전처리 중 오류가 발생했습니다."),
    AI_ANALYSIS_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "성향 분석 처리 중 오류가 발생했습니다."),

    // Taste Profile - 조회 (API-FB-8)
    TASTE_PROFILE_NOT_FOUND(HttpStatus.NOT_FOUND, "저장된 성향 프로필이 없습니다."),

    // Course - 생성 (API-COURSE-1 / API-AI-2)
    INVALID_COURSE_CONDITION(HttpStatus.BAD_REQUEST, "여행 조건 입력값이 올바르지 않습니다."),
    // DOM-3: MBTI 또는 취향 분석 결과 중 하나 이상이 있으면 코스를 생성할 수 있다 — 둘 다 없을 때만 404.
    USER_PREFERENCE_NOT_FOUND(HttpStatus.NOT_FOUND, "MBTI 또는 성향 정보가 없습니다."),
    AI_COURSE_GENERATION_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "코스 생성 처리 중 오류가 발생했습니다."),

    // Course - 조회 (API-COURSE-2 / API-COURSE-3)
    COURSE_NOT_FOUND(HttpStatus.NOT_FOUND, "여행 코스를 찾을 수 없습니다."),
    COURSE_ACCESS_DENIED(HttpStatus.FORBIDDEN, "코스에 접근할 권한이 없습니다."),

    // Course - 삭제 (API-COURSE-4). 조회와 메시지가 달라 별도 코드로 둔다(명세 문구 그대로).
    COURSE_DELETE_ACCESS_DENIED(HttpStatus.FORBIDDEN, "해당 여행 코스를 삭제할 권한이 없습니다."),

    // Course - 친구 초대 공유 링크 (API-SHARE-1 / API-SHARE-2 / API-SHARE-3 / DOM-6)
    COURSE_SHARE_ACCESS_DENIED(HttpStatus.FORBIDDEN, "해당 여행 코스를 공유할 권한이 없습니다."),
    INVALID_SHARE_LINK(HttpStatus.NOT_FOUND, "유효하지 않은 공유 링크입니다."),
    SHARE_LINK_GONE(HttpStatus.GONE, "만료되었거나 회수된 공유 링크입니다."),
    // 이미 수락한 링크 / 자기 자신의 코스 (API-SHARE-3 §"400"). 두 사유를 한 문구로 합친 것은
    // 명세가 실패 응답 예시를 하나만 정의하기 때문이다.
    SHARE_LINK_NOT_ACCEPTABLE(HttpStatus.BAD_REQUEST, "수락할 수 없는 공유 링크입니다."),

    // Location - 국가·도시 목록·검색 (API-LOC-1/2/3, 2026-10 개정). LOC-2 의 400 문구는 명세에 없어
    // LOC-3 의 400 문구("검색 키워드를 입력해주세요.")와 같은 꼴로 정했다.
    INVALID_COUNTRY_NAME(HttpStatus.BAD_REQUEST, "국가명을 입력해주세요."),
    COUNTRY_NOT_FOUND(HttpStatus.NOT_FOUND, "해당 국가를 찾을 수 없습니다."),
    INVALID_SEARCH_KEYWORD(HttpStatus.BAD_REQUEST, "검색 키워드를 입력해주세요."),

    // 마이리얼트립 연동 (API-MRT-1~7). 429 는 쿠폰(MRT-7)도 낸다. 400·401 문구는 명세 예시 그대로, 429·500·502·504 는 명세가
    // 사유만 적고 문구를 주지 않아 BE 에서 정했다. 파트너의 401·403 은 "BE 의 파트너 키·등록 IP 문제"라
    // 사용자의 로그인 만료로 오인되지 않도록 401 이 아니라 502 로 낸다(명세 §실패 응답).
    INVALID_MYREALTRIP_REQUEST(HttpStatus.BAD_REQUEST, "요청 값을 확인해주세요."),
    // API-MRT-5: 공급자가 지원하지 않는 검색 조건·노선은 "사용자에게 구분 가능한 메시지의 400". 문구는 BE 가 정했다.
    UNSUPPORTED_FLIGHT_SEARCH(HttpStatus.BAD_REQUEST, "지원하지 않는 항공 검색 조건입니다."),
    MYREALTRIP_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "요청 한도를 초과했습니다. 잠시 후 다시 시도해주세요."),
    MYREALTRIP_NOT_CONFIGURED(HttpStatus.INTERNAL_SERVER_ERROR, "파트너 연동 설정이 없습니다."),
    MYREALTRIP_PARTNER_ERROR(HttpStatus.BAD_GATEWAY, "파트너 서비스 호출에 실패했습니다."),
    MYREALTRIP_PARTNER_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "파트너 서비스 응답이 지연되고 있습니다."),
    // API-MRT-7 §실패 응답 문구 그대로. 쿠폰은 파트너 호출 없이 BE 저장소에서 읽으므로 실패는 DB 접근뿐이다.
    MYREALTRIP_COUPON_LOAD_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "쿠폰 정보를 불러오지 못했습니다."),

    // Common
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "내부 처리 오류가 발생했습니다."),
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청이 유효하지 않습니다."),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 리소스를 찾을 수 없습니다.");

    private final HttpStatus httpStatus;
    private final String message;

    public record SessionDetails(String code) {}

    /** OAuth 실패, 미인증, 서명·용도를 확인하지 못한 토큰에는 세션 정보를 노출하지 않는다. */
    public SessionDetails sessionDetails() {
        return switch (this) {
            case ACCESS_TOKEN_EXPIRED, SESSION_REVOKED, ACCOUNT_WITHDRAWN, INVALID_REFRESH_TOKEN ->
                    new SessionDetails(name());
            default -> null;
        };
    }

    /**
     * 검증 애너테이션(컴파일 타임 상수가 필요)과 에러 코드가 같은 문구를 쓰도록 한 곳에 둔다.
     * 명세가 여러 실패를 한 문구로 묶는 경우(API-USER-4 의 400) 두 경로의 메시지가 갈라지지 않게 한다.
     */
    public static final class Messages {
        public static final String UNSUPPORTED_LANGUAGE = "지원하는 언어 코드를 입력해주세요.";

        private Messages() {
        }
    }
}
