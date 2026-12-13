package com.example.pettracker.controller;

import com.example.pettracker.service.PetWalkService;
import com.example.pettracker.service.PetWalkService.State;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/pets/{petId}/walks")
@RequiredArgsConstructor
public class PetWalkController {
    private final PetWalkService walks;

    @GetMapping("/current")
    public ResponseEntity<State> current(@PathVariable Long petId, Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(walks.current(petId, authentication));
    }

    @GetMapping("/history")
    public ResponseEntity<List<PetWalkService.HistoryEntry>> history(@PathVariable Long petId, Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(walks.history(petId, authentication));
    }

    @GetMapping("/{walkId}/route")
    public ResponseEntity<PetWalkService.Route> route(@PathVariable Long petId, @PathVariable Long walkId,
                                                       Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(walks.route(petId, walkId, authentication));
    }

    @PostMapping("/start")
    public State start(@PathVariable Long petId, Authentication authentication) {
        return walks.start(petId, authentication);
    }

    @PostMapping("/{walkId}/finish")
    public State finish(@PathVariable Long petId, @PathVariable Long walkId, Authentication authentication) {
        return walks.finish(petId, walkId, authentication);
    }
}
