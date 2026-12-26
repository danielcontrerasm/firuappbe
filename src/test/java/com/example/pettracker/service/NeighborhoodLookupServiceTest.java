package com.example.pettracker.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.example.pettracker.dto.PetNeighborhoodDto;
import com.example.pettracker.entity.Location;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.service.NeighborhoodLookupService.Address;
import java.time.LocalDateTime;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class NeighborhoodLookupServiceTest {
    private static final String BASE_URL = "https://example.invalid";
    private static final String RESPONSE = """
            {"address":{"city":"Medellín","neighbourhood":"Centro","district":"Comuna 10"}}
            """;

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final NeighborhoodLookupService service = new NeighborhoodLookupService(builder, BASE_URL, "test", true);

    @Test
    void cachesOnlyGeographicFieldsAndKeepsExactCoordinateKeys() {
        server.expect(queryParam("lat", "6.25")).andExpect(queryParam("lon", "-75.5"))
                .andRespond(withSuccess(RESPONSE, MediaType.APPLICATION_JSON));
        LocalDateTime time = LocalDateTime.of(2026, 1, 1, 8, 30);
        Location first = Location.builder().pet(Pet.builder().id(1L).build()).latitude(6.25).longitude(-75.5)
                .timestamp(time).build();
        Location second = Location.builder().pet(Pet.builder().id(2L).build()).latitude(6.25).longitude(-75.5)
                .timestamp(time.plusHours(1)).build();

        assertThat(service.resolveNeighborhood(first).petId()).isEqualTo(1L);
        assertThat(service.resolveNeighborhood(second)).isEqualTo(new PetNeighborhoodDto(
                2L, 6.25, -75.5, "2026-01-01T09:30", "Centro", "Comuna 10", "Medellín", null, "nominatim", true));
        assertThat(service.cached(6.25, -75.5)).isPresent();
        assertThat(service.cached(6.250001, -75.5)).isEmpty();
        assertThat(service.cached(6.25, -75.500001)).isEmpty();
        server.verify();
    }

    @Test
    void disabledLookupsDoNotContactProviderOrFillCache() {
        NeighborhoodLookupService disabled = new NeighborhoodLookupService(builder, BASE_URL, "test", false);
        assertThat(disabled.lookup(6, -75).source()).isEqualTo("reverse-geocoding-disabled");
        assertThat(disabled.cached(6, -75)).isEmpty();
    }

    @Test
    void retriesAfterProviderFailureAndEmptyResult() {
        server.expect(queryParam("lat", "6.0")).andRespond(withServerError());
        server.expect(queryParam("lat", "6.0")).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server.expect(queryParam("lat", "6.0")).andRespond(withSuccess(RESPONSE, MediaType.APPLICATION_JSON));

        assertThat(service.lookup(6, -75).source()).isEqualTo("reverse-geocoding-failed");
        assertThat(service.lookup(6, -75).source()).isEqualTo("reverse-geocoding-empty-response");
        assertThat(service.lookup(6, -75).neighborhood()).isEqualTo("Centro");
        server.verify();
    }

    @Test
    void simultaneousRequestsShareOneSuccessfulLookup() throws Exception {
        server.expect(queryParam("lat", "6.0")).andRespond(withSuccess(RESPONSE, MediaType.APPLICATION_JSON));
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<Address> lookup = () -> {
            start.await(5, TimeUnit.SECONDS);
            return service.lookup(6, -75);
        };
        try (var workers = Executors.newFixedThreadPool(2)) {
            Future<Address> first = workers.submit(lookup);
            Future<Address> second = workers.submit(lookup);
            Address address = first.get(5, TimeUnit.SECONDS);
            assertThat(address.neighborhood()).isEqualTo("Centro");
            assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo(address);
        }
        server.verify();
    }
}
