package com.example.pettracker.service;

import com.example.pettracker.dto.PetNeighborhoodDto;
import com.example.pettracker.entity.Location;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.text.Normalizer;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
@EnableConfigurationProperties(NeighborhoodLookupService.NominatimSettings.class)
public class NeighborhoodLookupService {

    @ConfigurationProperties("geocoding.nominatim")
    record NominatimSettings(
            @DefaultValue("https://nominatim.openstreetmap.org") String baseUrl,
            @DefaultValue("pettracker/1.0") String userAgent,
            @DefaultValue("true") boolean enabled,
            @DefaultValue("750ms") Duration connectTimeout,
            @DefaultValue("1500ms") Duration readTimeout) {}

    private record Coordinates(double latitude, double longitude) {}

    public record Address(String city, String displayName, String neighborhood, String district,
                          Boolean resolved, String source) {
        private static Address unresolved(String source) {
            return new Address(null, null, null, null, false, source);
        }
    }

    private final RestClient restClient;
    private final boolean enabled;
    private final Cache<Coordinates, Address> addresses = Caffeine.newBuilder()
            .maximumSize(2_000)
            .expireAfterWrite(Duration.ofMinutes(15))
            .build();

    @Autowired
    NeighborhoodLookupService(RestClient.Builder builder, NominatimSettings settings) {
        this(builder.requestFactory(requestFactory(settings)), settings.baseUrl(), settings.userAgent(), settings.enabled());
    }

    private static SimpleClientHttpRequestFactory requestFactory(NominatimSettings settings) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(settings.connectTimeout());
        factory.setReadTimeout(settings.readTimeout());
        return factory;
    }

    public NeighborhoodLookupService(RestClient.Builder builder, String baseUrl, String userAgent, boolean enabled) {
        this.restClient = builder.baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
                .build();
        this.enabled = enabled;
    }

    public PetNeighborhoodDto resolveNeighborhood(Location location) {
        if (location == null) {
            return null;
        }
        Address address = lookup(location.getLatitude(), location.getLongitude());
        return new PetNeighborhoodDto(
                location.getPet() == null ? null : location.getPet().getId(),
                location.getLatitude(),
                location.getLongitude(),
                location.getTimestamp() == null ? null : location.getTimestamp().toString(),
                address.neighborhood(), address.district(), address.city(), address.displayName(),
                address.source(), address.resolved());
    }

    public Optional<Address> cached(double latitude, double longitude) {
        return Optional.ofNullable(addresses.getIfPresent(new Coordinates(latitude, longitude)));
    }

    public Address lookup(double latitude, double longitude) {
        if (!enabled) {
            return Address.unresolved("reverse-geocoding-disabled");
        }
        try {
            Address value = addresses.get(new Coordinates(latitude, longitude), this::fetch);
            return value == null ? Address.unresolved("reverse-geocoding-empty-response") : value;
        } catch (RestClientException exception) {
            return Address.unresolved("reverse-geocoding-failed");
        }
    }

    private Address fetch(Coordinates coordinates) {
        JsonNode response = restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/reverse")
                        .queryParam("format", "jsonv2")
                        .queryParam("lat", coordinates.latitude())
                        .queryParam("lon", coordinates.longitude())
                        .queryParam("zoom", 18)
                        .queryParam("addressdetails", 1)
                        .build())
                .retrieve()
                .body(JsonNode.class);

        // A null loader result leaves the key absent so the next request can retry.
        if (response == null || response.has("error")) {
            return null;
        }
        JsonNode address = response.path("address");
        String neighborhood = firstText(address,
                "neighbourhood", "suburb", "quarter", "residential", "borough", "hamlet");
        String displayName = text(response, "display_name");
        String district = firstText(address, "city_district", "district");
        String city = firstText(address, "city", "municipality", "town", "county");
        if (city == null && displayName == null && neighborhood == null && district == null) {
            return null;
        }
        if (district == null) {
            district = extractComunaFromDisplayName(displayName, city, neighborhood);
        }
        boolean resolved = isMedellin(city, district) && neighborhood != null;
        return new Address(city, displayName, neighborhood, district, resolved, "nominatim");
    }

    private boolean isMedellin(String city, String district) {
        return containsMedellin(city) || containsMedellin(district);
    }

    private boolean containsMedellin(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        return normalized.contains("medellin");
    }

    private String firstText(JsonNode node, String... fields) {
        for (String field : fields) {
            String value = text(node, field);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String text(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text == null || text.isBlank() ? null : text;
    }

    private String extractComunaFromDisplayName(String displayName, String city, String neighborhood) {
        if (displayName == null || displayName.isBlank()) {
            return null;
        }

        String[] parts = displayName.split(",");
        String normalizedNeighborhood = normalize(neighborhood);
        int cityIndex = -1;

        for (int i = 0; i < parts.length; i++) {
            String part = clean(parts[i]);
            if (part == null) {
                continue;
            }
            if (containsComuna(part)) {
                return part;
            }
            if (containsMedellin(part) || (city != null && normalize(part).equals(normalize(city)))) {
                cityIndex = i;
            }
        }

        if (cityIndex > 0) {
            for (int i = cityIndex - 1; i >= 0; i--) {
                String candidate = clean(parts[i]);
                if (candidate == null) {
                    continue;
                }
                String normalizedCandidate = normalize(candidate);
                if (normalizedCandidate.equals(normalizedNeighborhood)) {
                    continue;
                }
                if (isAdministrativeTail(candidate)) {
                    continue;
                }
                return candidate;
            }
        }

        return null;
    }

    private boolean containsComuna(String value) {
        return normalize(value).contains("comuna");
    }

    private boolean isAdministrativeTail(String value) {
        String normalized = normalize(value);
        return normalized.contains("valle de aburra")
                || normalized.contains("antioquia")
                || normalized.contains("colombia")
                || normalized.contains("rap del agua y la montana");
    }

    private String clean(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isBlank() ? null : trimmed;
    }

    private String normalize(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }
}
