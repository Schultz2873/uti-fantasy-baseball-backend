package com.uti.fantasybaseball.team;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/teams")
class TeamController {
    private final TeamService service;

    @GetMapping
    List<TeamService.View> list(@RequestParam @Min(1900) @Max(9999) int season, @RequestParam(required = false) String league) {
        return service.list(season, league);
    }
}
