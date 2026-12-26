package com.example.pettracker.controller;

import com.example.pettracker.entity.DogWalk;
import com.example.pettracker.entity.DogWalkerProfile;
import com.example.pettracker.entity.Location;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.User;
import com.example.pettracker.entity.WalkRequest;
import com.example.pettracker.repository.DogWalkRepository;
import com.example.pettracker.repository.DogWalkerProfileRepository;
import com.example.pettracker.repository.LocationRepository;
import com.example.pettracker.repository.PetRepository;
import com.example.pettracker.repository.UserRepository;
import com.example.pettracker.repository.WalkRequestRepository;
import com.example.pettracker.security.JwtProvider;
import com.example.pettracker.service.AppTimeService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WalkConfirmationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired PetRepository pets;
    @Autowired DogWalkerProfileRepository profiles;
    @Autowired DogWalkRepository walks;
    @Autowired WalkRequestRepository bookings;
    @Autowired LocationRepository locations;
    @Autowired JwtProvider jwt;
    @Autowired AppTimeService time;

    @ParameterizedTest
    @ValueSource(strings = {"COMPLETED", "CANCELLED"})
    @Transactional
    void confirmedWalkerCanReadOnlyDuringTheWalk(String finalStatus) throws Exception {
        User owner = user(User.Role.USER);
        User walker = user(User.Role.WALKER);
        String ownerToken = token(owner);
        String walkerToken = token(walker);
        String otherToken = token(user(User.Role.WALKER));
        Pet pet = pets.save(Pet.builder().name("Luna").owner(owner).build());
        DogWalkerProfile profile = profiles.save(DogWalkerProfile.builder().user(walker).active(true)
                .approvalStatus(DogWalkerProfile.ApprovalStatus.APPROVED).build());
        String booking = json.createObjectNode().put("walkerProfileId", profile.getId())
                .put("petId", pet.getId()).toString();
        JsonNode created = json.readTree(mvc.perform(post("/api/walk-requests")
                        .header(HttpHeaders.AUTHORIZATION, ownerToken).contentType(MediaType.APPLICATION_JSON).content(booking))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String path = "/api/walk-requests/" + created.required("id").asLong();
        assertThat(created.required("durationMinutes").asInt()).isEqualTo(60);
        String accept = "{\"status\":\"ACCEPTED\"}";
        mvc.perform(put(path + "/quote").header(HttpHeaders.AUTHORIZATION, walkerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(accept)).andExpect(status().isBadRequest());
        mvc.perform(post(path + "/start").header(HttpHeaders.AUTHORIZATION, walkerToken)).andExpect(status().isConflict());
        mvc.perform(put(path + "/decision").header(HttpHeaders.AUTHORIZATION, walkerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(accept)).andExpect(status().isForbidden());
        JsonNode decision = json.readTree(mvc.perform(put(path + "/decision").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(accept))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        mvc.perform(put(path + "/decision").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(accept))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerConfirmedAt").value(decision.required("ownerConfirmedAt").asText()));
        mvc.perform(get(path + "/pet").header(HttpHeaders.AUTHORIZATION, walkerToken)).andExpect(status().isForbidden());

        JsonNode started = json.readTree(mvc.perform(post(path + "/start").header(HttpHeaders.AUTHORIZATION, walkerToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String walkPath = "/api/dog-walks/" + started.required("id").asLong();
        locations.save(Location.builder().pet(pet).timestamp(time.now().minusDays(1)).latitude(4).longitude(-74)
                .trackerRecorded(true).build());
        locations.save(Location.builder().pet(pet).timestamp(time.now()).latitude(5).longitude(-75)
                .trackerRecorded(false).build());
        mvc.perform(get(path + "/pet").header(HttpHeaders.AUTHORIZATION, walkerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lastLocation").doesNotExist());
        locations.save(Location.builder().pet(pet).timestamp(time.now()).latitude(4.7).longitude(-74.0)
                .trackerRecorded(true).build());
        mvc.perform(get(path + "/pet").header(HttpHeaders.AUTHORIZATION, walkerToken))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.name").value("Luna")).andExpect(jsonPath("$.lastLocation.latitude").value(4.7));
        mvc.perform(get(path + "/pet").header(HttpHeaders.AUTHORIZATION, otherToken)).andExpect(status().isForbidden());

        mvc.perform(post(walkPath + "/pause").header(HttpHeaders.AUTHORIZATION, walkerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAUSED"));
        if (finalStatus.equals("CANCELLED")) {
            mvc.perform(put(path + "/decision").header(HttpHeaders.AUTHORIZATION, ownerToken)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"CANCELLED\"}"))
                    .andExpect(status().isOk());
        } else {
            mvc.perform(post(walkPath + "/complete").header(HttpHeaders.AUTHORIZATION, walkerToken))
                    .andExpect(status().isOk());
        }
        mvc.perform(get(walkPath).header(HttpHeaders.AUTHORIZATION, walkerToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value(finalStatus));
        mvc.perform(post(walkPath + "/resume").header(HttpHeaders.AUTHORIZATION, walkerToken))
                .andExpect(status().isConflict());
        mvc.perform(post(walkPath + "/stops").header(HttpHeaders.AUTHORIZATION, walkerToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Late\"}"))
                .andExpect(status().isConflict());
        mvc.perform(get(path + "/pet").header(HttpHeaders.AUTHORIZATION, walkerToken)).andExpect(status().isForbidden());
        mvc.perform(put(path + "/decision").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(accept)).andExpect(status().isConflict());
    }

    @Test
    @Transactional
    void pausePreservesBookingAndStopsWithoutAddingGpsFixes() throws Exception {
        User owner = user(User.Role.USER);
        User walker = user(User.Role.WALKER);
        DogWalk walk = activeWalk(owner, walker);
        String path = "/api/dog-walks/" + walk.getId();
        String position = "{\"latitude\":4.7,\"longitude\":-74}";
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(path + "/pause").header(HttpHeaders.AUTHORIZATION, token(walker)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PAUSED"));
        }
        mvc.perform(get("/api/dog-walks").header(HttpHeaders.AUTHORIZATION, token(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("PAUSED"));
        mvc.perform(post("/api/pets/{id}/walks/start", walk.getPet().getId()).header(HttpHeaders.AUTHORIZATION, token(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.walkId").value(walk.getId()));
        mvc.perform(post(path + "/positions").header(HttpHeaders.AUTHORIZATION, token(walker))
                        .contentType(MediaType.APPLICATION_JSON).content(position))
                .andExpect(status().isConflict());
        mvc.perform(post(path + "/stops").header(HttpHeaders.AUTHORIZATION, token(walker))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\" Agua \"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.recordedAt").isString());
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, token(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.stops[0].note").value("Agua"))
                .andExpect(jsonPath("$.lastPosition").isEmpty());
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(path + "/resume").header(HttpHeaders.AUTHORIZATION, token(walker)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("IN_PROGRESS"));
        }
        mvc.perform(post(path + "/positions").header(HttpHeaders.AUTHORIZATION, token(walker))
                        .contentType(MediaType.APPLICATION_JSON).content(position))
                .andExpect(status().isCreated());
    }

    @Test
    @Transactional
    void onlyAssignedWalkerCanManageStopsAndPausesAndCoordinatesMustBeValidPairs() throws Exception {
        User owner = user(User.Role.USER);
        User walker = user(User.Role.WALKER);
        String path = "/api/dog-walks/" + activeWalk(owner, walker).getId();
        for (User unauthorized : new User[]{owner, user(User.Role.WALKER)}) {
            for (String action : new String[]{"/pause", "/resume", "/stops"}) {
                mvc.perform(post(path + action).header(HttpHeaders.AUTHORIZATION, token(unauthorized))
                                .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Agua\"}"))
                        .andExpect(status().isForbidden());
            }
        }
        for (String body : new String[]{
                "{\"note\":\" \"}", "{\"note\":\"Agua\",\"latitude\":4}",
                "{\"note\":\"Agua\",\"latitude\":91,\"longitude\":0}",
                "{\"note\":\"Agua\",\"clientRequestId\":\"" + "x".repeat(65) + "\"}"}) {
            mvc.perform(post(path + "/stops").header(HttpHeaders.AUTHORIZATION, token(walker))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, token(owner)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.stops").isEmpty());
    }

    @Test
    void concurrentStopRetriesKeepOneRecordAndRejectConflictingPayloads() throws Exception {
        User owner = user(User.Role.USER);
        User walker = user(User.Role.WALKER);
        DogWalk walk = activeWalk(owner, walker);
        String path = "/api/dog-walks/" + walk.getId();
        String body = """
                {"clientRequestId":"same-key","note":"Agua","latitude":4.7,"longitude":-74}
                """;
        try (var threads = Executors.newFixedThreadPool(2)) {
            CyclicBarrier ready = new CyclicBarrier(2);
            Callable<Long> retry = () -> {
                ready.await(5, TimeUnit.SECONDS);
                var result = mvc.perform(post(path + "/stops").header(HttpHeaders.AUTHORIZATION, token(walker))
                                .contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isCreated()).andReturn();
                return json.readTree(result.getResponse().getContentAsString()).required("id").asLong();
            };
            var first = threads.submit(retry);
            var second = threads.submit(retry);
            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo(second.get(10, TimeUnit.SECONDS));
            mvc.perform(post(path + "/stops").header(HttpHeaders.AUTHORIZATION, token(walker))
                            .contentType(MediaType.APPLICATION_JSON).content(body.replace("Agua", "Otra")))
                    .andExpect(status().isConflict());
            mvc.perform(post(path + "/complete").header(HttpHeaders.AUTHORIZATION, token(walker)))
                    .andExpect(status().isOk());
            mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, token(owner)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.stops.length()").value(1))
                    .andExpect(jsonPath("$.stops[0].note").value("Agua"))
                    .andExpect(jsonPath("$.stops[0].latitude").value(4.7));
        } finally {
            walks.deleteById(walk.getId());
            bookings.deleteById(walk.getWalkRequest().getId());
            profiles.deleteById(walk.getWalkerProfile().getId());
            pets.deleteById(walk.getPet().getId());
            users.deleteById(walker.getId());
            users.deleteById(owner.getId());
        }
    }

    private DogWalk activeWalk(User owner, User walker) {
        Pet pet = pets.save(Pet.builder().name("Luna").owner(owner).build());
        DogWalkerProfile profile = profiles.save(DogWalkerProfile.builder().user(walker).active(true)
                .approvalStatus(DogWalkerProfile.ApprovalStatus.APPROVED).build());
        WalkRequest request = bookings.save(WalkRequest.builder().walkerProfile(profile).owner(owner).pet(pet)
                .ownerConfirmedAt(Instant.now()).status(WalkRequest.Status.IN_PROGRESS).build());
        return walks.save(DogWalk.builder().walkRequest(request).owner(owner).walkerProfile(profile).pet(pet)
                .startedAt(Instant.now()).status(DogWalk.Status.IN_PROGRESS).build());
    }

    private User user(User.Role role) {
        return users.save(User.builder().email(UUID.randomUUID() + "@example.test").name(role.name())
                .password("unused-test-password").role(role).build());
    }

    private String token(User user) {
        return "Bearer " + jwt.generateToken(user.getEmail());
    }
}
