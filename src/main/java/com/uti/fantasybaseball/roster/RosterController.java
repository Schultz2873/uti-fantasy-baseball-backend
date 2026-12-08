package com.uti.fantasybaseball.roster;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/teams/{teamId}/roster")
class RosterController {
    private final RosterService service;

    @GetMapping
    RosterService.View get(@PathVariable UUID teamId,
            @RequestParam(required = false) @Min(1900) @Max(9999) Integer season,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOf) {
        return service.get(teamId, season, asOf);
    }
}
