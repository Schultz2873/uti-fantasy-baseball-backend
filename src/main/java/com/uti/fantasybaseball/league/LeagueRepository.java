package com.uti.fantasybaseball.league;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface LeagueRepository extends JpaRepository<League, UUID> {
    List<League> findAllByOrderBySlug();
}
