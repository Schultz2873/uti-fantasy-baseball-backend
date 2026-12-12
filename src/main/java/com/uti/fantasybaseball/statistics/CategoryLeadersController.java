package com.uti.fantasybaseball.statistics;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Year;
import java.time.ZoneOffset;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class CategoryLeadersController {
    private final CategoryLeaders leaders;

    CategoryLeadersController(CategoryLeaders leaders) {
        this.leaders = leaders;
    }

    @GetMapping("/api/v1/category-leaders")
    CategoryLeaders.Response leaders(@RequestParam @Min(2023) @Max(9999) int season) {
        if (season > Year.now(ZoneOffset.UTC).getValue()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid MLB season");
        }
        return leaders.read(season);
    }
}
