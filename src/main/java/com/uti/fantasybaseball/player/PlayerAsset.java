package com.uti.fantasybaseball.player;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.Getter;

@Entity
@Table(name = "player_asset")
@Getter
public class PlayerAsset {
    @Id
    private UUID id;

    protected PlayerAsset() {}

    @ManyToOne(fetch = FetchType.LAZY)
    private Player player;

    private String role;
}
