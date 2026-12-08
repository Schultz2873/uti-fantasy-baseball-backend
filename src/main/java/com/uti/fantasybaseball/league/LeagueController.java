package com.uti.fantasybaseball.league;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/leagues")
class LeagueController {
    private final LeagueService service;

    @GetMapping
    List<LeagueService.View> list() {
        return service.list();
    }
}
