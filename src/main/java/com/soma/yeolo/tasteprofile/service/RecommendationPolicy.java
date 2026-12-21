package com.soma.yeolo.tasteprofile.service;

import com.soma.yeolo.location.domain.LocationLanguage;
import com.soma.yeolo.location.service.LocationQueryService;
import com.soma.yeolo.tasteprofile.dto.TasteSummaryResponse.RecommendCity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 새 분석과 기존 프로필에 같은 기준을 적용한다. 다른 도시의 추천 이유를 재사용하지 않는다. */
@Component
@RequiredArgsConstructor
public class RecommendationPolicy {
    private final LocationQueryService locations;

    public RecommendCity resolve(RecommendCity city, LocationLanguage language) {
        if (city == null) {
            return new RecommendCity("", "", "", "");
        }
        return locations.resolveRecommendation(city.countryName(), city.cityName(), language)
                .map(destination -> new RecommendCity(destination.countryName(), destination.cityName(),
                        city.imageUrl(), city.reason()))
                .or(() -> locations.resolveRecommendation("대한민국", "서울", language)
                        .map(destination -> new RecommendCity(destination.countryName(), destination.cityName(),
                                "", "고궁과 시장, 산책로를 한 도시에서 두루 즐길 수 있어요.")))
                .orElseGet(() -> new RecommendCity("", "", "", ""));
    }
}
