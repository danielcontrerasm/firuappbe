package com.example.pettracker.service;

import com.example.pettracker.dto.PetWalkDistanceDayDto;
import com.example.pettracker.repository.DogWalkPositionRepository;
import com.example.pettracker.repository.DogWalkPositionRepository.WalkPoint;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PetWalkDistanceService {

    private static final double EARTH_RADIUS_KM = 6371.0088;

    private final DogWalkPositionRepository dogWalkPositionRepository;
    private final AppTimeService appTimeService;

    public PetWalkDistanceService(
            DogWalkPositionRepository dogWalkPositionRepository,
            AppTimeService appTimeService) {
        this.dogWalkPositionRepository = dogWalkPositionRepository;
        this.appTimeService = appTimeService;
    }

    @Transactional(readOnly = true)
    public List<PetWalkDistanceDayDto> getWeeklyDistance(Long petId, LocalDate weekStart) {
        return getWeeklyDistances(List.of(petId), weekStart).get(petId);
    }

    /** Callers supply only the pets authorized for this week's distance report. */
    @Transactional(readOnly = true)
    public Map<Long, List<PetWalkDistanceDayDto>> getWeeklyDistances(List<Long> petIds, LocalDate weekStart) {
        if (petIds.isEmpty()) {
            return Map.of();
        }
        ZoneId zoneId = appTimeService.zoneId();
        LocalDate start = weekStart == null
                ? LocalDate.ofInstant(appTimeService.nowInstant(), zoneId)
                        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                : weekStart;
        Instant from = start.atStartOfDay(zoneId).toInstant();
        Instant to = start.plusWeeks(1).atStartOfDay(zoneId).toInstant();
        Map<Long, double[]> totals = new LinkedHashMap<>();
        petIds.forEach(id -> totals.put(id, new double[7]));

        try (Stream<WalkPoint> points = dogWalkPositionRepository.streamWalkPoints(petIds, from, to)) {
            Iterator<WalkPoint> iterator = points.iterator();
            WalkPoint previous = null;
            while (iterator.hasNext()) {
                WalkPoint current = iterator.next();
                if (previous != null && previous.walkId().equals(current.walkId())) {
                    LocalDate date = LocalDate.ofInstant(current.recordedAt(), zoneId);
                    int day = (int) ChronoUnit.DAYS.between(start, date);
                    totals.get(current.petId())[day] += distanceKm(
                            previous.latitude(), previous.longitude(), current.latitude(), current.longitude());
                }
                previous = current;
            }
        }

        Map<Long, List<PetWalkDistanceDayDto>> result = new LinkedHashMap<>();
        totals.forEach((petId, distances) -> {
            List<PetWalkDistanceDayDto> week = new ArrayList<>(7);
            for (int day = 0; day < distances.length; day++) {
                LocalDate date = start.plusDays(day);
                week.add(new PetWalkDistanceDayDto(petId, date, date.getDayOfWeek().name(), round(distances[day])));
            }
            result.put(petId, week);
        });
        return result;
    }

    private double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double latDistance = Math.toRadians(lat2 - lat1);
        double lonDistance = Math.toRadians(lon2 - lon1);
        double a = Math.sin(latDistance / 2) * Math.sin(latDistance / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(lonDistance / 2) * Math.sin(lonDistance / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }

    private double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
