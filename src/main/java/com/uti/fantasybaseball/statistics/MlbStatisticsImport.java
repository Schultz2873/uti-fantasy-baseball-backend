package com.uti.fantasybaseball.statistics;

import com.uti.fantasybaseball.statistics.MlbSeasonExport.Row;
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
            SELECT id, observed_at, content_hash AS hash FROM mlb_stat_observation
            WHERE season = ? ORDER BY observed_at DESC LIMIT 1
            """).param(input.season()).query(Existing.class).optional();
        if (latest.isPresent()) {
            var previous = latest.get();
            if (previous.hash().equals(input.hash())) {
                return new Result("UNCHANGED", previous.id(), input.season(), input.batting().size(), input.pitching().size());
            }
            if (!observed.isAfter(previous.observedAt())) throw new IllegalArgumentException("Stale or conflicting MLB observation");
        }
        var observation = jdbc.sql("""
            INSERT INTO mlb_stat_observation (source, game_type, season, observed_at, content_hash, batting_count, pitching_count)
            VALUES ('MLB_STATS_API', 'R', ?, ?, ?, ?, ?) RETURNING id
            """).params(input.season(), observed, input.hash(), input.batting().size(), input.pitching().size())
            .query(UUID.class).single();
        Map<Long, UUID> players = new HashMap<>();
        input.names().forEach((mlbId, name) -> players.put(mlbId, jdbc.sql("""
            INSERT INTO player (mlb_id, display_name) VALUES (?, ?)
            ON CONFLICT (mlb_id) DO UPDATE SET mlb_id = EXCLUDED.mlb_id RETURNING id
            """).params(mlbId, name).query(UUID.class).single()));
        batting(observation, players, input.batting());
        pitching(observation, players, input.pitching());
        return new Result("IMPORTED", observation, input.season(), input.batting().size(), input.pitching().size());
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

    record Existing(UUID id, OffsetDateTime observedAt, String hash) {}
    record Result(String status, UUID observationId, int season, int battingCount, int pitchingCount) {}
}
