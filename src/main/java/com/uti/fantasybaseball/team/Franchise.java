package com.uti.fantasybaseball.team;

import com.uti.fantasybaseball.league.League;
import jakarta.persistence.*;
import java.util.UUID;
import lombok.Getter;

@Entity
@Table(name = "team")
@Getter
public class Franchise {
    @Id
    private UUID id;

    protected Franchise() {}

    @ManyToOne(fetch = FetchType.LAZY)
    private League league;

    private String slug;
}
