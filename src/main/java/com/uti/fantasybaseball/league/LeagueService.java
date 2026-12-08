package com.uti.fantasybaseball.league;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class LeagueService {
    private final LeagueRepository repository;

    List<View> list() {
        return repository.findAllByOrderBySlug().stream()
            .map(league -> new View(league.getId(), league.getSlug(), league.getDisplayName())).toList();
    }

    record View(UUID id, String slug, String displayName) {}
}
