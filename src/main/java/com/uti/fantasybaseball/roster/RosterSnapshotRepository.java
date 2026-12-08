package com.uti.fantasybaseball.roster;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface RosterSnapshotRepository extends JpaRepository<RosterSnapshot, UUID> {
    Optional<RosterSnapshot> findFirstBySeasonIdOrderByObservedOnDescImportedAtDescIdDesc(UUID seasonId);
    Optional<RosterSnapshot> findFirstBySeasonIdAndObservedOnLessThanEqualOrderByObservedOnDescImportedAtDescIdDesc(UUID seasonId, LocalDate asOf);
}
