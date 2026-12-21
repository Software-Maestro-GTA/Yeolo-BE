package com.soma.yeolo.tasteprofile.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.location.domain.LocationLanguage;
import com.soma.yeolo.tasteprofile.domain.SourceType;
import com.soma.yeolo.tasteprofile.domain.TasteProfile;
import com.soma.yeolo.tasteprofile.dto.TasteSummaryResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** API-AI-1 결과가 코스 생성과 취향 조회 양쪽에서 사용 가능한지 확인하고 원본 JSON을 보존한다. */
@Component
@RequiredArgsConstructor
public class TasteProfileAssembler {
    private final RecommendationPolicy recommendations;

    private static final Set<String> PACES = Set.of(
            "slow_stay", "balanced", "dense_schedule", "spontaneous", "long_stay");
    private static final Set<String> SPENDING = Set.of("cost_effective", "moderate", "luxury");
    private static final Set<String> COMPANIONS = Set.of(
            "solo", "couple", "friends", "family", "with_children", "with_parents", "group", "with_pet", "social");
    private static final Set<String> SEASONS = Set.of(
            "warm_region", "cold_region", "summer_resort", "winter_sports",
            "spring_flower_autumn_foliage", "dry_weather", "off_season", "peak_season");

    // 기존 프로필 조회는 그대로 두고, 새 응답은 타입 강제 변환 없이 조회 DTO로 읽혀야 한다.
    private static final ObjectMapper SUMMARY_MAPPER = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .withCoercionConfig(LogicalType.Textual, config -> config
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .build();

    public TasteProfile toDomain(UUID userId, JsonNode profile, JsonNode summary) {
        if (profile == null || !profile.isObject() || summary == null || !summary.isObject()) {
            throw new BusinessException(ErrorCode.AI_ANALYSIS_ERROR);
        }
        summary = validateSummary(summary);
        validateScores(profile.path("travelPurpose"), "relaxation", "sightseeing", "culturalExperience", "gourmet",
                "natureExploration", "activity", "shopping", "festivalEvent", "wellness", "selfDevelopment");
        validateScores(profile.path("preferredLocationType"), "bigCity", "smallTownAlley", "natureHinterland",
                "beachResort", "mountainPlateau", "historicalCity", "themeParkResort", "famousSpotPreferred",
                "hiddenSpotPreferred");
        validateScores(profile.path("activityPreference"), "viewing", "experience", "adventure", "photographyVideo",
                "gourmetExploration", "nightlife", "shopping", "relaxation", "localInteraction");
        validateScores(profile.path("foodPreference"), "localFoodActive", "famousRestaurantCentered", "streetFood",
                "cafeDessert", "fineDining", "familiarFoodPreferred", "dietaryRestriction", "sightseeingOverFood");
        JsonNode seasons = profile.path("seasonalEnvironmentPreference");
        if (!seasons.isArray() || seasons.isEmpty()) {
            throw new BusinessException(ErrorCode.AI_ANALYSIS_ERROR);
        }
        List<String> preferences = new ArrayList<>(seasons.size());
        seasons.forEach(season -> preferences.add(requireChoice(season, SEASONS)));
        return new TasteProfile(
                userId, resolveSourceType(profile), profile.toString(),
                requireChoice(profile.path("travelPaceDensity"), PACES),
                requireChoice(profile.path("spendingTendency"), SPENDING),
                requireChoice(profile.path("companionType"), COMPANIONS),
                preferences, summary.toString()
        );
    }

    private SourceType resolveSourceType(JsonNode node) {
        try {
            return node.hasNonNull("sourceType")
                    ? SourceType.fromValue(node.get("sourceType").textValue()) : SourceType.BEHAVIOR;
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.AI_ANALYSIS_ERROR, e);
        }
    }

    private String requireChoice(JsonNode node, Set<String> choices) {
        if (!node.isTextual() || !choices.contains(node.textValue())) {
            throw new BusinessException(ErrorCode.AI_ANALYSIS_ERROR);
        }
        return node.textValue();
    }

    private void validateScores(JsonNode group, String... fields) {
        for (String field : fields) {
            JsonNode value = group.path(field);
            if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 1 || value.intValue() > 5) {
                throw new BusinessException(ErrorCode.AI_ANALYSIS_ERROR);
            }
        }
    }

    private JsonNode validateSummary(JsonNode summary) {
        TasteSummaryResponse result;
        try {
            result = SUMMARY_MAPPER.treeToValue(summary, TasteSummaryResponse.class);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.AI_ANALYSIS_ERROR, e);
        }
        var city = result.recommendCity();
        if (blank(result.intro()) || city == null || blank(city.countryName()) || blank(city.cityName())
                || blank(city.reason()) || result.hashtags() == null || result.hashtags().isEmpty()
                || result.hashtags().stream().anyMatch(this::blank)
                || result.types() == null || result.types().isEmpty()) {
            throw new BusinessException(ErrorCode.AI_ANALYSIS_ERROR);
        }
        for (var type : result.types()) {
            if (type == null || blank(type.typeCode()) || blank(type.typeName()) || blank(type.lowName())
                    || blank(type.highName()) || type.score() == null || !Double.isFinite(type.score())
                    || type.score() < 0 || type.score() > 100) {
                throw new BusinessException(ErrorCode.AI_ANALYSIS_ERROR);
            }
        }
        var resolved = recommendations.resolve(city, LocationLanguage.KO);
        if (resolved.equals(city)) {
            return summary;
        }
        JsonNode copy = summary.deepCopy();
        ObjectNode recommendation = (ObjectNode) copy.get("recommendCity");
        recommendation.put("countryName", resolved.countryName());
        recommendation.put("cityName", resolved.cityName());
        recommendation.put("reason", resolved.reason());
        recommendation.remove("imageUrl");
        return copy;
    }

    private boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
