package com.example.pettracker.controller;

import com.example.pettracker.entity.DogWalkerProfile;
import com.example.pettracker.entity.Location;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.User;
import com.example.pettracker.repository.DogWalkerProfileRepository;
import com.example.pettracker.repository.LocationRepository;
import com.example.pettracker.repository.PetRepository;
import com.example.pettracker.repository.UserRepository;
import com.example.pettracker.security.JwtProvider;
import com.example.pettracker.service.AppTimeService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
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
        mvc.perform(get(path + "/pet").header(HttpHeaders.AUTHORIZATION, walkerToken)).andExpect(status().isForbidden());
        mvc.perform(put(path + "/decision").header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(accept)).andExpect(status().isConflict());
    }

    private User user(User.Role role) {
        return users.save(User.builder().email(UUID.randomUUID() + "@example.test").name(role.name())
                .password("unused-test-password").role(role).build());
    }

    private String token(User user) {
        return "Bearer " + jwt.generateToken(user.getEmail());
    }
}
