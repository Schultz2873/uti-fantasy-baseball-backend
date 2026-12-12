package com.uti.fantasybaseball.statistics;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.DataClassRowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class PlayerStatistics {
    private final JdbcClient jdbc;

    PlayerStatistics(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public StatPage<Batting> batting(int season, Long mlbId, int page, int size) {
        return read("mlb_batting_total", Batting.class, season, mlbId, page, size);
    }

    public StatPage<Pitching> pitching(int season, Long mlbId, int page, int size) {
        return read("mlb_pitching_total", Pitching.class, season, mlbId, page, size);
    }

    private <T> StatPage<T> read(String table, Class<T> type, int season, Long mlbId, int page, int size) {
        var observation = jdbc.sql("""
            SELECT id, source, game_type, season, observed_at, imported_at
            FROM mlb_stat_observation WHERE season = ? ORDER BY observed_at DESC LIMIT 1
            """).param(season).query(Observation.class).optional().orElse(null);
        if (observation == null) return new StatPage<>(null, List.of(), page, size, 0);
        String from = """
             FROM %s s JOIN player p ON p.id = s.player_id
             WHERE s.observation_id = :observation AND (CAST(:mlbId AS bigint) IS NULL OR p.mlb_id = :mlbId)
             """.formatted(table);
        long total = jdbc.sql("SELECT count(*) " + from).param("observation", observation.id())
            .param("mlbId", mlbId).query(Long.class).single();
        var values = jdbc.sql("SELECT s.*, p.mlb_id, p.display_name AS name " + from
                + " ORDER BY p.mlb_id LIMIT :size OFFSET :offset")
            .param("observation", observation.id()).param("mlbId", mlbId)
            .param("size", size).param("offset", (long) page * size)
            .query(new DataClassRowMapper<>(type)).list();
        return new StatPage<>(observation, values, page, size, total);
    }

    public record Observation(UUID id, String source, String gameType, int season, OffsetDateTime observedAt,
                              OffsetDateTime importedAt) {}
    public record StatPage<T>(Observation observation, List<T> players, int page, int size, long total) {}
    public record Batting(UUID playerId, long mlbId, String name,
        Integer gamesPlayed, Integer plateAppearances, Integer atBats, Integer hits, Integer runs, Integer homeRuns, Integer rbi, Integer stolenBases, Integer caughtStealing, Integer totalBases, Integer strikeOuts, Integer baseOnBalls,
        Integer hitByPitch, Integer sacrificeFlies, Integer doubles, Integer triples) {}
    public record Pitching(UUID playerId, long mlbId, String name,
        Integer gamesPitched, Integer gamesStarted, Integer atBats, Integer hits, Integer earnedRuns, Integer wins, Integer losses, Integer qualityStarts, Integer saves, Integer blownSaves, Integer strikeOuts, Integer baseOnBalls, Integer outs,
        Integer holds) {}
}
