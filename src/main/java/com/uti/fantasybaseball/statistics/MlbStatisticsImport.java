package com.uti.fantasybaseball.statistics;

import com.uti.fantasybaseball.statistics.MlbSeasonExport.Row;
import com.uti.fantasybaseball.statistics.MlbSeasonExport.Detail;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class MlbStatisticsImport {
    private final JdbcClient jdbc;
    private final JdbcTemplate batch;

    MlbStatisticsImport(JdbcClient jdbc, JdbcTemplate batch) {
        this.jdbc = jdbc;
        this.batch = batch;
    }

    @Transactional
    Result apply(MlbSeasonExport input) {
        // Serialize identity writes with roster imports. All statistics writes stay in this transaction.
        jdbc.sql("SELECT pg_advisory_xact_lock(1946250811)").query((rs, row) -> true).single();
        var observed = input.observedAt().atOffset(ZoneOffset.UTC);
        var latest = jdbc.sql("""
            SELECT id, observed_at, content_hash AS hash, export_version FROM mlb_stat_observation
            WHERE season = ? ORDER BY observed_at DESC LIMIT 1
            """).param(input.season()).query(Existing.class).optional();
        if (latest.isPresent()) {
            var previous = latest.get();
            if (previous.hash().equals(input.hash())) {
                return new Result("UNCHANGED", previous.id(), input.season(), input.batting().size(), input.pitching().size());
            }
            if (previous.exportVersion() == 2 && input.coverage() == null) {
                throw new IllegalArgumentException("Version 1 cannot replace an expanded MLB observation");
            }
            if (!observed.isAfter(previous.observedAt())) throw new IllegalArgumentException("Stale or conflicting MLB observation");
        }
        var observation = jdbc.sql("""
            INSERT INTO mlb_stat_observation (source, game_type, season, observed_at, content_hash,
                batting_count, pitching_count, export_version)
            VALUES ('MLB_STATS_API', 'R', ?, ?, ?, ?, ?, ?) RETURNING id
            """).params(input.season(), observed, input.hash(), input.batting().size(), input.pitching().size(),
                input.coverage() == null ? 1 : 2)
            .query(UUID.class).single();
        Map<Long, UUID> players = new HashMap<>();
        input.names().forEach((mlbId, name) -> players.put(mlbId, jdbc.sql("""
            INSERT INTO player (mlb_id, display_name) VALUES (?, ?)
            ON CONFLICT (mlb_id) DO UPDATE SET mlb_id = EXCLUDED.mlb_id RETURNING id
            """).params(mlbId, name).query(UUID.class).single()));
        batting(observation, players, input.batting());
        pitching(observation, players, input.pitching());
        if (input.coverage() != null) expand(observation, players, input);
        return new Result("IMPORTED", observation, input.season(), input.batting().size(), input.pitching().size());
    }

    private void expand(UUID observation, Map<Long, UUID> players, MlbSeasonExport input) {
        var coverage = input.coverage();
        batch.batchUpdate("""
            INSERT INTO mlb_observation_club (observation_id, mlb_club_id, name, abbreviation)
            VALUES (?, ?, ?, ?)
            """, coverage.clubs().stream()
                .map(club -> new Object[]{observation, club.id(), club.name(), club.abbreviation()}).toList());
        batch.batchUpdate("""
            UPDATE mlb_batting_total
            SET hit_by_pitch = ?, sacrifice_flies = ?, doubles = ?, triples = ?, average_milli = ?,
                source_order = ?, display_club_id = ?, source_name = ?
            WHERE observation_id = ? AND player_id = ?
            """, input.batting().stream().map(row -> expandedFact(observation, players.get(row.mlbId()),
                row.name(), coverage.batting().get(row.mlbId()))).toList());
        batch.batchUpdate("""
            UPDATE mlb_pitching_total
            SET holds = ?, era_centi = ?, whip_milli = ?, average_against_milli = ?,
                source_order = ?, display_club_id = ?, source_name = ?
            WHERE observation_id = ? AND player_id = ?
            """, input.pitching().stream().map(row -> expandedFact(observation, players.get(row.mlbId()),
                row.name(), coverage.pitching().get(row.mlbId()))).toList());
        memberships("mlb_batting_club", observation, players, coverage.batting());
        memberships("mlb_pitching_club", observation, players, coverage.pitching());
    }

    private void memberships(String table, UUID observation, Map<Long, UUID> players, Map<Long, Detail> details) {
        batch.batchUpdate("INSERT INTO " + table + " (observation_id, player_id, mlb_club_id) VALUES (?, ?, ?)",
            details.entrySet().stream().flatMap(entry -> entry.getValue().clubIds().stream()
                .map(club -> new Object[]{observation, players.get(entry.getKey()), club})).toList());
    }

    private Object[] expandedFact(UUID observation, UUID player, String name, Detail detail) {
        var fields = new java.util.ArrayList<Object>(detail.values());
        fields.addAll(List.of(detail.sourceOrder(), detail.displayClubId(), name, observation, player));
        return fields.toArray();
    }

    private void batting(UUID observation, Map<Long, UUID> players, List<Row> rows) {
        batch.batchUpdate("""
            INSERT INTO mlb_batting_total (observation_id, player_id,
                games_played, plate_appearances, at_bats, hits, runs, home_runs, rbi, stolen_bases, caught_stealing, total_bases, strike_outs, base_on_balls)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, rows.stream().map(row -> fact(observation, players.get(row.mlbId()), row)).toList());
    }

    private void pitching(UUID observation, Map<Long, UUID> players, List<Row> rows) {
        batch.batchUpdate("""
            INSERT INTO mlb_pitching_total (observation_id, player_id,
                games_pitched, games_started, at_bats, hits, earned_runs, wins, losses, quality_starts, saves, blown_saves, strike_outs, base_on_balls, outs)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, rows.stream().map(row -> fact(observation, players.get(row.mlbId()), row)).toList());
    }

    private Object[] fact(UUID observation, UUID player, Row row) {
        var fields = new Object[row.values().size() + 2];
        fields[0] = observation;
        fields[1] = player;
        for (int i = 0; i < row.values().size(); i++) fields[i + 2] = row.values().get(i);
        return fields;
    }

    record Existing(UUID id, OffsetDateTime observedAt, String hash, int exportVersion) {}
    record Result(String status, UUID observationId, int season, int battingCount, int pitchingCount) {}
}
