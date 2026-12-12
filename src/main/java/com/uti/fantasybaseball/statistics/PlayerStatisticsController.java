package com.uti.fantasybaseball.statistics;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Year;
import java.time.ZoneOffset;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/player-stats")
class PlayerStatisticsController {
    private final PlayerStatistics statistics;
    private final boolean publicPlayerStats;

    PlayerStatisticsController(PlayerStatistics statistics,
            @Value("${uti.http.public-player-stats:false}") boolean publicPlayerStats) {
        this.statistics = statistics;
        this.publicPlayerStats = publicPlayerStats;
    }

    @GetMapping("/batting")
    PlayerStatistics.StatPage<PlayerStatistics.Batting> batting(
            @RequestParam @Min(2000) @Max(9999) int season,
            @RequestParam(required = false) @Min(1) Long mlbId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        validateFilters(season, mlbId);
        return statistics.batting(season, mlbId, page, size);
    }

    @GetMapping("/pitching")
    PlayerStatistics.StatPage<PlayerStatistics.Pitching> pitching(
            @RequestParam @Min(2000) @Max(9999) int season,
            @RequestParam(required = false) @Min(1) Long mlbId,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        validateFilters(season, mlbId);
        return statistics.pitching(season, mlbId, page, size);
    }

    private void validateFilters(int season, Long mlbId) {
        if (publicPlayerStats && mlbId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MLB ID is required");
        }
        if (season > Year.now(ZoneOffset.UTC).getValue()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid MLB season");
        }
    }
}
