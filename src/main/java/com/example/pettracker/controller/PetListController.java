package com.example.pettracker.controller;

import com.example.pettracker.dto.DashboardPet;
import com.example.pettracker.dto.DashboardPoint;
import com.example.pettracker.dto.DirectoryPet;
import com.example.pettracker.dto.LocationDTO;
import com.example.pettracker.dto.MapPoint;
import com.example.pettracker.dto.PetCard;
import com.example.pettracker.dto.PetDto;
import com.example.pettracker.dto.PetWalkDistanceDayDto;
import com.example.pettracker.service.PetListService;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/pets")
public class PetListController {
    private static final String DEFAULT_SIZE = "" + PetListService.DEFAULT_PAGE_SIZE;
    private final PetListService lists;

    public PetListController(PetListService lists) {
        this.lists = lists;
    }

    @GetMapping(params = "!view")
    public List<PetDto> pets(Authentication authentication,
                             @RequestParam(defaultValue = "0") int page,
                             @RequestParam(defaultValue = DEFAULT_SIZE) int size) {
        return lists.pets(authentication, page, size);
    }

    @GetMapping(params = "view=compact")
    public List<PetCard> cards(Authentication authentication,
                               @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = DEFAULT_SIZE) int size) {
        return lists.cards(authentication, page, size);
    }

    @GetMapping(params = {"view=compact", "context=dashboard"})
    public List<DashboardPet> dashboard(Authentication authentication,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = DEFAULT_SIZE) int size) {
        return lists.dashboard(authentication, page, size);
    }

    @GetMapping(params = {"view=compact", "context=directory"})
    public List<DirectoryPet> directory(Authentication authentication,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = DEFAULT_SIZE) int size) {
        return lists.directory(authentication, page, size);
    }

    @GetMapping(value = "/locations", params = "!view")
    public List<LocationDTO> locations(Authentication authentication) {
        return lists.locations(authentication);
    }

    @GetMapping(value = "/locations", params = "view=compact")
    public List<MapPoint> points(Authentication authentication) {
        return lists.points(authentication);
    }

    @GetMapping(value = "/locations", params = {"view=compact", "context=dashboard"})
    public List<DashboardPoint> dashboardPoints(Authentication authentication) {
        return lists.dashboardPoints(authentication);
    }

    @GetMapping("/walk-distance/week")
    public Map<Long, List<PetWalkDistanceDayDto>> weeklyDistances(
            Authentication authentication, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = DEFAULT_SIZE) int size) {
        return lists.weeklyDistances(authentication, page, size);
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, String>> listFailure() {
        return ResponseEntity.internalServerError().contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("error", "Unable to load pet data"));
    }
}
