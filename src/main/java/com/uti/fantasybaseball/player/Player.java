package com.uti.fantasybaseball.player;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.Getter;

@Entity
@Table(name = "player")
@Getter
public class Player {
    @Id
    private UUID id;

    protected Player() {}

    private String displayName;

    private Long mlbId;
}
