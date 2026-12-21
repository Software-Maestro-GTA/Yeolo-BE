package com.soma.yeolo.tasteprofile.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.soma.yeolo.global.exception.BusinessException;
import com.soma.yeolo.global.exception.ErrorCode;
import com.soma.yeolo.location.domain.LocationLanguage;
import com.soma.yeolo.location.service.DestinationReader.Destination;
import com.soma.yeolo.location.service.LocationQueryService;
import com.soma.yeolo.tasteprofile.TasteAnalysisFixture;
import com.soma.yeolo.tasteprofile.domain.SourceType;
import com.soma.yeolo.tasteprofile.domain.TasteProfile;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TasteProfileAssemblerTest {

    private final LocationQueryService locations = mock(LocationQueryService.class);
    private final TasteProfileAssembler assembler = new TasteProfileAssembler(new RecommendationPolicy(locations));

    @BeforeEach
    void registerDestinations() {
        for (String city : List.of("오사카", "도쿄")) {
            when(locations.resolveRecommendation("일본", city, LocationLanguage.KO))
                    .thenReturn(Optional.of(new Destination("일본", city)));
        }
    }

    @Test
    void AI_결과의_상위분류를_추출하고_원본JSON을_보존한다() throws Exception {
        UUID userId = UUID.randomUUID();
        var analysis = TasteAnalysisFixture.valid();
        ObjectNode profile = (ObjectNode) analysis.tasteProfile();
        profile.put("sourceType", "behavior");
        TasteProfile result = assembler.toDomain(userId, profile, analysis.summary());

        assertThat(result.userId()).isEqualTo(userId);
        assertThat(result.sourceType()).isEqualTo(SourceType.BEHAVIOR);
        assertThat(result.travelPaceDensity()).isEqualTo("balanced");
        assertThat(result.spendingTendency()).isEqualTo("cost_effective");
        assertThat(result.companionType()).isEqualTo("friends");
        assertThat(result.seasonalEnvironmentPreference()).containsExactly("warm_region", "off_season");
        assertThat(result.profileJson()).isEqualTo(profile.toString());
        assertThat(result.summaryJson()).isEqualTo(analysis.summary().toString());
    }

    @Test
    void sourceType이_없으면_behavior로_기본_설정한다() throws Exception {
        var analysis = TasteAnalysisFixture.valid();
        var result = assembler.toDomain(UUID.randomUUID(), analysis.tasteProfile(), analysis.summary());
        assertThat(result.sourceType()).isEqualTo(SourceType.BEHAVIOR);
    }

    @ParameterizedTest
    @ValueSource(strings = {"travelPurpose", "travelPaceDensity", "preferredLocationType", "activityPreference",
            "spendingTendency", "companionType", "foodPreference", "seasonalEnvironmentPreference"})
    void 코스에_전달할_취향_필수_필드가_빠지면_실패한다(String field) throws Exception {
        var analysis = TasteAnalysisFixture.valid();
        ((ObjectNode) analysis.tasteProfile()).remove(field);
        assertInvalid(analysis.tasteProfile(), analysis.summary());
    }

    @Test
    void 범위를_벗어난_취향_점수나_알_수_없는_분류는_실패한다() throws Exception {
        var analysis = TasteAnalysisFixture.valid();
        ObjectNode profile = (ObjectNode) analysis.tasteProfile();
        ObjectNode purpose = (ObjectNode) profile.get("travelPurpose");
        purpose.put("relaxation", 6);
        assertInvalid(profile, analysis.summary());
        purpose.put("relaxation", 3.5);
        assertInvalid(profile, analysis.summary());
        purpose.put("relaxation", 3);
        profile.put("companionType", "invalid");
        assertInvalid(profile, analysis.summary());
    }

    @Test
    void 누락됐거나_조회할_수_없는_요약은_실패한다() throws Exception {
        var analysis = TasteAnalysisFixture.valid();
        JsonNode profile = analysis.tasteProfile();
        ObjectNode summary = (ObjectNode) analysis.summary();
        assertInvalid(profile, null);
        assertInvalid(profile, summary.nullNode());
        assertInvalid(profile, summary.objectNode());
        assertInvalid(profile, summary.deepCopy().put("types", "format-error"));
        assertInvalid(profile, summary.deepCopy().put("intro", 7));
        ((ObjectNode) summary.at("/types/0")).put("score", "not-a-number");
        assertInvalid(profile, summary);
    }

    private void assertInvalid(JsonNode profile, JsonNode summary) {
        assertThatThrownBy(() -> assembler.toDomain(UUID.randomUUID(), profile, summary))
                .isInstanceOfSatisfying(BusinessException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_ANALYSIS_ERROR));
    }
}
