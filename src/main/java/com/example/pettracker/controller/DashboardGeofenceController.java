package com.example.pettracker.controller;

import com.example.pettracker.dto.DashboardGeofence;
import com.example.pettracker.service.PetListService;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DashboardGeofenceController {
    private final PetListService lists;

    public DashboardGeofenceController(PetListService lists) {
        this.lists = lists;
    }

    @GetMapping("/api/geofences/dashboard")
    public List<DashboardGeofence> dashboard(Authentication authentication) {
        return lists.dashboardGeofences(authentication);
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> listFailure() {
        return ResponseEntity.internalServerError().contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("error", "Unable to load pet data"));
    }
}
