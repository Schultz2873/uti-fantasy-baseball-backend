package com.uti.fantasybaseball.team;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class TeamService {
    private final SeasonTeamRepository repository;

    List<View> list(int season, String league) {
        return repository.list(season, league).stream()
            .map(t -> new View(t.getId(), t.getFranchise().getId(), t.getSeason().getId(),
                t.getSeason().getYear(), t.getDisplayName(), t.getLegacySlug(), t.getSourceTeamId())).toList();
    }

    record View(UUID id, UUID franchiseId, UUID seasonId, int season, String displayName, String legacySlug, String fantraxTeamId) {}
}
