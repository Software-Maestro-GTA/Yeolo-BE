package com.soma.yeolo.tasteprofile.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.soma.yeolo.tasteprofile.domain.GeoLocation;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 같은 역지오코딩 응답의 시설명과 주변 장소를 대조한다. 순위나 직선거리만으로 방문을 추정하지 않는다. */
final class GooglePlaceMatcher {

    private static final Set<String> EXCLUDED = Set.of(
            "transit_station", "bus_station", "train_station", "subway_station", "light_rail_station",
            "airport", "health", "hospital", "doctor", "pharmacy", "dentist", "drugstore", "bank",
            "residential_building", "apartment_building", "apartment_complex", "housing_complex");
    private static final Set<String> PARKS = Set.of("park", "national_park", "natural_feature", "botanical_garden");
    private static final Set<String> FACILITIES = Set.of(
            "museum", "art_gallery", "performing_arts_theater", "tourist_attraction", "historical_landmark",
            "historical_place", "place_of_worship", "buddhist_temple", "amusement_park", "theme_park");
    private static final Set<String> ADDRESS_TYPES = Set.of(
            "political", "country", "locality", "sublocality", "neighborhood", "postal_code",
            "street_address", "route", "intersection", "premise", "subpremise", "plus_code");

    private GooglePlaceMatcher() {}

    static GeoLocation match(JsonNode root, GeoLocation fallback) {
        Set<String> names = new HashSet<>();
        Set<Place> direct = new HashSet<>();
        for (JsonNode result : root.path("results")) {
            List<String> resultTypes = types(result);
            if (!Collections.disjoint(resultTypes, EXCLUDED)) continue;
            for (JsonNode component : result.path("address_components")) {
                List<String> tags = types(component);
                String name = component.path("long_name").textValue();
                if (name == null || name.isBlank() || !Collections.disjoint(tags, EXCLUDED)) continue;
                if (tags.contains("point_of_interest") || tags.contains("establishment") || isVenue(tags)) {
                    names.add(normalize(name));
                }
                // 주소의 건물명에 건물 내 카페 등의 업종을 붙이지 않는다.
                if (tags.stream().anyMatch(tag -> isSpecific(tag) && resultTypes.contains(tag))) {
                    direct.add(new Place(name, resultTypes));
                }
            }
        }

        List<Place> within = new ArrayList<>();
        List<Place> corroborated = new ArrayList<>();
        List<Place> adjacent = new ArrayList<>();
        for (JsonNode landmark : root.path("address_descriptor").path("landmarks")) {
            List<String> tags = types(landmark);
            String name = landmark.path("display_name").path("text").textValue();
            if (name == null || name.isBlank()) continue;
            // B가 같은 시설을 길 건너편 등으로 판정했다면 A의 이름으로 다시 채택하지 않는다.
            String normalized = normalize(name);
            direct.removeIf(candidate -> normalize(candidate.name()).equals(normalized));
            if (!Collections.disjoint(tags, EXCLUDED) || !isVenue(tags)) continue;
            Place place = new Place(name, tags);
            String relation = landmark.path("spatial_relationship").asText();
            if ("WITHIN".equals(relation)) {
                within.add(place);
                continue;
            }
            if (!"BESIDE".equals(relation) && !"NEAR".equals(relation)) continue;
            JsonNode meters = landmark.path("straight_line_distance_meters");
            if (!meters.isNumber() || !Double.isFinite(meters.doubleValue()) || meters.doubleValue() < 0) continue;
            double distance = meters.doubleValue();
            if (distance <= corroborationRadius(tags) && names.contains(normalized)) {
                corroborated.add(place);
            } else if (distance <= ("BESIDE".equals(relation) ? 15 : 10)) {
                adjacent.add(place);
            }
        }

        // 같은 우선순위에 경쟁 후보가 있으면 아래 단계의 임의 후보로 대체하지 않는다.
        for (var group : List.of(within, corroborated, adjacent, direct)) {
            if (group.size() > 1) break;
            if (group.size() == 1) return group.iterator().next().at(fallback);
        }
        List<String> addressTypes = fallback.placeTypes().stream()
                .filter(type -> ADDRESS_TYPES.contains(type) || type.startsWith("administrative_area_level_")
                        || type.startsWith("sublocality_level_"))
                .toList();
        return new Place(fallback.placeName(), addressTypes).at(fallback);
    }

    private static int corroborationRadius(List<String> types) {
        if (!Collections.disjoint(types, PARKS)) return 300;
        if (types.contains("shopping_mall")) return 100;
        if (!Collections.disjoint(types, FACILITIES)) return 50;
        return 15;
    }

    private static boolean isVenue(List<String> types) {
        return types.stream().anyMatch(GooglePlaceMatcher::isSpecific);
    }

    private static boolean isSpecific(String type) {
        return PARKS.contains(type) || FACILITIES.contains(type) || switch (type) {
            case "cafe", "coffee_shop", "bakery", "dessert_shop", "restaurant", "night_club", "bar",
                    "store", "shopping_mall", "department_store", "beach", "mountain", "hiking_area",
                    "resort_hotel", "ski_resort", "spa", "wellness_center", "yoga_studio", "library",
                    "event_venue", "workshop", "sports_activity_location", "adventure_sports_center" -> true;
            default -> type.endsWith("_restaurant") || type.endsWith("_store");
        };
    }

    private static String normalize(String name) {
        return Normalizer.normalize(name, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", "")
                // 미술관·박물관의 지점 표기만 통일한다. 서울관과 과천관은 구분한다.
                .replaceFirst("((?:미술관|박물관)[가-힣]{2,})관$", "$1");
    }

    private static List<String> types(JsonNode node) {
        List<String> tags = new ArrayList<>();
        for (JsonNode value : node.path("types")) {
            if (value.isTextual() && !value.textValue().isBlank()) tags.add(value.textValue());
        }
        return tags;
    }

    private record Place(String name, List<String> types) {
        GeoLocation at(GeoLocation address) {
            return new GeoLocation(address.country(), address.city(), address.region(), address.district(), name, types);
        }
    }
}
