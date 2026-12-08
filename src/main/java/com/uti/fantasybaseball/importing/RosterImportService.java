package com.uti.fantasybaseball.importing;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class RosterImportService {
    private final JdbcClient jdbc;

    @Transactional
    Summary apply(RosterImportInput input) {
        if (!input.unresolved().isEmpty()) {
            throw new IllegalArgumentException("Unresolved identities: " + String.join("; ", input.unresolved()));
        }

        // Serialize import writes, including player identity across league seasons.
        jdbc.sql("SELECT pg_advisory_xact_lock(1946250811)").query((rs, row) -> true).single();
        var manifest = input.manifest();
        UUID league = id("""
            INSERT INTO league (slug, display_name) VALUES (?, ?)
            ON CONFLICT (slug) DO UPDATE SET display_name = league.display_name RETURNING id
            """, manifest.league(), manifest.leagueName());
        UUID season = id("""
            INSERT INTO season (league_id, year, status, source_system, source_league_id)
            VALUES (?, ?, ?, 'FANTRAX', ?)
            ON CONFLICT (league_id, year) DO UPDATE
            SET source_league_id = coalesce(season.source_league_id, EXCLUDED.source_league_id)
            WHERE season.source_system = 'FANTRAX'
              AND (season.source_league_id IS NULL OR season.source_league_id = EXCLUDED.source_league_id)
            RETURNING id
            """, league, manifest.season(), manifest.seasonStatus(), manifest.fantraxLeagueId());

        var existing = jdbc.sql("""
            SELECT id FROM roster_snapshot
            WHERE season_id = ? AND source_system = 'FANTRAX' AND observed_on = ? AND content_hash = ?
            """).params(season, input.observedOn(), input.contentHash()).query(UUID.class).optional();
        if (existing.isPresent()) {
            return Summary.of("UNCHANGED", input, existing.get());
        }
        UUID snapshot = id("""
            INSERT INTO roster_snapshot (season_id, source_system, observed_on, content_hash, source_reference)
            VALUES (?, 'FANTRAX', ?, ?, ?) RETURNING id
            """, season, input.observedOn(), input.contentHash(), input.sourceReference());

        var importedAssets = new HashSet<UUID>();
        for (var team : input.teams()) {
            UUID seasonTeam = team(league, season, team);
            jdbc.sql("""
                INSERT INTO roster_snapshot_team (snapshot_id, season_id, season_team_id, source_team_name)
                VALUES (?, ?, ?, ?)
                """).params(snapshot, season, seasonTeam, team.name()).update();
            int displayOrder = 0;
            for (var entry : team.entries()) {
                UUID asset = asset(entry);
                if (!importedAssets.add(asset)) {
                    throw new IllegalArgumentException("Duplicate resolved asset: " + entry.name());
                }
                jdbc.sql("""
                    INSERT INTO roster_entry (snapshot_id, season_team_id, asset_id, slot, status, source_name,
                                              mlb_team, position, display_order)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """).params(snapshot, seasonTeam, asset, entry.slot(), entry.status(), entry.name(),
                        entry.mlbTeam(), entry.position(), displayOrder++).update();
            }
        }
        boolean omittedTeam = jdbc.sql("""
            SELECT EXISTS (
                SELECT id FROM season_team t WHERE t.season_id = ?
                AND NOT EXISTS (
                    SELECT 1 FROM roster_snapshot_team coverage
                    WHERE coverage.snapshot_id = ? AND coverage.season_team_id = t.id
                )
            )
            """).params(season, snapshot).query(Boolean.class).single();
        if (omittedTeam) {
            throw new IllegalArgumentException("Incomplete snapshot: an existing season team is missing");
        }
        return Summary.of("IMPORTED", input, snapshot);
    }

    private UUID team(UUID league, UUID season, RosterImportInput.Team team) {
        var mapping = team.mapping();
        UUID franchise = id("""
            INSERT INTO team (league_id, slug) VALUES (?, ?)
            ON CONFLICT (league_id, slug) DO UPDATE SET slug = EXCLUDED.slug RETURNING id
            """, league, mapping.franchise());
        UUID seasonTeam = id("""
            INSERT INTO season_team (season_id, league_id, team_id, display_name, legacy_slug, source_team_id)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (season_id, team_id) DO UPDATE
            SET source_team_id = coalesce(season_team.source_team_id, EXCLUDED.source_team_id)
            WHERE season_team.legacy_slug = EXCLUDED.legacy_slug AND
                (season_team.source_team_id IS NULL OR EXCLUDED.source_team_id IS NULL
                    OR season_team.source_team_id = EXCLUDED.source_team_id)
            RETURNING id
            """, season, league, franchise, team.name(), mapping.legacySlug(), mapping.fantraxTeamId());
        jdbc.sql("""
            INSERT INTO season_team_alias (season_team_id, source_system, alias)
            VALUES (?, 'FANTRAX', ?) ON CONFLICT DO NOTHING
            """).params(seasonTeam, team.name()).update();
        return seasonTeam;
    }

    private UUID asset(RosterImportInput.Entry entry) {
        if (entry.fantraxId() != null) {
            var existing = jdbc.sql("""
                SELECT a.id, a.role, a.player_id, p.mlb_id
                FROM player_asset_identifier i JOIN player_asset a ON a.id = i.asset_id
                JOIN player p ON p.id = a.player_id
                WHERE i.source_system = 'FANTRAX' AND i.external_id = ?
                """).param(entry.fantraxId()).query((rs, row) -> new KnownAsset(
                    rs.getObject("id", UUID.class), rs.getString("role"),
                    rs.getObject("player_id", UUID.class), rs.getObject("mlb_id", Long.class))).optional();
            if (existing.isPresent()) {
                var asset = existing.get();
                if (!asset.role().equals(entry.role()) ||
                    asset.mlbId() != null && entry.mlbId() != null && !asset.mlbId().equals(entry.mlbId())) {
                    throw new IllegalArgumentException("Conflicting Fantrax asset mapping for " + entry.name());
                }
                if (asset.mlbId() == null && entry.mlbId() != null) {
                    boolean alreadyLinked = jdbc.sql("SELECT EXISTS (SELECT 1 FROM player WHERE mlb_id = ?)")
                        .param(entry.mlbId()).query(Boolean.class).single();
                    if (alreadyLinked) {
                        throw new IllegalArgumentException("Fantrax and MLB identities require reconciliation for " + entry.name());
                    }
                    jdbc.sql("UPDATE player SET mlb_id = ? WHERE id = ?").params(entry.mlbId(), asset.playerId()).update();
                }
                return asset.id();
            }
        }

        UUID player = id("""
            INSERT INTO player (display_name, mlb_id) VALUES (?, ?)
            ON CONFLICT (mlb_id) DO UPDATE SET mlb_id = EXCLUDED.mlb_id RETURNING id
            """, entry.playerName(), entry.mlbId());
        UUID asset = id("""
            INSERT INTO player_asset (player_id, role) VALUES (?, ?)
            ON CONFLICT (player_id, role) DO UPDATE SET role = EXCLUDED.role RETURNING id
            """, player, entry.role());
        if (entry.fantraxId() != null) {
            jdbc.sql("""
                INSERT INTO player_asset_identifier (asset_id, source_system, external_id) VALUES (?, 'FANTRAX', ?)
                """).params(asset, entry.fantraxId()).update();
        }
        return asset;
    }

    private UUID id(String sql, Object... params) {
        return jdbc.sql(sql).params(params).query(UUID.class).optional()
            .orElseThrow(() -> new IllegalArgumentException("Conflicting league, season or team mapping"));
    }

    private record KnownAsset(UUID id, String role, UUID playerId, Long mlbId) {}

    record Summary(String status, int season, String observedOn, UUID snapshotId, int teams, int entries,
                   long missingFantraxTeamIds, long missingFantraxPlayerIds, List<String> unresolved) {
        static Summary of(String status, RosterImportInput input, UUID snapshotId) {
            return new Summary(status, input.manifest().season(), input.observedOn().toString(), snapshotId,
                input.teams().size(), input.teams().stream().mapToInt(team -> team.entries().size()).sum(),
                input.teams().stream().filter(team -> team.mapping().fantraxTeamId() == null).count(),
                input.teams().stream().flatMap(team -> team.entries().stream()).filter(entry -> entry.fantraxId() == null).count(),
                input.unresolved());
        }
    }
}
