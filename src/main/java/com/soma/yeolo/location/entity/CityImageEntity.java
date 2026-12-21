package com.soma.yeolo.location.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 도시 대표 사진 (API-PREF-4 {@code recommendCity.imageUrl}, API-COURSE-3 {@code coverImageUrl} 폴백).
 * 기동 시 {@code city_images.tsv}에 등록된 공개 사진의 경로와 출처를 적재한다.
 * 사진은 별도 배포하며 URL은 {@code location.images.base-url}과 객체 키를 합쳐 조회 시점에 만든다.
 *
 * <p>출처는 내부 추적용이며 API에는 내보내지 않는다. 별도 저작자 표시가 필요 없는 사진만 사용한다.
 */
@Getter
@Entity
@Table(name = "city_images")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CityImageEntity {

    /** {@code cities.city_id} (GeoNames geonameid). */
    @Id
    @Column(name = "city_id", length = 32, nullable = false, updatable = false)
    private String cityId;

    /** 버킷 안의 객체 키. 예: {@code locations/cities/1850147.jpg}. */
    @Column(name = "object_key", nullable = false, columnDefinition = "text")
    private String objectKey;

    /** 사진 출처 식별자. 예를 들어 yeolo, unsplash, pixabay, manual. */
    @Column(name = "source", length = 16, nullable = false)
    private String source;

    /** 출처의 사진 ID나 원본 파일명. 재검토·교체 시 추적용. */
    @Column(name = "source_id", nullable = false, columnDefinition = "text")
    private String sourceId;

    public static CityImageEntity of(String cityId, String objectKey, String source, String sourceId) {
        CityImageEntity entity = new CityImageEntity();
        entity.cityId = cityId;
        entity.objectKey = objectKey;
        entity.source = source;
        entity.sourceId = sourceId;
        return entity;
    }
}
