package com.soma.yeolo.location.service;

import java.util.Optional;

/** 코스 목록과 초대 미리보기에는 목적지 사진 또는 공통 여행 표지를 사용한다. */
@FunctionalInterface
public interface DestinationCoverReader {

    /** 공개 이미지 주소를 설정하지 않은 환경에서만 빈 값을 반환한다. */
    Optional<String> findDestinationCover(String countryName, String cityName);
}
