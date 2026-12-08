package com.uti.fantasybaseball.roster;

import com.uti.fantasybaseball.team.SeasonTeam;
import com.uti.fantasybaseball.player.PlayerAsset;
import jakarta.persistence.*;
import java.util.UUID;
import lombok.Getter;

@Entity
@Table(name = "roster_entry")
@Getter
public class RosterEntry {
    @Id
    private UUID id;

    protected RosterEntry() {}

    @ManyToOne(fetch = FetchType.LAZY)
    private RosterSnapshot snapshot;

    @ManyToOne(fetch = FetchType.LAZY)
    private SeasonTeam seasonTeam;

    @ManyToOne(fetch = FetchType.LAZY)
    private PlayerAsset asset;

    private String slot;

    private String status;

    private String sourceName;

    private String mlbTeam;

    private String position;

    private int displayOrder;
}
