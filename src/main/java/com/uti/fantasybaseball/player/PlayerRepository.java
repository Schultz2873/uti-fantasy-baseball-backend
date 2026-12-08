package com.uti.fantasybaseball.player;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface PlayerRepository extends JpaRepository<Player, UUID> {
    @Query("select p from Player p where lower(p.displayName) like :pattern escape '!' order by lower(p.displayName), p.id")
    Page<Player> search(String pattern, Pageable pageable);
}
