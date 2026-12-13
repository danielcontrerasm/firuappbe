package com.example.pettracker.service;

import com.example.pettracker.entity.DogWalk;
import com.example.pettracker.entity.Pet;
import com.example.pettracker.entity.User;
import com.example.pettracker.repository.DogWalkRepository;
import com.example.pettracker.repository.LocationRepository;
import com.example.pettracker.repository.PetRepository;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class PetWalkService {
    public record State(Long walkId, Instant startedAt, boolean canFinish, boolean directWalk) {}
    public record HistoryEntry(Long walkId, Long petId, Instant startedAt, Instant completedAt, DogWalk.Status status) {}
    public record RoutePoint(double latitude, double longitude, Instant timestamp) {}
    public record Route(Long walkId, Long petId, Instant startedAt, Instant completedAt, DogWalk.Status status,
                        boolean canFinish, boolean canViewRoute, List<RoutePoint> points) {}

    private final PetRepository pets;
    private final DogWalkRepository walks;
    private final TemporaryPetAccessService temporaryAccess;
    private final CurrentUserService users;
    private final AppTimeService clock;
    private final PetAccessService petAccess;
    private final LocationRepository locations;

    @Transactional(readOnly = true)
    public State current(Long petId, Authentication authentication) {
        User user = users.require(authentication);
        Pet pet = requireAccess(pets.findById(petId), user);
        return state(activeWalk(pet), user);
    }

    @Transactional
    public State start(Long petId, Authentication authentication) {
        User user = users.require(authentication);
        Pet pet = requireAccess(pets.findForWalkUpdate(petId), user);
        Optional<DogWalk> active = activeWalk(pet);
        if (active.isPresent()) return state(active, user);
        DogWalk created = walks.save(DogWalk.builder().pet(pet).owner(pet.getOwner()).startedBy(user)
                .startedAt(clock.nowInstant()).status(DogWalk.Status.IN_PROGRESS).build());
        return new State(created.getId(), created.getStartedAt(), true, true);
    }

    @Transactional
    public State finish(Long petId, Long walkId, Authentication authentication) {
        User user = users.require(authentication);
        Pet pet = requireAccess(pets.findForWalkUpdate(petId), user);
        DogWalk walk = walks.findByIdAndPetId(walkId, petId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Paseo no encontrado"));
        if (!canFinish(walk, user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No puedes finalizar este paseo");
        }
        if (walk.getStatus() == DogWalk.Status.IN_PROGRESS) {
            walk.setStatus(DogWalk.Status.COMPLETED);
            walk.setCompletedAt(clock.nowInstant());
        }
        return state(activeWalk(pet), user);
    }

    @Transactional(readOnly = true)
    public List<HistoryEntry> history(Long petId, Authentication authentication) {
        User user = users.require(authentication);
        Pet pet = pets.findById(petId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Mascota no encontrada"));
        requireHistoryAccess(user, pet);
        Instant since = user.getRole() == User.Role.ADMIN ? null :
                clock.now().minusDays(PlanPolicy.historyDays(user)).atZone(clock.zoneId()).toInstant();
        return walks.findDirectHistory(petId, DogWalk.Status.COMPLETED, since).stream()
                .map(walk -> new HistoryEntry(walk.getId(), petId, walk.getStartedAt(), walk.getCompletedAt(), walk.getStatus()))
                .toList();
    }

    @Transactional(readOnly = true)
    public Route route(Long petId, Long walkId, Authentication authentication) {
        User user = users.require(authentication);
        Pet pet = pets.findById(petId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Mascota no encontrada"));
        if (!petAccess.canAccess(user, pet)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No tienes acceso a esta mascota");
        }
        Instant now = clock.nowInstant();
        DogWalk walk = walks.findByIdAndPetId(walkId, petId)
                .filter(w -> w.getStartedBy() != null && w.getStartedAt() != null
                        && (w.getStatus() == DogWalk.Status.IN_PROGRESS ||
                            (w.getStatus() == DogWalk.Status.COMPLETED && w.getCompletedAt() != null)))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Paseo no encontrado"));
        boolean live = walk.getStatus() == DogWalk.Status.IN_PROGRESS;
        Instant from = walk.getStartedAt();
        Instant end = live ? now : walk.getCompletedAt();
        boolean canView = true;
        if (live) {
            // History permission allows the full session. A location-only guest sees fixes
            // from the currently accepted, active invitation window.
            if (petAccess.canViewHistory(user, pet)) {
                canView = petAccess.canViewLocation(user, pet);
            } else {
                Optional<Instant> grantStart = temporaryAccess.currentLocationAccessStart(user, pet);
                canView = grantStart.isPresent();
                if (canView && grantStart.get().isAfter(from)) from = grantStart.get();
            }
        } else {
            requireHistoryAccess(user, pet);
            PlanPolicy.requireHistoryWindow(user, clock.fromInstant(from), clock.fromInstant(now));
        }
        List<RoutePoint> points = canView && !end.isBefore(from) ? routePoints(petId, from, end) : List.of();
        return new Route(walkId, petId, walk.getStartedAt(), walk.getCompletedAt(), walk.getStatus(),
                live && canFinish(walk, user) && hasWalkAccess(pet, user), canView, points);
    }

    private List<RoutePoint> routePoints(Long petId, Instant from, Instant to) {
        List<RoutePoint> points = new ArrayList<>();
        var zoneRules = clock.zoneId().getRules();
        for (var fix : locations.findWalkFixes(petId, clock.fromInstant(from), clock.fromInstant(to))) {
            // Offset-free collar rows in a daylight-saving overlap cannot be placed inside a walk reliably.
            List<ZoneOffset> offsets = zoneRules.getValidOffsets(fix.getTimestamp());
            if (offsets.size() != 1) continue;
            Instant at = fix.getTimestamp().toInstant(offsets.getFirst());
            if (!at.isBefore(from) && !at.isAfter(to)) {
                points.add(new RoutePoint(fix.getLatitude(), fix.getLongitude(), at));
            }
        }
        return points;
    }

    private void requireHistoryAccess(User user, Pet pet) {
        if (!petAccess.canViewHistory(user, pet)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "No tienes permiso para ver el historial de esta mascota");
        }
    }

    private Pet requireAccess(Optional<Pet> candidate, User user) {
        Pet pet = candidate.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Mascota no encontrada"));
        if (!hasWalkAccess(pet, user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Se necesita ser el dueño o tener acceso temporal vigente");
        }
        return pet;
    }

    private boolean hasWalkAccess(Pet pet, User user) {
        return pet.getOwner() != null &&
                (user.getId().equals(pet.getOwner().getId()) || temporaryAccess.canAccess(user, pet));
    }

    private Optional<DogWalk> activeWalk(Pet pet) {
        return walks.findFirstByPetIdAndStatusOrderByIdDesc(pet.getId(), DogWalk.Status.IN_PROGRESS);
    }

    private boolean canFinish(DogWalk walk, User user) {
        return walk.getStartedBy() != null && (user.getId().equals(walk.getStartedBy().getId())
                || user.getId().equals(walk.getPet().getOwner().getId()));
    }

    private State state(Optional<DogWalk> active, User user) {
        return active.map(walk -> new State(walk.getId(), walk.getStartedAt(), canFinish(walk, user), walk.getStartedBy() != null))
                .orElse(new State(null, null, false, false));
    }
}
