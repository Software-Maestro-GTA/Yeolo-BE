package com.soma.yeolo.location.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.soma.yeolo.location.domain.LikePatterns;
import com.soma.yeolo.location.domain.LocationLanguage;
import com.soma.yeolo.location.entity.CityEntity;
import com.soma.yeolo.location.entity.CountryEntity;
import com.soma.yeolo.location.repository.CityImageRepository;
import com.soma.yeolo.location.repository.CityRepository;
import com.soma.yeolo.location.repository.CountryRepository;
import com.soma.yeolo.tasteprofile.TasteAnalysisFixture;
import com.soma.yeolo.tasteprofile.service.RecommendationPolicy;
import com.soma.yeolo.tasteprofile.service.TasteProfileAssembler;
import jakarta.persistence.EntityManager;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 저장소에 커밋된 <b>실제 데이터셋 파일</b>을 적재해 본다 (API-LOC-1 / API-LOC-2).
 *
 * <p>데이터셋은 스크립트가 만든 산출물이라 코드 리뷰로는 깨진 줄을 못 잡는다. 형식이 어긋나면
 * 여기서 터지고, 인수 기준("{@code keyword=ㄷ} 초성 검색", "도시 후보 반환")도 픽스처가 아닌
 * 실데이터로 확인된다.
 *
 * <p>테스트가 이미 트랜잭션 안이라 적재기의 {@code @Transactional}은 여기서 의미가 없다 —
 * 확인하려는 것은 파싱·적재·재적재 판단이다.
 */
