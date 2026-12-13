package com.example.pettracker.controller;

import com.example.pettracker.service.WalkPetAccessService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WalkPetAccessController {
    private final WalkPetAccessService walkPetAccessService;

    public WalkPetAccessController(WalkPetAccessService walkPetAccessService) {
        this.walkPetAccessService = walkPetAccessService;
    }

    @GetMapping("/api/walk-requests/{id}/pet")
    public ResponseEntity<WalkPetAccessService.WalkPet> getPet(@PathVariable Long id, Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(walkPetAccessService.getForAssignedWalker(id, authentication));
    }
}
