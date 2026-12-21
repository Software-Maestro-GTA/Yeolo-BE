package com.soma.yeolo.location.service;

import static com.soma.yeolo.location.domain.LocationLanguage.EN;
import static com.soma.yeolo.location.domain.LocationLanguage.KO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.location.config.LocationCacheConfig;
import com.soma.yeolo.location.entity.CountryEntity;
import com.soma.yeolo.location.repository.CityRepository;
import com.soma.yeolo.location.repository.CountryRepository;
import java.util.Optional;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.domain.Sort;

class LocationReadCacheTest {
    private final CountryRepository countries = mock(CountryRepository.class);
    private final CityRepository cities = mock(CityRepository.class);
    private final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    private LocationQueryService queries;

    @BeforeEach
    void setup() {
        context.registerBean(CountryRepository.class, () -> countries);
        context.registerBean(CityRepository.class, () -> cities);
        context.register(LocationQueryService.class, LocationCacheConfig.class);
        context.refresh();
        queries = context.getBean(LocationQueryService.class);
    }

    @AfterEach
    void close() {
        context.close();
    }

    @Test
    void coalescesConcurrentRequestsPerLanguage() throws Exception {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var tasks = java.util.stream.IntStream.range(0, 30)
                    .mapToObj(i -> executor.submit(() -> queries.listCountries(KO))).toList();
            for (var task : tasks) assertThat(task.get().countries()).isEmpty();
        }
        queries.listCountries(EN);
        verify(countries).findAll(Sort.by("nameKo"));
        verify(countries).findAll(Sort.by("nameEn"));
    }

    @Test
    void normalizesKeysAndSeparatesOperationsAndLanguages() {
        var japan = mock(CountryEntity.class);
        when(japan.getCountryId()).thenReturn("JP");
        when(countries.findByAnySearchName("japan")).thenReturn(Optional.of(japan));
        queries.listCities("Japan", KO);
        queries.listCities(" japan ", KO);
        queries.search("Japan", KO);
        var result = queries.search("JAPAN", KO);
        queries.search("Japan", EN);
        verify(countries, times(3)).findByAnySearchName("japan");
        assertThatThrownBy(() -> result.results().getFirst().cities().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void discardsValuesReadBeforeSeedFinishes() {
        queries.listCountries(KO);
        context.publishEvent(mock(ApplicationReadyEvent.class));
        queries.listCountries(KO);
        verify(countries, times(2)).findAll(Sort.by("nameKo"));
    }

    @Test
    void retriesFailuresAndKeepsValidation() {
        when(countries.findByAnySearchName("japan"))
                .thenReturn(Optional.empty()).thenReturn(Optional.of(mock(CountryEntity.class)));
        assertThatThrownBy(() -> queries.listCities("Japan", KO)).isInstanceOf(BusinessException.class);
        assertThat(queries.listCities("Japan", KO).cities()).isEmpty();
        assertThatThrownBy(() -> queries.search(null, KO)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> queries.search("a".repeat(101), KO)).isInstanceOf(BusinessException.class);
    }
}
