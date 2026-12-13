package com.example.pettracker.service;

import com.example.pettracker.controller.GeofenceController;
import com.example.pettracker.entity.Geofence;
import com.example.pettracker.entity.Location;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.User;
import com.example.pettracker.repository.GeofenceRepository;
import com.example.pettracker.repository.PetRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.GeometryFactory;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GeofenceActivationTest {
    private final GeofenceRepository geofences = mock(GeofenceRepository.class);
    private final PetRepository pets = mock(PetRepository.class);
    private final CurrentUserService users = mock(CurrentUserService.class);
    private final Authentication auth = mock(Authentication.class);
    private final AlertService alerts = mock(AlertService.class);
    private final GeofencingService service = new GeofencingService(geofences, pets, null, null,
            alerts, null, users, new GeometryFactory(), null);
    private final MockMvc http = MockMvcBuilders.standaloneSetup(new GeofenceController(service)).build();
    private final User owner = User.builder().id(1L).role(User.Role.USER).build();
    private final Pet pet = Pet.builder().id(2L).owner(owner).build();
    private final Geofence fence = Geofence.builder().id(3L).pet(pet).type(Geofence.Type.CIRCLE)
            .radiusMeters(100.0).centerLat(5.0).centerLng(-75.0).build();
    private static final String URL = "/api/geofences/2/3/enabled";

    @BeforeEach
    void setup() {
        when(pets.findById(2L)).thenReturn(Optional.of(pet));
        when(users.require(auth)).thenReturn(owner);
        when(geofences.findByIdAndPetId(3L, 2L)).thenReturn(Optional.of(fence));
    }

    @Test
    void settingAnExplicitStateTwiceKeepsTheSameZoneAndGeometry() throws Exception {
        assertThat(fence.isEnabled()).isTrue();
        for (boolean enabled : new boolean[]{false, false, true}) {
            http.perform(put(URL).principal(auth).accept(MediaType.APPLICATION_JSON).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"enabled\":" + enabled + "}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.enabled").value(enabled))
                    .andExpect(jsonPath("$.id").value(3))
                    .andExpect(jsonPath("$.radiusMeters").value(100.0));
            assertThat(fence.isEnabled()).isEqualTo(enabled);
        }
        verify(geofences, never()).delete(any());
    }

    @Test
    void missingStateCannotDisableAZone() throws Exception {
        http.perform(put(URL).principal(auth).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        assertThat(fence.isEnabled()).isTrue();
    }

    @Test
    void refusesToToggleAnotherOwnersZoneOrAZoneFromAnotherPet() throws Exception {
        when(geofences.findByIdAndPetId(3L, 2L)).thenReturn(Optional.empty());
        http.perform(put(URL).principal(auth).contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isNotFound());
        when(users.require(auth)).thenReturn(User.builder().id(6L).role(User.Role.USER).build());
        http.perform(put(URL).principal(auth).contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void noActiveFenceLeavesTheTrackerUnmonitoredUntilReactivated() {
        Location outside = Location.builder().pet(pet).latitude(8.0).longitude(-75.0).build();
        when(geofences.findAllByPetIdAndEnabledTrue(2L)).thenReturn(List.of()).thenReturn(List.of(fence));
        service.checkAndAlert(outside);
        verifyNoInteractions(alerts);
        assertThat(service.isOutside(outside)).isTrue();
    }
}
