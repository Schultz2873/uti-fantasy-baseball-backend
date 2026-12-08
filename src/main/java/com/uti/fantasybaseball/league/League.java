package com.uti.fantasybaseball.league;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.Getter;

@Entity
@Table(name = "league")
@Getter
public class League {
    @Id
    private UUID id;

    protected League() {}

    private String slug;

    private String displayName;
}
