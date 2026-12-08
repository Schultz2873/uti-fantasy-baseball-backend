package com.uti.fantasybaseball.season;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface SeasonRepository extends JpaRepository<Season, UUID> {
    @EntityGraph(attributePaths = "league")
    @Query("select s from Season s where (:league is null or s.league.slug = :league) and (:year is null or s.year = :year) order by s.league.slug, s.year desc")
    List<Season> list(String league, Integer year);
}
