package com.example.pettracker.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** Active map geometry. The dashboard already has the pet's name. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DashboardGeofence(long id, long petId, String type, Double centerLat, Double centerLng,
                                Double radiusMeters, List<List<Double>> coordinates) {}
