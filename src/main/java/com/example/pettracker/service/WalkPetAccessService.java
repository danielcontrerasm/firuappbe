package com.example.pettracker.service;

import com.example.pettracker.entity.DogWalk;
import com.example.pettracker.entity.Location;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.User;
import com.example.pettracker.entity.WalkRequest;
import com.example.pettracker.repository.DogWalkRepository;
import com.example.pettracker.repository.LocationRepository;
import com.example.pettracker.repository.WalkRequestRepository;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class WalkPetAccessService {
    public record CollarLocation(double latitude, double longitude, Instant timestamp) {}

    public record WalkPet(Long id, String name, String race, Integer age, Double weight,
                          CollarLocation lastLocation, Instant expiresAt) {}

    private final CurrentUserService currentUserService;
    private final WalkRequestRepository walkRequests;
    private final DogWalkRepository dogWalks;
    private final LocationRepository locations;
    private final AppTimeService clock;

    public WalkPetAccessService(CurrentUserService currentUserService, WalkRequestRepository walkRequests,
                                DogWalkRepository dogWalks, LocationRepository locations, AppTimeService clock) {
        this.currentUserService = currentUserService;
        this.walkRequests = walkRequests;
        this.dogWalks = dogWalks;
        this.locations = locations;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public WalkPet getForAssignedWalker(Long requestId, Authentication authentication) {
        User current = currentUserService.require(authentication);
        WalkRequest request = walkRequests.findById(requestId).orElseThrow(this::accessDenied);
        Pet pet = request.getPet();
        if (current.getRole() != User.Role.WALKER
                || request.getWalkerProfile() == null || request.getWalkerProfile().getUser() == null
                || !request.getWalkerProfile().getUser().getId().equals(current.getId())
                || pet == null || pet.getOwner() == null || request.getOwner() == null
                || !request.getOwner().getId().equals(pet.getOwner().getId())
                || request.getOwnerConfirmedAt() == null || request.getStatus() != WalkRequest.Status.IN_PROGRESS) {
            throw accessDenied();
        }

        DogWalk walk = dogWalks.findByWalkRequestId(requestId).orElseThrow(this::accessDenied);
        if (walk.getStatus() != DogWalk.Status.IN_PROGRESS || walk.getStartedAt() == null
                || walk.getCompletedAt() != null
                || walk.getPet() == null || !pet.getId().equals(walk.getPet().getId())
                || walk.getWalkerProfile() == null || !request.getWalkerProfile().getId().equals(walk.getWalkerProfile().getId())
                || walk.getOwner() == null || !request.getOwner().getId().equals(walk.getOwner().getId())) {
            throw accessDenied();
        }
        Instant started = walk.getStartedAt();
        Instant scheduled = request.getRequestedStart() == null
                ? started : request.getRequestedStart().atZone(clock.zoneId()).toInstant();
        // Access is the intersection of the scheduled, actual and confirmed intervals.
        Instant start = scheduled.isAfter(started) ? scheduled : started;
        Instant earliestStart = scheduled.isBefore(started) ? scheduled : started;
        Instant expiresAt = earliestStart.plus(request.effectiveDurationMinutes(), ChronoUnit.MINUTES);
        Instant visibleFrom = request.getOwnerConfirmedAt().isAfter(start) ? request.getOwnerConfirmedAt() : start;
        Instant now = clock.nowInstant();
        if (now.isBefore(visibleFrom) || !now.isBefore(expiresAt)) {
            throw accessDenied();
        }

        CollarLocation lastLocation = locations.findFirstByPetIdAndTrackerRecordedTrueAndTimestampBetweenOrderByTimestampDescIdDesc(
                        pet.getId(), clock.fromInstant(visibleFrom), clock.fromInstant(now))
                .map(location -> inWindow(location, visibleFrom, now))
                .orElse(null);
        return new WalkPet(pet.getId(), pet.getName(), pet.getRace(), pet.getAge(), pet.getWeight(),
                lastLocation, expiresAt);
    }

    private CollarLocation inWindow(Location location, Instant from, Instant to) {
        // Collar times are stored without an offset. Skip ambiguous local times during a clock change.
        List<ZoneOffset> offsets = clock.zoneId().getRules().getValidOffsets(location.getTimestamp());
        if (offsets.size() != 1) return null;
        Instant recorded = location.getTimestamp().toInstant(offsets.getFirst());
        if (recorded.isBefore(from) || recorded.isAfter(to)) return null;
        return new CollarLocation(location.getLatitude(), location.getLongitude(), recorded);
    }

    private ResponseStatusException accessDenied() {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "El acceso a la mascota no está disponible para este paseo");
    }
}
