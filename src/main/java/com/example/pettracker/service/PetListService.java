package com.example.pettracker.service;

import com.example.pettracker.dto.DashboardGeofence;
import com.example.pettracker.dto.DashboardPet;
import com.example.pettracker.dto.DashboardPoint;
import com.example.pettracker.dto.DirectoryPet;
import com.example.pettracker.dto.LocationDTO;
import com.example.pettracker.dto.MapPoint;
import com.example.pettracker.dto.PetCard;
import com.example.pettracker.dto.PetDto;
import com.example.pettracker.dto.PetWalkDistanceDayDto;
import com.example.pettracker.repository.PetListRepository;
import com.example.pettracker.repository.PetListRepository.Details;
import com.example.pettracker.repository.PetListRepository.LocationRow;
import com.example.pettracker.repository.PetListRepository.Page;
import com.example.pettracker.repository.PetListRepository.PetRow;
import com.example.pettracker.repository.PetListRepository.View;
import com.example.pettracker.service.NeighborhoodLookupService.Address;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class PetListService {
    public static final int DEFAULT_PAGE_SIZE = 50;
    private static final int MAX_PAGE_SIZE = 100;
    private static final long LOOKUP_BUDGET_NANOS = Duration.ofSeconds(1).toNanos();
    private final CurrentUserService currentUser;
    private final PetListRepository repository;
    private final AppTimeService clock;
    private final NeighborhoodLookupService neighborhoods;
    private final PetWalkDistanceService distances;

    public PetListService(CurrentUserService currentUser, PetListRepository repository, AppTimeService clock,
                          NeighborhoodLookupService neighborhoods, PetWalkDistanceService distances) {
        this.currentUser = currentUser;
        this.repository = repository;
        this.clock = clock;
        this.neighborhoods = neighborhoods;
        this.distances = distances;
    }

    // Each query runs in one snapshot. Release JDBC resources before any remote lookup.
    public List<PetDto> pets(Authentication authentication, int page, int size) {
        long start = System.nanoTime();
        return repository.pets(pageFor(authentication, page, size), View.FULL).stream().map(row -> {
            Details details = row.details();
            Address address = address(row.latitude(), row.longitude(), row.address(), start);
            return new PetDto(row.id(), row.name(), row.type(), row.race(), details.age(), details.weight(),
                    row.status(), label(row.status()), details.imei(), details.terminalId(), details.createdAt(),
                    details.ownerId(), details.ownerName(), details.ownerEmail(), imageUrl(row),
                    address.city(), address.district(), address.neighborhood());
        }).toList();
    }

    public List<PetCard> cards(Authentication authentication, int page, int size) {
        long start = System.nanoTime();
        return repository.pets(pageFor(authentication, page, size), View.CARD).stream().map(row -> new PetCard(
                row.id(), row.name(), row.type(), row.race(), row.status(), label(row.status()),
                address(row.latitude(), row.longitude(), row.address(), start).neighborhood())).toList();
    }

    public List<DashboardPet> dashboard(Authentication authentication, int page, int size) {
        long start = System.nanoTime();
        Page request = pageFor(authentication, page, size);
        return repository.pets(request, View.DASHBOARD).stream().map(row -> {
            Details details = row.details();
            Address address = address(row.latitude(), row.longitude(), row.address(), start);
            return new DashboardPet(row.id(), row.name(), row.type(), row.race(), row.status(),
                    details.age(), details.weight(), details.ownerName(), canManage(request, details),
                    address.city(), address.neighborhood(), imageUrl(row));
        }).toList();
    }

    public List<DirectoryPet> directory(Authentication authentication, int page, int size) {
        Page request = pageFor(authentication, page, size);
        return repository.pets(request, View.DIRECTORY).stream().map(row -> {
            Details details = row.details();
            return new DirectoryPet(row.id(), row.name(), row.type(), row.race(), row.status(),
                    details.age(), details.weight(), details.ownerName(), canManage(request, details),
                    details.createdAt(), imageUrl(row));
        }).toList();
    }

    private static boolean canManage(Page request, Details details) {
        return request.admin() || Objects.equals(request.userId(), details.ownerId());
    }

    private static String imageUrl(PetRow row) {
        return row.details().hasImage() ? "/api/pets/" + row.id() + "/image" : null;
    }

    @Transactional(readOnly = true)
    public Map<Long, List<PetWalkDistanceDayDto>> weeklyDistances(Authentication authentication, int page, int size) {
        List<Long> ids = repository.historyIds(pageFor(authentication, page, size));
        return distances.getWeeklyDistances(ids, null);
    }

    private Page pageFor(Authentication authentication, int page, int size) {
        long userId = currentUser.require(authentication).getId();
        // JwtAuthFilter reloads the authorities on each request. The profile cache may outlive a role change.
        boolean admin = authentication.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        int limit = Math.clamp(size, 1, MAX_PAGE_SIZE);
        long offset = (long) Math.max(0, page) * limit;
        OffsetDateTime now = clock.nowInstant().atZone(clock.zoneId()).toOffsetDateTime();
        return new Page(userId, admin, now, limit, offset);
    }

    public List<MapPoint> points(Authentication authentication) {
        return repository.points(currentUser.require(authentication).getId());
    }

    public List<LocationDTO> locations(Authentication authentication) {
        return locations(authentication, (point, address) -> new LocationDTO(point.id(), point.petId(),
                point.latitude(), point.longitude(), point.batteryPercent(), point.batteryVoltage(),
                point.petName(), point.timestamp(), address.city(), address.displayName(), address.neighborhood(),
                address.district(), address.resolved(), address.source()));
    }

    public List<DashboardPoint> dashboardPoints(Authentication authentication) {
        return locations(authentication, (point, address) -> new DashboardPoint(point.id(), point.petId(),
                point.latitude(), point.longitude(), point.batteryPercent(), point.batteryVoltage(),
                point.petName(), point.timestamp(), address.displayName(), address.city(), address.neighborhood()));
    }

    public List<DashboardGeofence> dashboardGeofences(Authentication authentication) {
        return repository.dashboardGeofences(pageFor(authentication, 0, DEFAULT_PAGE_SIZE));
    }

    private <T> List<T> locations(Authentication authentication, BiFunction<MapPoint, Address, T> mapper) {
        long start = System.nanoTime();
        List<LocationRow> rows = repository.locations(currentUser.require(authentication).getId());
        return rows.stream().map(row -> {
            MapPoint point = row.point();
            Address address = address(point.latitude(), point.longitude(), row.address(), start);
            return mapper.apply(point, address);
        }).toList();
    }

    private Address address(Double latitude, Double longitude, Address stored, long start) {
        if (latitude == null || longitude == null || stored.resolved() != null
                || StringUtils.hasText(stored.city()) || StringUtils.hasText(stored.displayName())
                || StringUtils.hasText(stored.neighborhood()) || StringUtils.hasText(stored.district())
                || StringUtils.hasText(stored.source())) {
            return stored;
        }
        // After the budget, only use cache hits. A later refresh can retry missing addresses.
        if (System.nanoTime() - start >= LOOKUP_BUDGET_NANOS) {
            return neighborhoods.cached(latitude, longitude).orElse(stored);
        }
        return neighborhoods.lookup(latitude, longitude);
    }

    private static String label(String status) {
        if (status == null) return null;
        return "LOST".equals(status) ? "Lost" : "Live";
    }
}
