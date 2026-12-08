package com.uti.fantasybaseball.roster;

import com.uti.fantasybaseball.season.Season;
import java.time.LocalDate;
import java.time.Instant;
import jakarta.persistence.*;
import java.util.UUID;
import lombok.Getter;

@Entity
@Table(name = "roster_snapshot")
@Getter
public class RosterSnapshot {
    @Id
    private UUID id;

    protected RosterSnapshot() {}

    @ManyToOne(fetch = FetchType.LAZY)
    private Season season;

    private String sourceSystem;

    private LocalDate observedOn;

    private Instant importedAt;

    private String contentHash;

    private String sourceReference;
}