@DataJpaTest
class LocationSeedLoaderTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private CountryRepository countryRepository;

    @Autowired
    private CityRepository cityRepository;

    @Autowired
    private CityImageRepository cityImageRepository;

    private LocationSeedWriter writer;
    private LocationSeedLoader loader;

    private static final Pageable TOP_10 = Pageable.ofSize(10);
    private static final Sort BY_KO = Sort.by("nameKo");

    @BeforeEach
    void setUp() {
        writer = new LocationSeedWriter(new JdbcTemplate(dataSource));
        loader = new LocationSeedLoader(
                new LocationSeedProperties(true,
                        "data/locations/countries.tsv", "data/locations/cities.tsv",
                        "data/locations/city_images.tsv"),
                writer);
    }

    /** 실제 데이터셋 파일을 파싱한다 — 적재기를 거치지 않고 writer 를 직접 부르는 테스트용. */
    private LocationSeedFile parseResource(String location, int columns) {
        return parseResource(location, columns, columns);
    }

    private LocationSeedFile parseResource(String location, int columns, int requiredColumns) {
        try (InputStream in = new ClassPathResource(location).getInputStream()) {
            return LocationSeedFile.parse(in, columns, requiredColumns);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private LocationSeedFile countriesFile() {
        return parseResource("data/locations/countries.tsv", 6, 3);
    }

    private LocationSeedFile citiesFile() {
        return parseResource("data/locations/cities.tsv", 5);
    }

    @Test
    void 영문_추천은_코스에_쓸_정식명으로_저장하고_잘못된_조합은_이유까지_교체한다() throws Exception {
        loader.run(null);
        var locations = new LocationQueryService(countryRepository, cityRepository);
        var assembler = new TasteProfileAssembler(new RecommendationPolicy(locations));
        var analysis = TasteAnalysisFixture.valid();
        var city = (ObjectNode) analysis.summary().get("recommendCity");
        city.put("countryName", "Taiwan").put("cityName", "Taipei");
        var saved = assembler.toDomain(UUID.randomUUID(), analysis.tasteProfile(), analysis.summary());
        var result = new ObjectMapper().readTree(saved.summaryJson()).path("recommendCity");
        assertThat(result.path("countryName").asText()).isEqualTo("대만");
        assertThat(result.path("cityName").asText()).isEqualTo("타이베이");
        assertThat(result.path("reason")).isEqualTo(city.path("reason"));
        assertThat(city.path("cityName").asText()).isEqualTo("Taipei");
        assertThat(locations.findDestination(result.path("countryName").asText(),
                result.path("cityName").asText())).isPresent();

        city.put("countryName", "중국");
        assertThat(locations.resolveRecommendation("중국", "Taipei", LocationLanguage.KO)).isEmpty();
        assertThat(locations.resolveRecommendation("대만", "타이베", LocationLanguage.KO)).isEmpty();
        saved = assembler.toDomain(UUID.randomUUID(), analysis.tasteProfile(), analysis.summary());
        result = new ObjectMapper().readTree(saved.summaryJson()).path("recommendCity");
        assertThat(result.path("reason")).isNotEqualTo(city.path("reason"));
        assertThat(locations.findDestination(result.path("countryName").asText(),
                result.path("cityName").asText())).isPresent();
    }

    @Test
    void 정식명만_검색하고_등록된_국가와_도시_조합만_허용한다() {
        loader.run(null);
        var service = new LocationQueryService(countryRepository, cityRepository);
        assertThat(service.listCities("taiwan", LocationLanguage.KO).cities())
                .extracting("cityName").contains("타이베이", "타이중", "가오슝", "타이난");
        assertThat(service.search("타이완", LocationLanguage.KO).results()).isEmpty();
        assertThat(service.search("타이페이", LocationLanguage.KO).results()).isEmpty();
        assertThat(service.resolveRecommendation("타이완", "타이베이", LocationLanguage.KO)).isEmpty();
        assertThat(service.resolveRecommendation("대만", "Taipei City", LocationLanguage.KO)).isEmpty();
        assertThat(service.findDestination("미국", "LA")).isEmpty();
        assertThat(service.findDestination("USA", "뉴욕")).isEmpty();
        assertThat(service.findDestination("미국", "로스앤젤레스")).isPresent();
        assertThat(service.findDestination("일본", "보라카이")).isEmpty();
        assertThat(service.findDestination("인도네시아", "발리")).isPresent();
        assertThat(service.findDestination("필리핀", "보라카이")).isPresent();
        assertThat(service.findDestination("일본", "유후인")).isPresent();
    }

    @Test
    void 커밋된_데이터셋이_그대로_적재된다() {
        loader.run(null);

        assertThat(countryRepository.count()).isEqualTo(203);
        assertThat(cityRepository.count()).isEqualTo(citiesFile().rows().size()).isGreaterThan(5_000);
    }

    @Test
    void 코스_생성은_해당_국가의_등록_도시만_정확히_찾는다() {
        loader.run(null);
        var service = new LocationQueryService(countryRepository, cityRepository);
        assertThat(service.findDestination("오스트리아", "빈"))
                .contains(new DestinationReader.Destination("오스트리아", "빈"));
        assertThat(service.findDestination("베트남", "빈"))
                .contains(new DestinationReader.Destination("베트남", "빈"));
        assertThat(service.findDestination("Brazil", "Sao Paulo"))
                .contains(new DestinationReader.Destination("Brazil", "São Paulo"));
        assertThat(service.findDestination("스위스", "인터라켄")).isPresent();
        assertThat(service.findDestination("팔레스타인", "나블루스")).isPresent();
        assertThat(service.findDestination("Vatican City", "Vatican City")).isPresent();
        assertThat(service.findDestination("일본", "서울")).isEmpty();
        assertThat(service.findDestination("일본", "도쿄역")).isEmpty();
        assertThat(service.findDestination("대만", "타이베이")).isPresent();
        assertThat(service.findDestination("중국", "타이베이")).isEmpty();
    }

    @Test
    void 국가의_수도와_통화가_실데이터에서_적재된다() {
        loader.run(null);

        CountryEntity japan = countryRepository.findById("JP").orElseThrow();
        assertThat(japan.getCapitalCityId()).isEqualTo("1850147");
        assertThat(japan.getCurrencyCode()).isEqualTo("JPY");
        assertThat(japan.getCurrencySymbol()).isEqualTo("¥");
        assertThat(countryRepository.findById("AQ")).isEmpty();
        assertThat(countryRepository.findById("VA")).isPresent();
        assertThat(countryRepository.findById("PS")).isPresent();
    }

    @Test
    void 도시_접두어_검색_인수기준이_실데이터에서_동작한다() {
        loader.run(null);

        var found = cityRepository.searchByPrefix(LikePatterns.prefix("서울"), BY_KO);
        assertThat(found).isNotEmpty();
        assertThat(found).first().satisfies(city -> {
            assertThat(city.getCountryId()).isEqualTo("KR");
            assertThat(city.getCountryNameKo()).isEqualTo("대한민국");
        });
        assertThat(countryRepository.findByAnySearchName("대한민국")).map(CountryEntity::getCountryId).contains("KR");
    }

    /** 두 언어 표시명이 실데이터에서 적재되고, 영문 키로도 같은 행을 찾는다. */
    @Test
    void 한국어와_영문_표시명이_함께_적재된다() {
        loader.run(null);

        CountryEntity japan = countryRepository.findById("JP").orElseThrow();
        assertThat(japan.getNameKo()).isEqualTo("일본");
        assertThat(japan.getNameEn()).isEqualTo("Japan");
        assertThat(countryRepository.findByAnySearchName("japan")).map(CountryEntity::getCountryId).contains("JP");
        CityEntity tokyo = cityRepository.findById("1850147").orElseThrow();
        assertThat(tokyo.getNameKo()).isEqualTo("도쿄");
        assertThat(tokyo.getNameEn()).isEqualTo("Tokyo");
        assertThat(cityRepository.findByCountryIdAndAnySearchName("JP", "tokyo", TOP_10))
                .extracting(CityEntity::getCityId).containsExactly("1850147");
    }

    @Test
    void 후보가_없으면_빈_목록이다() {
        loader.run(null);

        assertThat(cityRepository.searchByPrefix(LikePatterns.prefix("존재하지않는도시명"), BY_KO)).isEmpty();
    }

    @Test
    void 배포용_목록에서_실제_도시_경로와_공통_표지를_구분한다() {
        loader.run(null);
        var service = new LocationImageService(countryRepository, cityRepository, cityImageRepository,
                new LocationImageProperties("https://images.example/"));

        assertThat(service.findDestinationCover("대한민국", "서울"))
                .contains("https://images.example/locations/cities/1835848.jpg");
        assertThat(service.findDestinationCover("Japan", "Tokyo"))
                .contains("https://images.example/locations/cities/1850147.jpg");
        assertThat(service.findDestinationCover("일본", "미등록도시"))
                .contains("https://images.example/locations/cover.jpg");
    }

    @Test
    void 도시_사진은_객체_키를_사용하고_빈_버전으로_교체해도_국가와_도시는_유지한다() {
        loader.run(null);
        var bundled = parseResource("data/locations/city_images.tsv", 4);
        assertThat(cityImageRepository.count()).isEqualTo(bundled.rows().size());
        var countries = countriesFile();
        var images = LocationSeedFile.parse(new ByteArrayInputStream("""
                #version\ttest-images
                1850147\tlocations/cities/1850147.jpg\tmanual\ttokyo
                missing\tlocations/cities/missing.jpg\tmanual\torphan
                """.getBytes(StandardCharsets.UTF_8)), 4);
        writer.replace(countries, false, null, false, images, true);
        assertThat(cityImageRepository.count()).isOne();
        var service = new LocationImageService(countryRepository, cityRepository, cityImageRepository,
                new LocationImageProperties("https://images.example/"));
        assertThat(service.findCityImageUrl("일본", "도쿄"))
                .contains("https://images.example/locations/cities/1850147.jpg");

        var empty = LocationSeedFile.parse(new ByteArrayInputStream("""
                #version\ttest-empty
                # cityId\tobjectKey\tsource\tsourceId
                """.getBytes(StandardCharsets.UTF_8)), 4);
        writer.replace(countries, false, null, false, empty, true);
        // JDBC로 교체한 뒤 이전 조회가 남아 있는 테스트 트랜잭션의 1차 캐시를 비운다.
        entityManager.clear();
        assertThat(cityImageRepository.count()).isZero();
        assertThat(writer.currentVersion("city_images")).contains("test-empty");
        assertThat(service.findCityImageUrl("일본", "도쿄")).isEmpty();
        assertThat(countryRepository.count()).isEqualTo(countries.rows().size());
        assertThat(cityRepository.count()).isEqualTo(citiesFile().rows().size());
    }

    @Test
    void 버전이_같으면_다시_적재하지_않는다() {
        loader.run(null);
        long countriesAfterFirst = countryRepository.count();

        // 적재를 한 번 더 시켜도 테이블을 건드리지 않는다(delete+insert가 돌지 않는다).
        new JdbcTemplate(dataSource).update("delete from cities");
        loader.run(null);

        assertThat(countryRepository.count()).isEqualTo(countriesAfterFirst);
        assertThat(cityRepository.count()).isZero();
    }

    @Test
    void 국가만_바뀌어도_도시를_다시_적재해_국가명_사본을_갱신한다() {
        loader.run(null);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // 국가 데이터셋만 새 버전이 나간 상황을 만든다(도시 버전은 그대로).
        jdbc.update("update location_seed_state set version = ? where dataset = ?", "옛버전", "countries");
        // 도시 행의 국가명 사본이 낡았다고 가정.
        jdbc.update("update cities set country_name_ko = ?", "낡은국가명");

        loader.run(null);

        Long stale = jdbc.queryForObject(
                "select count(*) from cities where country_name_ko = ?", Long.class, "낡은국가명");
        assertThat(stale).isZero();
    }

    @Test
    void 국가만_적재되고_도시가_실패하면_다음_부팅이_둘_다_다시_넣는다() {
        loader.run(null);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // 국가 데이터셋만 새 버전이 나간 뒤, 도시 적재 도중 파드가 죽은 상황을 흉내낸다.
        // 두 적재가 한 트랜잭션이 아니었다면 국가만 '최신'으로 기록돼 다음 부팅이 둘 다 건너뛰고,
        // 도시의 국가명 사본은 영원히 낡은 채로 남는다.
        jdbc.update("update location_seed_state set version = ? where dataset = ?", "옛버전", "countries");
        jdbc.update("update cities set country_name_ko = ?", "낡은국가명");
        jdbc.update("delete from countries");

        loader.run(null);

        assertThat(countryRepository.count()).isEqualTo(203);
        Long stale = jdbc.queryForObject(
                "select count(*) from cities where country_name_ko = ?", Long.class, "낡은국가명");
        assertThat(stale).isZero();
    }

    @Test
    void 다른_인스턴스가_이미_적재했으면_아무것도_하지_않는다() {
        loader.run(null);
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        // 호출자(로더)는 '재적재 필요'로 판단해 둘 다 true 로 넘기지만, 트랜잭션에 들어간 시점엔
        // 다른 파드가 이미 같은 버전으로 마쳐둔 상황이다 — 3만 건을 다시 넣지 않고 빠져나가야 한다.
        String version = jdbc.queryForObject(
                "select version from location_seed_state where dataset = ?", String.class, "countries");
        long citiesBefore = cityRepository.count();

        writer.replace(countriesFile(), true, citiesFile(), true, null, false);

        assertThat(cityRepository.count()).isEqualTo(citiesBefore);
        assertThat(jdbc.queryForObject("select version from location_seed_state where dataset = ?",
                String.class, "countries")).isEqualTo(version);
    }

    @Test
    void 데이터셋_결함으로_적재가_실패하면_경합이_아니라_예외로_드러난다() {
        // city_id 가 중복인 데이터셋 — 경합이 아니라 파일 자체의 결함이다.
        LocationSeedFile broken = LocationSeedFile.parse(new ByteArrayInputStream("""
                #version\tbroken-v1
                1\t중복도시\tDup\tKR\t100
                1\t중복도시\tDup\tKR\t100
                """.getBytes(StandardCharsets.UTF_8)), 5);

        assertThatThrownBy(() -> writer.replace(countriesFile(), true, broken, true, null, false))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 국가_기준정보에_없는_국가의_도시는_들어오지_않는다() {
        loader.run(null);

        Long orphans = new JdbcTemplate(dataSource).queryForObject("""
                select count(*) from cities c
                where not exists (select 1 from countries n where n.country_id = c.country_id)
                """, Long.class);

        assertThat(orphans).isZero();
    }
}
