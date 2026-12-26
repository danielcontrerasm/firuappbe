package com.example.pettracker.controller;

import com.example.pettracker.entity.DogWalk;
import com.example.pettracker.entity.DogWalkPosition;
import com.example.pettracker.entity.Location;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.PetAccess;
import com.example.pettracker.entity.TemporaryPetAccess;
import com.example.pettracker.entity.User;
import com.example.pettracker.security.JwtProvider;
import com.example.pettracker.service.AppTimeService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "gps.listener.port=0")
@AutoConfigureMockMvc
@Transactional
class PetListsIntegrationTest {
    private static final LocalDateTime FIX_TIME = LocalDateTime.of(2026, 1, 5, 10, 15);
    private static final String DASHBOARD = "?view=compact&context=dashboard";
    private static final String DIRECTORY = "?view=compact&context=directory";

    @Autowired MockMvc mvc;
    @Autowired JwtProvider jwt;
    @Autowired ObjectMapper json;
    @Autowired EntityManager em;
    @SpyBean AppTimeService clock;

    @Test
    void latestFixUsesTimeThenIdAndCompactViewsExcludePrivateDetails() throws Exception {
        User viewer = user(User.Role.USER);
        Pet own = pet(viewer);
        Pet noFix = pet(viewer);
        Pet shared = pet(user(User.Role.USER));
        em.persist(PetAccess.builder().user(viewer).pet(shared).build());
        grant(viewer, shared).setCanViewLocation(false);
        fix(own, FIX_TIME, "Old");
        Location latest = fix(own, FIX_TIME, "Centro");
        fix(own, FIX_TIME.minusMinutes(1), "Late arrival");
        fix(shared, FIX_TIME, "Shared");

        JsonNode pets = list(viewer, "");
        assertThat(pets).extracting(row -> row.required("id").asLong())
                .containsExactly(own.getId(), noFix.getId(), shared.getId());
        JsonNode first = pets.get(0);
        assertThat(first.required("ownerEmail").asText()).isEqualTo(viewer.getEmail());
        assertThat(first.required("imageUrl").asText()).isEqualTo("/api/pets/" + own.getId() + "/image");
        assertThat(first.required("neighborhood").asText()).isEqualTo("Centro");
        assertThat(pets.get(1).required("neighborhood").isNull()).isTrue();
        assertThat(pets.get(2).required("neighborhood").asText()).isEqualTo("Shared");
        JsonNode card = list(viewer, "?view=compact").get(0);
        assertThat(card.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("id", "name", "type", "race", "status", "statusLabel", "neighborhood");
        assertThat(card.required("neighborhood").asText()).isEqualTo("Centro");

        JsonNode locations = list(viewer, "/locations");
        assertThat(locations).extracting(row -> row.required("petId").asLong())
                .containsExactly(own.getId(), shared.getId());
        assertThat(locations.get(0).required("id").asLong()).isEqualTo(latest.getId());
        assertThat(locations.get(0).required("timestamp").asText()).isEqualTo("2026-01-05T10:15:00");
        assertThat(locations.get(0).required("address").asText()).isEqualTo("Stored address");
        JsonNode point = list(viewer, "/locations?view=compact").get(0);
        assertThat(point.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "petId", "petName",
                "latitude", "longitude", "timestamp", "batteryPercent", "batteryVoltage");
        assertThat(point.required("id").asLong()).isEqualTo(latest.getId());
        assertThat(point.required("batteryPercent").asInt()).isEqualTo(85);
    }

    @Test
    void dashboardAndDirectoryExposeDistinctFieldsAndKeepPageBoundaries() throws Exception {
        User viewer = user(User.Role.USER);
        User other = user(User.Role.USER);
        Pet shared = pet(other);
        em.persist(PetAccess.builder().user(viewer).pet(shared).build());
        Pet own = pet(viewer);
        own.setAge(3);
        own.setWeight(12.5);
        own.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        own.setImei(UUID.randomUUID().toString());
        own.setTerminalId(UUID.randomUUID().toString());
        fix(own, FIX_TIME, "Centro");
        Pet temporary = pet(other);
        grant(viewer, temporary).setCanViewLocation(false);
        fix(temporary, FIX_TIME, "Private");

        JsonNode dashboard = list(viewer, DASHBOARD);
        assertThat(dashboard).extracting(row -> row.required("id").asLong())
                .containsExactly(shared.getId(), own.getId(), temporary.getId());
        assertThat(dashboard.get(0).required("canManage").booleanValue()).isFalse();
        assertThat(dashboard.get(0).required("age").isNull()).isTrue();
        assertThat(dashboard.get(0).required("city").isNull()).isTrue();
        JsonNode card = dashboard.get(1);
        assertThat(card.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "name", "type", "race",
                "status", "age", "weight", "ownerName", "canManage", "city", "neighborhood", "imageUrl");
        assertThat(card.required("canManage").booleanValue()).isTrue();
        assertThat(card.required("age").asInt()).isEqualTo(3);
        assertThat(card.required("weight").asDouble()).isEqualTo(12.5);
        assertThat(card.required("city").asText()).isEqualTo("City");
        assertThat(card.required("neighborhood").asText()).isEqualTo("Centro");
        assertThat(card.required("imageUrl").asText()).isEqualTo("/api/pets/" + own.getId() + "/image");
        assertThat(dashboard.get(2).required("canManage").booleanValue()).isFalse();
        assertThat(dashboard.get(2).required("neighborhood").isNull()).isTrue();

        JsonNode directory = list(viewer, DIRECTORY);
        assertThat(directory).hasSize(1);
        JsonNode entry = directory.get(0);
        assertThat(entry.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "name", "type", "race",
                "status", "age", "weight", "ownerName", "canManage", "createdAt", "imageUrl");
        assertThat(entry.required("id").asLong()).isEqualTo(own.getId());
        assertThat(entry.required("canManage").booleanValue()).isTrue();
        assertThat(entry.required("createdAt").asText()).isEqualTo(own.getCreatedAt().toString());
        assertThat(list(viewer, DIRECTORY + "&size=1")).isEmpty();
        assertThat(list(viewer, DIRECTORY + "&size=1&page=1").get(0)).isEqualTo(entry);
        assertThat(list(viewer, "").get(1).required("imei").asText()).isEqualTo(own.getImei());

        JsonNode points = list(viewer, "/locations" + DASHBOARD);
        assertThat(points).hasSize(1);
        JsonNode point = points.get(0);
        assertThat(point.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "petId", "petName",
                "latitude", "longitude", "timestamp", "batteryPercent", "batteryVoltage",
                "address", "city", "neighborhood");
        assertThat(point.required("petId").asLong()).isEqualTo(own.getId());
        assertThat(point.required("address").asText()).isEqualTo("Stored address");
        assertThat(point.required("city").asText()).isEqualTo("City");
        assertThat(point.required("neighborhood").asText()).isEqualTo("Centro");
    }

    @Test
    void filtersBeforePagingAndReevaluatesOverlappingGrantsOnEveryRead() throws Exception {
        User viewer = user(User.Role.USER);
        User owner = user(User.Role.USER);
        doReturn(FIX_TIME.atZone(clock.zoneId()).toInstant()).when(clock).nowInstant();
        Pet temporary = pet(owner);
        fix(temporary, FIX_TIME, "Private");
        TemporaryPetAccess limited = grant(viewer, temporary);
        limited.setCanViewLocation(false);
        TemporaryPetAccess recurring = grant(viewer, temporary);
        recurring.setRecurring(true);
        recurring.setRecurringDays("MONDAY,TUESDAY,WEDNESDAY,THURSDAY,FRIDAY,SATURDAY,SUNDAY");
        recurring.setRecurringStartTime(LocalTime.of(10, 0));
        recurring.setRecurringEndTime(LocalTime.of(11, 0));
        grant(viewer, pet(owner)).setAcceptedAt(null);
        grant(viewer, pet(owner)).setExpiresAt(clock.nowInstant().minusSeconds(1));
        grant(viewer, pet(owner)).setActive(false);
        Pet own = pet(viewer);

        assertThat(list(viewer, "?page=-1&size=0")).extracting(row -> row.required("id").asLong())
                .containsExactly(own.getId());
        assertThat(list(viewer, "?page=1&size=1").get(0).required("neighborhood").asText()).isEqualTo("Private");
        assertThat(list(viewer, "?page=2&size=1")).isEmpty();
        assertThat(list(viewer, "?page=2147483647&size=100")).isEmpty();
        assertThat(list(viewer, "/locations")).isEmpty();
        assertThat(list(viewer, "/locations?view=compact")).isEmpty();

        recurring.setRecurringDays(FIX_TIME.plusDays(3).getDayOfWeek().name());
        JsonNode restricted = list(viewer, "").get(1);
        assertThat(restricted.required("city").isNull()).isTrue();
        assertThat(restricted.required("comuna").isNull()).isTrue();
        assertThat(restricted.required("neighborhood").isNull()).isTrue();
        assertThat(list(viewer, "?view=compact").get(1).path("neighborhood").asText("")).isEmpty();
        limited.setRevokedAt(clock.nowInstant());
        assertThat(list(viewer, "")).extracting(row -> row.required("id").asLong()).containsExactly(own.getId());
    }

    @Test
    void administratorCanListAllPetsButOnlySeesOwnOrPermanentlySharedLocations() throws Exception {
        User admin = user(User.Role.ADMIN);
        Pet other = pet(user(User.Role.USER));
        fix(other, FIX_TIME, "Other");
        long page = em.createQuery("select count(p) from Pet p where p.id < :id", Long.class)
                .setParameter("id", other.getId()).getSingleResult();
        assertThat(list(admin, "?size=1&page=" + page)).extracting(row -> row.required("id").asLong())
                .containsExactly(other.getId());
        assertThat(list(admin, DASHBOARD + "&size=1&page=" + page).get(0).required("canManage").booleanValue())
                .isTrue();
        assertThat(list(admin, DIRECTORY + "&size=1&page=" + page).get(0).required("canManage").booleanValue())
                .isTrue();
        assertThat(list(admin, "/locations")).isEmpty();
        admin.setRole(User.Role.USER);
        assertThat(list(admin, "")).isEmpty();
        assertThat(list(admin, DIRECTORY)).isEmpty();
    }

    @Test
    void weeklyDistancesMatchIndividualWalksAndRequireHistoryPermission() throws Exception {
        Instant monday = FIX_TIME.atZone(clock.zoneId()).toInstant();
        doReturn(monday).when(clock).nowInstant();
        User owner = user(User.Role.USER);
        Pet active = pet(owner);
        Pet idle = pet(owner);
        User other = user(User.Role.USER);
        pet(other);
        Pet temporary = pet(other);
        TemporaryPetAccess limited = grant(owner, temporary);
        limited.setCanViewHistory(false);
        DogWalk walk = DogWalk.builder().pet(active).owner(owner).startedAt(monday)
                .status(DogWalk.Status.IN_PROGRESS).build();
        em.persist(walk);
        em.persist(DogWalkPosition.builder().dogWalk(walk).recordedAt(monday)
                .latitude(6.2).longitude(-75.6).build());
        em.persist(DogWalkPosition.builder().dogWalk(walk).recordedAt(monday.plusSeconds(60))
                .latitude(6.201).longitude(-75.6).build());

        JsonNode batch = list(owner, "/walk-distance/week");
        assertThat(batch.fieldNames()).toIterable()
                .containsExactlyInAnyOrder(active.getId().toString(), idle.getId().toString());
        JsonNode week = batch.required(active.getId().toString());
        assertThat(week).hasSize(7).isEqualTo(list(owner,
                "/" + active.getId() + "/walk-distance/week?weekStart=" + FIX_TIME.toLocalDate()));
        assertThat(week.get(0).required("distanceKm").asDouble()).isEqualTo(0.11);
        assertThat(batch.required(idle.getId().toString())).hasSize(7)
                .allSatisfy(day -> assertThat(day.required("distanceKm").asDouble()).isZero());
        mvc.perform(get("/api/pets/{id}/walk-distance/week", temporary.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.generateToken(owner.getEmail())))
                .andExpect(status().isForbidden());
        limited.setCanViewHistory(true);
        assertThat(list(owner, "/walk-distance/week").required(temporary.getId().toString())).hasSize(7);
    }

    private JsonNode list(User user, String suffix) throws Exception {
        em.flush();
        return json.readTree(mvc.perform(get("/api/pets" + suffix)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.generateToken(user.getEmail())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    private User user(User.Role role) {
        User user = User.builder().role(role).name("Viewer").password("unused")
                .email(UUID.randomUUID() + "@example.test").build();
        em.persist(user);
        return user;
    }

    private Pet pet(User owner) {
        Pet pet = Pet.builder().owner(owner).name("Luna").status(Pet.Status.ACTIVE)
                .type("Dog").race("Beagle").imageContentType("image/jpeg").imageData(new byte[100]).build();
        em.persist(pet);
        return pet;
    }

    private TemporaryPetAccess grant(User viewer, Pet pet) {
        Instant now = clock.nowInstant();
        TemporaryPetAccess grant = TemporaryPetAccess.builder().user(viewer).pet(pet)
                .startsAt(now.minusSeconds(120)).acceptedAt(now.minusSeconds(90)).expiresAt(now.plusSeconds(300)).build();
        em.persist(grant);
        return grant;
    }

    private Location fix(Pet pet, LocalDateTime time, String neighborhood) {
        Location fix = Location.builder().pet(pet).timestamp(time).latitude(6.2).longitude(-75.6)
                .batteryPercent(85).batteryVoltage(4.1).neighborhood(neighborhood)
                .city("City").comuna("District").address("Stored address").build();
        em.persist(fix);
        return fix;
    }
}
