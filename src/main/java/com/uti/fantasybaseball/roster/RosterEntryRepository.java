package com.uti.fantasybaseball.roster;

import org.springframework.data.jpa.repository.EntityGraph;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface RosterEntryRepository extends JpaRepository<RosterEntry, UUID> {
    @EntityGraph(attributePaths = {"asset", "asset.player"})
    List<RosterEntry> findBySnapshotIdAndSeasonTeamIdOrderByDisplayOrder(UUID snapshotId, UUID seasonTeamId);
}
