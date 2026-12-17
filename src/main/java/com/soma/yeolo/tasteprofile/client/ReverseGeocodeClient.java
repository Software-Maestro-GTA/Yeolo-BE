package com.soma.yeolo.tasteprofile.client;

import com.soma.yeolo.tasteprofile.domain.GeoLocation;

/** 사진 좌표를 API-AI-1의 위치 정보로 변환하는 역지오코딩 포트. */
public interface ReverseGeocodeClient {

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
