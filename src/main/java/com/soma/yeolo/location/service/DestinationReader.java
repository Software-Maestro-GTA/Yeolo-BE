package com.soma.yeolo.location.service;

import java.util.Optional;

/** 여행 코스를 생성할 때 국가와 도시를 함께 확인한다. */
public interface DestinationReader {
    record Destination(String countryName, String cityName) {}

    /** 등록된 한 곳으로 확정할 수 있을 때만 입력 언어에 맞춘 정식 표시명을 반환한다. */
    Optional<Destination> findDestination(String countryName, String cityName);
}
