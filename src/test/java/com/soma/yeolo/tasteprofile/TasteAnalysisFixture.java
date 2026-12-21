package com.soma.yeolo.tasteprofile;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.soma.yeolo.tasteprofile.client.dto.AiTasteAnalysis;

/** API-AI-1의 전체 응답. 테스트에서 일부 필드를 바꿀 수 있도록 매번 새 트리를 반환한다. */
public final class TasteAnalysisFixture {
    private static final ObjectMapper JSON = new ObjectMapper();

    private TasteAnalysisFixture() {}

    public static AiTasteAnalysis valid() throws JsonProcessingException {
        return new AiTasteAnalysis(JSON.readTree("""
                {
                  "travelPurpose": {"relaxation":4,"sightseeing":3,"culturalExperience":3,"gourmet":4,
                    "natureExploration":3,"activity":3,"shopping":3,"festivalEvent":3,"wellness":3,"selfDevelopment":3},
                  "preferredLocationType": {"bigCity":3,"smallTownAlley":3,"natureHinterland":3,"beachResort":3,
                    "mountainPlateau":3,"historicalCity":3,"themeParkResort":3,"famousSpotPreferred":3,"hiddenSpotPreferred":3},
                  "activityPreference": {"viewing":3,"experience":3,"adventure":3,"photographyVideo":3,
                    "gourmetExploration":4,"nightlife":3,"shopping":3,"relaxation":3,"localInteraction":3},
                  "foodPreference": {"localFoodActive":3,"famousRestaurantCentered":3,"streetFood":3,"cafeDessert":4,
                    "fineDining":3,"familiarFoodPreferred":3,"dietaryRestriction":3,"sightseeingOverFood":3},
                  "travelPaceDensity":"balanced","spendingTendency":"cost_effective","companionType":"friends",
                  "seasonalEnvironmentPreference":["warm_region","off_season"]
                }
                """), JSON.readTree("""
                {
                  "intro":"분석 결과 원문","hashtags":["#미식","#카페","#문화"],
                  "types":[
                    {"typeCode":"FOOD","typeName":"미식","lowName":"가끔","highName":"자주","score":75},
                    {"typeCode":"CAFE_DESSERT","typeName":"카페","lowName":"가끔","highName":"자주","score":75},
                    {"typeCode":"CULTURE","typeName":"문화","lowName":"가끔","highName":"자주","score":50}
                  ],
                  "recommendCity":{"countryName":"일본","cityName":"오사카","reason":"먹거리"}
                }
                """));
    }
}
