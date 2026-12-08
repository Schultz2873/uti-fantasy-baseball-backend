package com.uti.fantasybaseball.season;

import com.uti.fantasybaseball.league.League;
import jakarta.persistence.*;
import java.util.UUID;
import lombok.Getter;

@Entity
@Table(name = "season")
@Getter
public class Season {
    @Id
    private UUID id;

    protected Season() {}

    @ManyToOne(fetch = FetchType.LAZY)
    private League league;

    private int year;

    private String status;

    private String sourceSystem;

    private String sourceLeagueId;
}
