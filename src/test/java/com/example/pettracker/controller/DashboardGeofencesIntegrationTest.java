package com.example.pettracker.controller;

import com.example.pettracker.entity.Geofence;
import com.example.pettracker.entity.Location;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.PetAccess;
import com.example.pettracker.entity.TemporaryPetAccess;
import com.example.pettracker.entity.User;
import com.example.pettracker.security.JwtProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "gps.listener.port=0")
@AutoConfigureMockMvc
@Transactional
class DashboardGeofencesIntegrationTest {
    private static final String URL = "/api/geofences/dashboard";

    @Autowired MockMvc mvc;
    @Autowired JwtProvider jwt;
    @Autowired ObjectMapper json;
    @Autowired EntityManager em;
    @Autowired GeometryFactory geometry;

    @Test
    void returnsOnlyActiveShapesInPetThenFenceOrderWithoutDuplicatingGpsMatches() throws Exception {
        User owner = user(User.Role.USER);
        Pet first = pet(owner);
        Pet second = pet(owner);
        fix(second);
        fix(second);
        Geofence last = circle(second);
        Geofence circle = circle(first);
        circle(first).setEnabled(false);
        Geofence polygon = Geofence.builder().pet(first).type(Geofence.Type.POLYGON)
                .polygon(geometry.createPolygon(new Coordinate[]{
                        new Coordinate(-75.6, 6.2), new Coordinate(-75.5, 6.2),
                        new Coordinate(-75.6, 6.3), new Coordinate(-75.6, 6.2)
                })).build();
        em.persist(polygon);

        JsonNode zones = dashboard(owner);
        assertThat(zones).extracting(z -> z.required("id").asLong())
                .containsExactly(circle.getId(), polygon.getId(), last.getId());
        JsonNode disk = zones.get(0);
        assertThat(disk.fieldNames()).toIterable().containsExactlyInAnyOrder(
                "id", "petId", "type", "centerLat", "centerLng", "radiusMeters");
        assertThat(disk.required("petId").asLong()).isEqualTo(first.getId());
        assertThat(disk.required("type").asText()).isEqualTo("CIRCLE");
        assertThat(disk.required("centerLat").asDouble()).isEqualTo(6.2);
        assertThat(disk.required("centerLng").asDouble()).isEqualTo(-75.6);
        assertThat(disk.required("radiusMeters").asDouble()).isEqualTo(125);
        JsonNode shape = zones.get(1);
        assertThat(shape.fieldNames()).toIterable().containsExactlyInAnyOrder("id", "petId", "type", "coordinates");
        assertThat(shape.required("type").asText()).isEqualTo("POLYGON");
        assertThat(shape.required("coordinates")).isEqualTo(
                json.readTree("[[-75.6,6.2],[-75.5,6.2],[-75.6,6.3],[-75.6,6.2]]"));
    }

    @Test
    void requiresPermanentSharingAndAFixEvenWithAnAcceptedTemporaryGrant() throws Exception {
        mvc.perform(get(URL)).andExpect(status().is4xxClientError());
        User guest = user(User.Role.USER);
        Pet shared = pet(user(User.Role.USER));
        circle(shared);
        Instant now = Instant.now();
        em.persist(TemporaryPetAccess.builder().pet(shared).user(guest).startsAt(now.minusSeconds(60))
                .acceptedAt(now.minusSeconds(30)).expiresAt(now.plusSeconds(600)).canViewLocation(true).build());
        PetAccess access = PetAccess.builder().pet(shared).user(guest).build();
        em.persist(access);
        assertThat(dashboard(guest)).isEmpty();
        fix(shared);
        assertThat(dashboard(guest)).extracting(z -> z.required("petId").asLong()).containsExactly(shared.getId());
        em.remove(access);
        assertThat(dashboard(guest)).isEmpty();
    }

    @Test
    void appliesThePageLimitBeforeFilteringAndIncludesGpsPetsBeyondThePage() throws Exception {
        User viewer = user(User.Role.USER);
        User other = user(User.Role.USER);
        em.persist(PetAccess.builder().pet(pet(other)).user(viewer).build());
        for (int i = 0; i < 48; i++) pet(viewer);
        Pet fiftieth = pet(viewer);
        circle(fiftieth);
        circle(pet(viewer));
        Pet extra = pet(other);
        em.persist(PetAccess.builder().pet(extra).user(viewer).build());
        fix(extra);
        circle(extra);
        assertThat(dashboard(viewer)).extracting(z -> z.required("petId").asLong())
                .containsExactly(fiftieth.getId(), extra.getId());
    }

    @Test
    void limitsGlobalAdminAccessToTheFirstPageAndHonorsRoleRevocation() throws Exception {
        User admin = user(User.Role.ADMIN);
        User owner = user(User.Role.USER);
        for (int i = 0; i < 50; i++) pet(owner);
        Long firstId = em.createQuery("select min(p.id) from Pet p", Long.class).getSingleResult();
        Geofence visible = circle(em.getReference(Pet.class, firstId));
        Pet hidden = pet(owner);
        fix(hidden);
        Geofence beyondPage = circle(hidden);
        assertThat(dashboard(admin)).extracting(z -> z.required("id").asLong())
                .contains(visible.getId()).doesNotContain(beyondPage.getId());
        admin.setRole(User.Role.USER);
        assertThat(dashboard(admin)).isEmpty();
    }

    private JsonNode dashboard(User viewer) throws Exception {
        em.flush();
        return json.readTree(mvc.perform(get(URL)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.generateToken(viewer.getEmail())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }

    private User user(User.Role role) {
        User user = User.builder().name("Viewer").password("unused").role(role)
                .email(UUID.randomUUID() + "@example.test").build();
        em.persist(user);
        return user;
    }

    private Pet pet(User owner) {
        Pet pet = Pet.builder().name("Luna").owner(owner).status(Pet.Status.ACTIVE).type("Dog").build();
        em.persist(pet);
        return pet;
    }

    private void fix(Pet pet) {
        em.persist(Location.builder().pet(pet).latitude(6.2).longitude(-75.6).build());
    }

    private Geofence circle(Pet pet) {
        Geofence zone = Geofence.builder().pet(pet).type(Geofence.Type.CIRCLE)
                .centerLat(6.2).centerLng(-75.6).radiusMeters(125.0).build();
        em.persist(zone);
        return zone;
    }
}
