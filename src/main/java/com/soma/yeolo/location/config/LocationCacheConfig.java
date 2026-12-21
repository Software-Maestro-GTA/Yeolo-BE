package com.soma.yeolo.location.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.soma.yeolo.location.domain.LocationLanguage;
import com.soma.yeolo.location.domain.SearchKeys;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.interceptor.KeyGenerator;
import org.springframework.cache.support.SimpleCacheManager;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 트랜잭션 시작 전에 공개 DTO를 조회한다. 사용자별 언어 선택은 매 요청마다 컨트롤러에서 처리한다. */
@Configuration(proxyBeanMethods = false)
@EnableCaching(order = 0, proxyTargetClass = true)
public class LocationCacheConfig {
    public static final String COUNTRIES = "locationCountries";
    public static final String CITIES = "locationCities";
    public static final String SEARCH = "locationSearch";

    private record Lookup(LocationLanguage language, String key) {}

    @Bean
    KeyGenerator locationKey() {
        return (target, method, args) ->
                new Lookup((LocationLanguage) args[1], SearchKeys.normalize((String) args[0]));
    }

    @Bean
    SimpleCacheManager locationCacheManager() {
        var manager = new SimpleCacheManager();
        manager.setCaches(List.of(
                cache(COUNTRIES, LocationLanguage.values().length, 30),
                cache(CITIES, 512, 30),
                cache(SEARCH, 256, 5)));
        return manager;
    }

    private CaffeineCache cache(String name, int entries, int minutes) {
        return new CaffeineCache(name, Caffeine.newBuilder()
                .maximumSize(entries)
                .expireAfterWrite(Duration.ofMinutes(minutes))
                .build(), false);
    }

    @Bean
    ApplicationListener<ApplicationReadyEvent> clearBeforeServing(SimpleCacheManager manager) {
        // 서버 포트가 열린 뒤에도 ApplicationRunner의 기준 데이터 적재가 진행될 수 있다.
        return event -> manager.getCacheNames().forEach(name -> manager.getCache(name).invalidate());
    }
}
