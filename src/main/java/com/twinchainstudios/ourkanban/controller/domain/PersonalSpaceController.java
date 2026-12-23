package com.twinchainstudios.ourkanban.controller.domain;

import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalDetailsResponse;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalLayout;
import com.twinchainstudios.ourkanban.dto.domain.personal.PersonalSpaceResponse;
import com.twinchainstudios.ourkanban.service.domain.PersonalSpaceService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * The user's tasks and events across all of their projects. Changes to them go through the
 * same WebSocket messages as on each project's own board.
 */
@RestController
@RequestMapping("/personal-space")
public class PersonalSpaceController {

    private final PersonalSpaceService personalSpaceService;

    public PersonalSpaceController(PersonalSpaceService personalSpaceService) {
        this.personalSpaceService = personalSpaceService;
    }

    @GetMapping
    public ResponseEntity<PersonalSpaceResponse> getSpace(Authentication authentication) {
        return ResponseEntity.ok(personalSpaceService.getSpace(authentication.getName()));
    }

    @GetMapping("/details")
    public ResponseEntity<PersonalDetailsResponse> getDetails(Authentication authentication) {
        return ResponseEntity.ok(personalSpaceService.getDetails(authentication.getName()));
    }

    @PostMapping("/layout")
    public ResponseEntity<Void> saveLayout(@Valid @RequestBody PersonalLayout layout, Authentication authentication) {
        personalSpaceService.saveLayout(layout, authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/layout")
    public ResponseEntity<Void> resetLayout(Authentication authentication) {
        personalSpaceService.resetLayout(authentication.getName());
        return ResponseEntity.noContent().build();
    }
}
