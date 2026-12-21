package com.soma.yeolo.tasteprofile.client;

import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.tasteprofile.domain.GeoLocation;
import java.util.Optional;

/** 사진 좌표를 API-AI-1의 위치 정보로 변환하는 역지오코딩 포트. */
public interface ReverseGeocodeClient {

    /** 묶음 조회를 지원하지 않는 제공자는 기존 순차 호출을 유지한다. */
    default Optional<Batch> batch(Runnable beforeLookup) {
        return Optional.empty();
    }

    /** 한 분석 안에서만 격자별 대표 좌표와 중단 상태를 공유한다. */
    interface Batch {
        int maxConcurrency();
        String cell(double latitude, double longitude);
        GeoLocation lookup(double latitude, double longitude);
    }

    /** 개별 좌표만 제외할 수 있는 일시 장애. 인증, 할당량, 동의 오류와 구분한다. */
    final class TemporaryFailure extends BusinessException {
        public TemporaryFailure() {
            super(ErrorCode.REVERSE_GEOCODE_FAILED);
        }
    }

    /** 지연·재시도가 있는 어댑터는 매 전송 직전에 검증하도록 이 메서드를 재정의한다. */
    default GeoLocation reverseGeocode(double latitude, double longitude, Runnable beforeLookup) {
        beforeLookup.run();
        return reverseGeocode(latitude, longitude);
    }

    /**
     * 위경도 좌표를 국가·도시·지역·장소 정보로 변환한다.
     *
     * @throws com.soma.yeolo.global.exception.BusinessException 변환 실패 시 (REVERSE_GEOCODE_FAILED)
     */
    GeoLocation reverseGeocode(double latitude, double longitude);
}
