package com.uti.fantasybaseball.player;

import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/players")
class PlayerController {
    private final PlayerService service;

    @GetMapping
    PlayerService.Result list(@RequestParam(defaultValue = "") @Size(max = 120) String query,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return service.list(query, page, size);
    }
}
