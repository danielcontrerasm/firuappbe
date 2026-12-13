package com.example.pettracker.controller;

import com.example.pettracker.entity.DogWalk;
import com.example.pettracker.entity.Location;
import com.example.pettracker.repository.LocationRepository;
import com.example.pettracker.service.AppTimeService;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.TemporaryPetAccess;
import com.example.pettracker.entity.User;
import com.example.pettracker.repository.DogWalkRepository;
import com.example.pettracker.repository.PetRepository;
import com.example.pettracker.repository.TemporaryPetAccessRepository;
import com.example.pettracker.repository.UserRepository;
import com.example.pettracker.security.JwtProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PetWalkIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JwtProvider jwt;
    @Autowired UserRepository users;
    @Autowired PetRepository pets;
    @Autowired TemporaryPetAccessRepository grants;
    @Autowired DogWalkRepository walks;
    @Autowired LocationRepository locations;
    @Autowired AppTimeService clock;

    @Test
    void ownerCanStartRetryAndFinishAndStillSeeTheWalkInHistory() throws Exception {
        User owner = user(User.Role.WALKER);
        Pet pet = pet(owner);
        String path = path(pet);
        String token = token(owner);
        mvc.perform(get(path + "/current").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.walkId").isEmpty());
        long id = start(pet, owner).required("walkId").asLong();
        assertThat(start(pet, owner).required("walkId").asLong()).isEqualTo(id);
        assertThat(walks.findById(id).orElseThrow().getWalkRequest()).isNull();
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(path + "/" + id + "/finish").header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.walkId").isEmpty());
        }
        mvc.perform(get("/api/dog-walks").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].status").value("COMPLETED")).andExpect(jsonPath("$[0].walkerProfileId").isEmpty());
    }

    @Test
    void grantHolderCanWalkOnlyThisPetDuringTheAcceptedWindow() throws Exception {
        User owner = user(User.Role.USER);
        User caregiver = user(User.Role.USER);
        Pet pet = pet(owner);
        String path = path(pet);
        String token = token(caregiver);
        TemporaryPetAccess grant = grants.save(TemporaryPetAccess.builder().pet(pet).user(caregiver)
                .startsAt(Instant.now().minusSeconds(60)).expiresAt(Instant.now().plusSeconds(3600)).build());
        mvc.perform(post(path + "/start").header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isForbidden());
        grant.setAcceptedAt(Instant.now());
        grants.saveAndFlush(grant);
        mvc.perform(post(path(pet(owner)) + "/start").header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isForbidden());
        long id = start(pet, caregiver).required("walkId").asLong();
        mvc.perform(get(path + "/current").header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.walkId").value(id)).andExpect(jsonPath("$.canFinish").value(true));
        mvc.perform(post(path + "/" + id + "/finish").header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk());
        long next = start(pet, caregiver).required("walkId").asLong();
        grant.setActive(false);
        grants.saveAndFlush(grant);
        mvc.perform(get(path + "/current").header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isForbidden());
        mvc.perform(post(path + "/" + next + "/finish").header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isForbidden());
        mvc.perform(post(path + "/" + next + "/finish").header(HttpHeaders.AUTHORIZATION, token(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.walkId").isEmpty());
        assertThat(walks.findById(next).orElseThrow().getStatus()).isEqualTo(DogWalk.Status.COMPLETED);
    }

    @Test
    void caregiverWalkKeepsOnlyThisPetsCollarFixesBetweenStartAndFinish() throws Exception {
        User owner = user(User.Role.USER);
        User caregiver = user(User.Role.USER);
        Pet pet = pet(owner);
        Pet anotherPet = pet(owner);
        Instant began = Instant.now().minusSeconds(900);
        TemporaryPetAccess grant = grants.save(TemporaryPetAccess.builder().pet(pet).user(caregiver)
                .startsAt(began.minusSeconds(30)).acceptedAt(began.minusSeconds(30))
                .expiresAt(Instant.now().plusSeconds(3600)).build());
        long id = start(pet, caregiver).required("walkId").asLong();
        DogWalk session = walks.findById(id).orElseThrow();
        session.setStartedAt(began);
        walks.saveAndFlush(session);
        String detail = path(pet) + "/" + id + "/route";
        fix(pet, began.minusSeconds(20), true);
        fix(pet, began.plusSeconds(15), false);
        fix(anotherPet, began.plusSeconds(20), true);
        fix(pet, Instant.now().plusSeconds(60), true);
        for (int i = 0; i < 725; i++) fix(pet, began.plusSeconds(i + 1L), true);
        locations.flush();

        mvc.perform(get(path(pet) + "/history").header(HttpHeaders.AUTHORIZATION, token(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(detail).header(HttpHeaders.AUTHORIZATION, token(caregiver)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.walkId").value(id)).andExpect(jsonPath("$.canFinish").value(true))
                .andExpect(jsonPath("$.points.length()").value(725));
        mvc.perform(post(path(pet) + "/" + id + "/finish").header(HttpHeaders.AUTHORIZATION, token(caregiver)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.walkId").isEmpty());
        for (User viewer : java.util.List.of(owner, caregiver)) {
            mvc.perform(get(path(pet) + "/history").header(HttpHeaders.AUTHORIZATION, token(viewer)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].walkId").value(id)).andExpect(jsonPath("$[0].petId").value(pet.getId()))
                    .andExpect(jsonPath("$[0].completedAt").isString());
            mvc.perform(get(detail).header(HttpHeaders.AUTHORIZATION, token(viewer)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
                    .andExpect(jsonPath("$.canFinish").value(false)).andExpect(jsonPath("$.points.length()").value(725));
        }
        mvc.perform(get(path(anotherPet) + "/" + id + "/route").header(HttpHeaders.AUTHORIZATION, token(owner)))
                .andExpect(status().isNotFound());
        grant.setActive(false);
        grants.saveAndFlush(grant);
        mvc.perform(get(detail).header(HttpHeaders.AUTHORIZATION, token(caregiver))).andExpect(status().isForbidden());
        mvc.perform(get(path(pet) + "/history").header(HttpHeaders.AUTHORIZATION, token(caregiver))).andExpect(status().isForbidden());
    }

    @Test
    void finishingWithoutLocationOrHistoryPermissionStillSavesTheWalkForTheOwner() throws Exception {
        User owner = user(User.Role.USER);
        User guest = user(User.Role.USER);
        Pet pet = pet(owner);
        Instant now = Instant.now();
        grants.save(TemporaryPetAccess.builder().pet(pet).user(guest).startsAt(now.minusSeconds(30))
                .acceptedAt(now.minusSeconds(20)).expiresAt(now.plusSeconds(300))
                .canViewLocation(false).canViewHistory(false).canViewAlerts(true).build());
        long id = start(pet, guest).required("walkId").asLong();
        String path = path(pet);
        mvc.perform(get(path + "/" + id + "/route").header(HttpHeaders.AUTHORIZATION, token(guest)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canViewRoute").value(false))
                .andExpect(jsonPath("$.canFinish").value(true)).andExpect(jsonPath("$.points.length()").value(0));
        mvc.perform(post(path + "/" + id + "/finish").header(HttpHeaders.AUTHORIZATION, token(guest)))
                .andExpect(status().isOk());
        mvc.perform(get(path + "/history").header(HttpHeaders.AUTHORIZATION, token(guest))).andExpect(status().isForbidden());
        mvc.perform(get(path + "/history").header(HttpHeaders.AUTHORIZATION, token(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].walkId").value(id));
        mvc.perform(get(path + "/" + id + "/route").header(HttpHeaders.AUTHORIZATION, token(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.points.length()").value(0));
    }

    private void fix(Pet pet, Instant at, boolean trackerRecorded) {
        locations.save(Location.builder().pet(pet).timestamp(clock.fromInstant(at))
                .latitude(6.24).longitude(-75.59).trackerRecorded(trackerRecorded).build());
    }

    private JsonNode start(Pet pet, User user) throws Exception {
        return json.readTree(mvc.perform(post(path(pet) + "/start").header(HttpHeaders.AUTHORIZATION, token(user)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canFinish").value(true))
                .andExpect(jsonPath("$.startedAt").isString()).andReturn().getResponse().getContentAsString());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void simultaneousStartsReturnTheSamePersistedWalk() throws Exception {
        User owner = user(User.Role.USER);
        Pet pet = pet(owner);
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            CyclicBarrier ready = new CyclicBarrier(2);
            java.util.concurrent.Callable<Long> attempt = () -> {
                ready.await(5, TimeUnit.SECONDS);
                return start(pet, owner).required("walkId").asLong();
            };
            var first = threads.submit(attempt);
            var second = threads.submit(attempt);
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
            assertThat(walks.findByOwnerIdOrderByStartedAtDesc(owner.getId())).hasSize(1);
        } finally {
            walks.deleteAll(walks.findByOwnerIdOrderByStartedAtDesc(owner.getId()));
            pets.deleteById(pet.getId());
            users.deleteById(owner.getId());
        }
    }

    private User user(User.Role role) {
        return users.save(User.builder().name("Cuenta de paseo").email(UUID.randomUUID() + "@example.test")
                .role(role).password("unused").build());
    }

    private Pet pet(User owner) {
        return pets.save(Pet.builder().name("Rocky").owner(owner).build());
    }

    private String path(Pet pet) { return "/api/pets/" + pet.getId() + "/walks"; }
    private String token(User user) { return "Bearer " + jwt.generateToken(user.getEmail()); }
}
