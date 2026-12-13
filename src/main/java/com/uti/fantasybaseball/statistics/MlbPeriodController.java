package com.uti.fantasybaseball.statistics;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class MlbPeriodController {
    private final MlbPeriodLeaders statistics;
    private final MlbLivePeriodLeaders live;

    MlbPeriodController(MlbPeriodLeaders statistics, MlbLivePeriodLeaders live) {
        this.statistics = statistics;
        this.live = live;
    }

    @GetMapping("/api/v1/fantasy-periods")
    MlbPeriodLeaders.Schedule periods(@RequestParam @Min(2023) @Max(2100) int season) {
        return statistics.schedule(season);
    }

    @GetMapping("/api/v1/fantasy-period-leaders")
    MlbPeriodLeaders.Response leaders(@RequestParam @Min(2023) @Max(2100) int season,
                                      @RequestParam @Min(1) @Max(60) int period,
                                      @RequestParam(defaultValue = "false") boolean onDemand) {
        return live.read(season, period, onDemand);
    }
}
