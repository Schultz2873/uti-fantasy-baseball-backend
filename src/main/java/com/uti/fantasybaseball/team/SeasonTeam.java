package com.uti.fantasybaseball.team;

import com.uti.fantasybaseball.season.Season;
import jakarta.persistence.*;
import java.util.UUID;
import lombok.Getter;

@Entity
@Table(name = "season_team")
@Getter
public class SeasonTeam {
    @Id
    private UUID id;

    protected SeasonTeam() {}

    @ManyToOne(fetch = FetchType.LAZY)
    private Season season;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "team_id")
    private Franchise franchise;

    private String displayName;

    private String legacySlug;

    private String sourceTeamId;
}
