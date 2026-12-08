package com.uti.fantasybaseball.season;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class SeasonService {
    private final SeasonRepository repository;

    List<View> list(String league, Integer season) {
        return repository.list(league, season).stream()
            .map(s -> new View(s.getId(), s.getLeague().getId(), s.getYear(), s.getStatus(),
                s.getSourceSystem(), s.getSourceLeagueId())).toList();
    }

    record View(UUID id, UUID leagueId, int year, String status, String sourceSystem, String sourceLeagueId) {}
}
