package com.uti.fantasybaseball.team;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SeasonTeamRepository extends JpaRepository<SeasonTeam, UUID> {
    @EntityGraph(attributePaths = {"season", "franchise"})
    @Query("select t from SeasonTeam t where t.season.year = :season and (:league is null or t.season.league.slug = :league) order by t.displayName, t.id")
    List<SeasonTeam> list(int season, String league);
}
