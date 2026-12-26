package com.example.pettracker;

import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.User;
import com.example.pettracker.repository.PetRepository;
import com.example.pettracker.repository.UserRepository;
import com.example.pettracker.security.JwtProvider;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PettrackerApplicationTests {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private PetRepository pets;
    @Autowired private JwtProvider jwtProvider;

    @Test
    void contextLoads() {
    }

    @Test
    @Transactional
    void compactGroupAndRosterRespectDistinctOwnerCreatorAndMemberPermissions() throws Exception {
        User owner = createGroupTestUser("Owner");
        User volunteer = createGroupTestUser("Member");
        User admin = createGroupTestUser("Creator");
        admin.setRole(User.Role.ADMIN);
        Pet pet = pets.save(Pet.builder().owner(owner).name("Milo").status(Pet.Status.ACTIVE).build());
        String creator = bearer(admin);
        String member = bearer(volunteer);
        String groups = "/api/search-groups";
        var body = json.createObjectNode().put("petId", pet.getId()).put("groupName", "Private")
                .put("leaderPhone", "private").put("whatsappGroupLink", "https://chat.whatsapp.com/example");
        body.putArray("volunteerUserIds").add(volunteer.getId()).add(volunteer.getId()).add(admin.getId());
        String path = mvc.perform(post(groups).header(HttpHeaders.AUTHORIZATION, creator)
                        .header("Prefer", "return=minimal").contentType(MediaType.APPLICATION_JSON)
                        .content(body.toString()))
                .andExpect(status().isCreated()).andExpect(content().string(""))
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
        mvc.perform(get(groups).param("view", "compact").param("size", "1")
                        .header(HttpHeaders.AUTHORIZATION, member))
                .andExpectAll(status().isOk(), jsonPath("$[0].groupName").value("Private"),
                        jsonPath("$[0].membersCount").value(2), jsonPath("$[0].activeMember").value(true),
                        jsonPath("$[0].canManageMembers").value(false), jsonPath("$[0].canViewRoster").value(false),
                        jsonPath("$[0].volunteers").doesNotHaveJsonPath(), jsonPath("$[0].leaderPhone").doesNotHaveJsonPath(),
                        jsonPath("$[0].whatsappGroupLink").doesNotHaveJsonPath());
        mvc.perform(get(groups).param("view", "compact").header(HttpHeaders.AUTHORIZATION, creator))
                .andExpectAll(status().isOk(), jsonPath("$[0].canClose").value(true),
                        jsonPath("$[0].canManageMembers").value(true), jsonPath("$[0].canViewRoster").value(true),
                        jsonPath("$[0].createdByEmail").doesNotHaveJsonPath());
        String roster = path + "/volunteers";
        mvc.perform(get(roster).param("view", "compact").header(HttpHeaders.AUTHORIZATION, member))
                .andExpect(status().isForbidden());
        mvc.perform(get(roster).param("view", "compact").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpectAll(status().isOk(), jsonPath("$[0].userName").value("Member"),
                        jsonPath("$[0].canRemove").value(true), jsonPath("$[1].canRemove").value(false),
                        jsonPath("$[0].userEmail").doesNotHaveJsonPath(), jsonPath("$[0].userPhone").doesNotHaveJsonPath());
        mvc.perform(get(roster).header(HttpHeaders.AUTHORIZATION, creator))
                .andExpectAll(status().isOk(), jsonPath("$[0].userEmail").value(volunteer.getEmail()));
        mvc.perform(post(path + "/close").header(HttpHeaders.AUTHORIZATION, creator)
                        .header("Prefer", "return=minimal")).andExpect(status().isNoContent());
        mvc.perform(get(path + "/messages").header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk());
        mvc.perform(post(path + "/messages").header(HttpHeaders.AUTHORIZATION, member)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"test\"}"))
                .andExpect(status().isConflict());
        mvc.perform(put(path).header(HttpHeaders.AUTHORIZATION, creator).header("Prefer", "return=minimal")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isNoContent());
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, creator))
                .andExpectAll(status().isOk(), jsonPath("$.status").value("ACTIVE"),
                        jsonPath("$.volunteers.length()").value(2));
    }

    @Test
    @Transactional
    void removedVolunteerCanRequestPrivateReentryAndOnlyCreatorCanApprove() throws Exception {
        User owner = createGroupTestUser("Owner");
        User volunteer = createGroupTestUser("Volunteer");
        Pet pet = pets.save(Pet.builder().owner(owner).name("Milo").status(Pet.Status.LOST).build());
        String ownerToken = bearer(owner);
        String volunteerToken = bearer(volunteer);
        String createBody = json.createObjectNode().put("petId", pet.getId())
                .put("groupName", "Find Milo").put("visibility", "PUBLIC").toString();
        String created = mvc.perform(post("/api/search-groups")
                        .header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long groupId = json.readTree(created).required("id").asLong();
        String groupPath = "/api/search-groups/" + groupId;
        String joinPath = groupPath + "/join";

        mvc.perform(post(joinPath).header(HttpHeaders.AUTHORIZATION, volunteerToken)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.volunteer.active").value(true));
        mvc.perform(delete(groupPath + "/volunteers/{userId}", volunteer.getId())
                        .header(HttpHeaders.AUTHORIZATION, ownerToken))
                .andExpect(status().isNoContent());
        // Public discovery must never grant a revoked volunteer access to the chat.
        mvc.perform(get(groupPath + "/messages/latest").header(HttpHeaders.AUTHORIZATION, volunteerToken))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/search-groups").param("view", "compact")
                        .header(HttpHeaders.AUTHORIZATION, volunteerToken))
                .andExpectAll(status().isOk(), jsonPath("$[0].id").value(groupId),
                        jsonPath("$[0].activeMember").value(false), jsonPath("$[0].revokedMember").value(true));
        mvc.perform(put(groupPath).header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content("{\"visibility\":\"PRIVATE\"}"))
                .andExpect(status().isOk());
        mvc.perform(get(groupPath).header(HttpHeaders.AUTHORIZATION, volunteerToken))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/search-groups").param("view", "compact")
                        .header(HttpHeaders.AUTHORIZATION, volunteerToken))
                .andExpectAll(status().isOk(), jsonPath("$[?(@.id == " + groupId + ")]").isEmpty());
        mvc.perform(get(groupPath + "/messages").header(HttpHeaders.AUTHORIZATION, volunteerToken))
                .andExpect(status().isNotFound());
        mvc.perform(post(groupPath + "/messages").header(HttpHeaders.AUTHORIZATION, volunteerToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"test\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get(groupPath + "/volunteers").param("view", "compact")
                        .header(HttpHeaders.AUTHORIZATION, volunteerToken))
                .andExpect(status().isNotFound());

        String optionsPath = "/api/search-groups/my/rejoin-options";
        mvc.perform(get(optionsPath).header(HttpHeaders.AUTHORIZATION, volunteerToken)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].groupId").value(groupId))
                .andExpect(jsonPath("$[0].pendingRequestId").doesNotExist());
        String pending = mvc.perform(post(joinPath).header(HttpHeaders.AUTHORIZATION, volunteerToken)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.requestAlreadyPending").value(false))
                .andExpect(jsonPath("$.volunteer.petName").doesNotExist())
                .andExpect(jsonPath("$.volunteer.petId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        long requestId = json.readTree(pending).required("rejoinRequestId").asLong();
        mvc.perform(post(joinPath).header(HttpHeaders.AUTHORIZATION, volunteerToken)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.requestAlreadyPending").value(true))
                .andExpect(jsonPath("$.rejoinRequestId").value(requestId));
        mvc.perform(get(optionsPath).header(HttpHeaders.AUTHORIZATION, volunteerToken)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].pendingRequestId").value(requestId));

        String pendingPath = groupPath + "/rejoin-requests";
        mvc.perform(get(pendingPath).param("size", "1").header(HttpHeaders.AUTHORIZATION, ownerToken))
                .andExpectAll(status().isOk(), jsonPath("$[0].id").value(requestId),
                        jsonPath("$[0].status").value("PENDING"), jsonPath("$[0].volunteerName").value("Volunteer"));
        mvc.perform(get(pendingPath).param("page", "1").header(HttpHeaders.AUTHORIZATION, ownerToken))
                .andExpectAll(status().isOk(), jsonPath("$").isEmpty());
        mvc.perform(get(pendingPath).header(HttpHeaders.AUTHORIZATION, volunteerToken))
                .andExpect(status().isNotFound());

        String approvePath = groupPath + "/rejoin-requests/" + requestId + "/approve";
        mvc.perform(post(approvePath).header(HttpHeaders.AUTHORIZATION, volunteerToken)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
        mvc.perform(post(approvePath).header(HttpHeaders.AUTHORIZATION, ownerToken)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
        mvc.perform(get(groupPath).header(HttpHeaders.AUTHORIZATION, volunteerToken)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeMember").value(true));
        mvc.perform(get(optionsPath).header(HttpHeaders.AUTHORIZATION, volunteerToken)
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());

        String messagesPath = groupPath + "/messages";
        for (String body : new String[]{"Checking the park", "Checked the park"}) {
            mvc.perform(post(messagesPath).header(HttpHeaders.AUTHORIZATION, volunteerToken)
                            .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                            .content(json.createObjectNode().put("body", body).toString()))
                    .andExpect(status().isCreated());
        }
        mvc.perform(get(messagesPath + "/latest").param("size", "1")
                        .header(HttpHeaders.AUTHORIZATION, volunteerToken).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.messages[0].body").value("Checked the park"));
        mvc.perform(get(messagesPath + "/latest").param("size", "2")
                        .header(HttpHeaders.AUTHORIZATION, volunteerToken).accept(MediaType.APPLICATION_JSON))
                .andExpectAll(status().isOk(), jsonPath("$.page").value(0),
                        jsonPath("$.messages[0].body").value("Checking the park"),
                        jsonPath("$.messages[1].body").value("Checked the park"));
        mvc.perform(get(messagesPath).param("size", "1")
                        .header(HttpHeaders.AUTHORIZATION, volunteerToken).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].body").value("Checking the park"));
    }

    private User createGroupTestUser(String name) {
        return users.save(User.builder().name(name).email(UUID.randomUUID() + "@example.test")
                .password("unused-test-password").role(User.Role.USER).build());
    }

    private String bearer(User user) {
        return "Bearer " + jwtProvider.generateToken(user.getEmail());
    }
}
