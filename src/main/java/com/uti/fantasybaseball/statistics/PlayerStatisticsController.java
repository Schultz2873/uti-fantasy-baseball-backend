package com.uti.fantasybaseball.statistics;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/player-stats")
class PlayerStatisticsController {
    private final PlayerStatistics statistics;

    PlayerStatisticsController(PlayerStatistics statistics) {
        this.statistics = statistics;
    }

    @GetMapping("/batting")
    PlayerStatistics.StatPage<PlayerStatistics.Batting> batting(
            @RequestParam @Min(2000) @Max(9999) int season,
            @RequestParam(required = false) @Min(1) Long mlbId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        return statistics.batting(season, mlbId, page, size);
    }

    @GetMapping("/pitching")
    PlayerStatistics.StatPage<PlayerStatistics.Pitching> pitching(
            @RequestParam @Min(2000) @Max(9999) int season,
            @RequestParam(required = false) @Min(1) Long mlbId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        return statistics.pitching(season, mlbId, page, size);
    }
}
