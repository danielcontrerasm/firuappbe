package com.example.pettracker.service;

import com.example.pettracker.entity.DogWalk;
import com.example.pettracker.entity.DogWalkerProfile;
import com.example.pettracker.entity.Location;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.User;
import com.example.pettracker.entity.WalkRequest;
import com.example.pettracker.repository.DogWalkRepository;
import com.example.pettracker.repository.LocationRepository;
import com.example.pettracker.repository.WalkRequestRepository;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class WalkPetAccessServiceTest {
    private static final Instant START = Instant.parse("2026-02-02T14:00:00Z");
    private Instant now = START;
    private final AppTimeService clock = new AppTimeService("America/Bogota") {
        @Override
        public Instant nowInstant() {
            return now;
        }
    };
    private final CurrentUserService users = mock(CurrentUserService.class);
    private final WalkRequestRepository requests = mock(WalkRequestRepository.class);
    private final DogWalkRepository walks = mock(DogWalkRepository.class);
    private final LocationRepository locations = mock(LocationRepository.class);
    private final Authentication auth = mock(Authentication.class);
    private final WalkPetAccessService service = new WalkPetAccessService(users, requests, walks, locations, clock);
    private final User owner = User.builder().id(1L).role(User.Role.USER).build();
    private final User walker = User.builder().id(2L).role(User.Role.WALKER).build();
    private final DogWalkerProfile profile = DogWalkerProfile.builder().id(3L).user(walker).build();
    private final Pet pet = Pet.builder().id(4L).name("Nube").race("Criollo").weight(9.5).age(3).owner(owner).build();
    private final WalkRequest request = WalkRequest.builder().id(5L).owner(owner).walkerProfile(profile)
            .pet(pet).ownerConfirmedAt(START.minusSeconds(3600)).durationMinutes(30)
            .status(WalkRequest.Status.IN_PROGRESS).build();
    private final DogWalk walk = DogWalk.builder().id(6L).walkRequest(request).pet(pet).owner(owner)
            .walkerProfile(profile).startedAt(START).status(DogWalk.Status.IN_PROGRESS).build();

    @BeforeEach
    void setUp() {
        request.setRequestedStart(clock.fromInstant(START));
        when(requests.findById(request.getId())).thenReturn(Optional.of(request));
        when(walks.findByWalkRequestId(request.getId())).thenReturn(Optional.of(walk));
        when(users.require(auth)).thenReturn(walker);
    }

    @Test
    void returnsPetAndLatestCollarFixInsideConfirmedWindow() {
        Instant confirmed = START.plusSeconds(75);
        now = START.plusSeconds(120);
        request.setOwnerConfirmedAt(confirmed);
        Location fix = Location.builder().latitude(4.65).longitude(-74.05).timestamp(clock.fromInstant(confirmed)).build();
        when(locations.findFirstByPetIdAndTrackerRecordedTrueAndTimestampBetweenOrderByTimestampDescIdDesc(
                pet.getId(), clock.fromInstant(confirmed), clock.fromInstant(now))).thenReturn(Optional.of(fix));

        assertThat(read()).isEqualTo(new WalkPetAccessService.WalkPet(pet.getId(), "Nube", "Criollo", 3, 9.5,
                new WalkPetAccessService.CollarLocation(4.65, -74.05, confirmed), START.plusSeconds(1800)));
    }

    @ParameterizedTest
    @ValueSource(ints = { -1, 1800, 1801 })
    void deniesOutsideSchedule(int seconds) {
        now = START.plusSeconds(seconds);
        assertDenied();
    }

    @Test
    void earlyWalkUsesScheduledStartAndActualEnd() {
        walk.setStartedAt(START.minusSeconds(600));
        now = START.minusSeconds(1);
        assertDenied();
        now = START;
        assertThat(read().expiresAt()).isEqualTo(START.plusSeconds(1200));
        now = START.plusSeconds(1200);
        assertThat(assertThrows(ResponseStatusException.class, this::read).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void lateWalkUsesActualStartAndScheduledEnd() {
        walk.setStartedAt(START.plusSeconds(600));
        assertDenied();
        now = walk.getStartedAt();
        assertThat(read().expiresAt()).isEqualTo(START.plusSeconds(1800));
        verify(locations).findFirstByPetIdAndTrackerRecordedTrueAndTimestampBetweenOrderByTimestampDescIdDesc(
                pet.getId(), clock.fromInstant(walk.getStartedAt()), clock.fromInstant(walk.getStartedAt()));
    }

    @Test
    void legacyWalkWithoutTimeOrDurationUsesActualStartAndOneHour() {
        request.setRequestedStart(null);
        request.setDurationMinutes(null);
        WalkPetAccessService.WalkPet response = read();
        assertThat(response.lastLocation()).isNull();
        assertThat(response.expiresAt()).isEqualTo(START.plusSeconds(3600));
    }

    @ParameterizedTest
    @EnumSource(value = WalkRequest.Status.class, mode = EnumSource.Mode.EXCLUDE, names = "IN_PROGRESS")
    void activeDogWalkAloneDoesNotGrantAccess(WalkRequest.Status status) {
        request.setStatus(status);
        assertDenied();
    }

    @Test
    void deniesConfirmedReservationBeforeWalkerStarts() {
        request.setStatus(WalkRequest.Status.ACCEPTED);
        when(walks.findByWalkRequestId(request.getId())).thenReturn(Optional.empty());
        assertDenied();
    }

    @ParameterizedTest
    @EnumSource(value = DogWalk.Status.class, names = {"CANCELLED", "COMPLETED"})
    void deniesEndedWalkEvenIfRequestStillInProgress(DogWalk.Status status) {
        walk.setStatus(status);
        assertDenied();
    }

    @Test
    void rejectsUnconfirmedAndFutureConfirmation() {
        request.setOwnerConfirmedAt(null);
        assertDenied();
        request.setOwnerConfirmedAt(START.plusSeconds(1));
        assertDenied();
    }

    @Test
    void deniesOtherWalkerAndOwner() {
        when(users.require(auth)).thenReturn(User.builder().id(10L).role(User.Role.WALKER).build());
        assertDenied();
        when(users.require(auth)).thenReturn(owner);
        assertDenied();
    }

    @Test
    void deniesWhenPetTransferredOrAbsent() {
        pet.setOwner(User.builder().id(11L).build());
        assertDenied();
        request.setPet(null);
        assertDenied();
    }

    @Test
    void deniesWhenActualWalkIsForAnotherPetOrWalker() {
        walk.setPet(Pet.builder().id(20L).owner(owner).build());
        assertDenied();
        walk.setPet(pet);
        walk.setWalkerProfile(DogWalkerProfile.builder().id(21L).build());
        assertDenied();
    }

    @ParameterizedTest
    @ValueSource(ints = { -1, 2 })
    void omitsCollarFixOutsideConfirmedTime(int seconds) {
        Instant confirmed = START.plusSeconds(60);
        now = confirmed.plusSeconds(1);
        request.setOwnerConfirmedAt(confirmed);
        Location fix = Location.builder().timestamp(clock.fromInstant(confirmed.plusSeconds(seconds))).build();
        when(locations.findFirstByPetIdAndTrackerRecordedTrueAndTimestampBetweenOrderByTimestampDescIdDesc(
                pet.getId(), clock.fromInstant(confirmed), clock.fromInstant(now))).thenReturn(Optional.of(fix));
        assertThat(read().lastLocation()).isNull();
    }

    private WalkPetAccessService.WalkPet read() {
        return service.getForAssignedWalker(request.getId(), auth);
    }

    private void assertDenied() {
        assertThat(assertThrows(ResponseStatusException.class, this::read).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        verifyNoInteractions(locations);
    }
}
