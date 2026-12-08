package com.uti.fantasybaseball.season;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/seasons")
class SeasonController {
    private final SeasonService service;

    @GetMapping
    List<SeasonService.View> list(@RequestParam(required = false) String league, @RequestParam(required = false) @Min(1900) @Max(9999) Integer season) {
        return service.list(league, season);
    }
}
