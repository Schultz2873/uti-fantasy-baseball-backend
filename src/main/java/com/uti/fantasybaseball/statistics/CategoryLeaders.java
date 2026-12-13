package com.uti.fantasybaseball.statistics;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class CategoryLeaders {
    static final String WINNERS_SQL = """
        WITH entrants AS (
            SELECT 'HITTER' AS role, s.player_id, s.display_club_id, s.source_name, s.source_order, c.label, c.value
            FROM mlb_batting_total s
            CROSS JOIN LATERAL (VALUES
                ('R', s.runs), ('HR', s.home_runs), ('RBI', s.rbi),
                ('NSB', s.stolen_bases - s.caught_stealing),
                ('AVG', CASE WHEN s.at_bats >= 100 THEN s.average_milli END),
                ('TB', s.total_bases), ('BB', s.base_on_balls)
            ) c(label, value)
            WHERE s.observation_id = :observation AND c.value IS NOT NULL
            UNION ALL
            SELECT 'PITCHER', s.player_id, s.display_club_id, s.source_name, s.source_order, c.label, c.value
            FROM mlb_pitching_total s
            CROSS JOIN LATERAL (VALUES
                ('K', s.strike_outs),
                ('ERA', CASE WHEN s.outs >= 120 THEN s.era_centi END),
                ('SV+H', s.saves + s.holds - s.blown_saves),
                ('WHIP', CASE WHEN s.outs >= 120 THEN s.whip_milli END),
                ('BAA', CASE WHEN s.outs >= 120 THEN s.average_against_milli END)
            ) c(label, value)
            WHERE s.observation_id = :observation AND c.value IS NOT NULL
        ), ranked AS (
            SELECT *, dense_rank() OVER (PARTITION BY label ORDER BY
                CASE WHEN label IN ('ERA', 'WHIP', 'BAA') THEN value ELSE -value END) AS standing
            FROM entrants
        )
        SELECT r.label, r.value, p.mlb_id AS id, r.source_name AS name,
            club.mlb_club_id, club.name AS mlb_club_name, club.abbreviation AS mlb_club_abbreviation,
            team.display_name AS owner
        FROM ranked r
        JOIN player p ON p.id = r.player_id
        JOIN mlb_observation_club club ON club.observation_id = :observation AND club.mlb_club_id = r.display_club_id
        LEFT JOIN player_asset a ON a.player_id = r.player_id AND a.role = r.role
        LEFT JOIN roster_entry e ON e.snapshot_id = :snapshot AND e.asset_id = a.id
        LEFT JOIN season_team team ON team.id = e.season_team_id
        WHERE r.standing = 1
        ORDER BY r.label, r.source_order, p.mlb_id
        """;
    private static final List<String> LABELS = List.of("R", "HR", "RBI", "K", "ERA", "SV+H", "NSB",
        "AVG", "TB", "BB", "WHIP", "BAA");
    private final JdbcClient jdbc;

    CategoryLeaders(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Response read(int season) {
        var observation = jdbc.sql("""
            SELECT id, source, observed_at FROM mlb_stat_observation
            WHERE season = ? AND export_version = 2 ORDER BY observed_at DESC LIMIT 1
            """).param(season).query(Observation.class).optional().orElse(null);
        if (observation == null) return new Response(season, null, null, List.of());

        var roster = currentRoster();
        var winners = jdbc.sql(WINNERS_SQL).param("observation", observation.id())
            .param("snapshot", roster == null ? null : roster.id(), java.sql.Types.OTHER).query(Winner.class).list();
        return new Response(season, observation, roster, cards(winners));
    }

    Roster currentRoster() {
        return jdbc.sql("""
            SELECT rs.id, s.year AS season, rs.observed_on
            FROM roster_snapshot rs JOIN season s ON s.id = rs.season_id JOIN league l ON l.id = s.league_id
            WHERE l.slug = 'uti'
            ORDER BY s.year DESC, rs.observed_on DESC, rs.imported_at DESC, rs.id DESC LIMIT 1
            """).query(Roster.class).optional().orElse(null);
    }

    static List<Leader> cards(List<Winner> winners) {
        return LABELS.stream().map(label -> {
            var entries = winners.stream().filter(winner -> winner.label().equals(label)).toList();
            boolean pitching = switch (label) {
                case "K", "ERA", "SV+H", "WHIP", "BAA" -> true;
                default -> false;
            };
            Object value = entries.isEmpty() ? "N/A" : format(label, entries.getFirst().value());
            return new Leader(label, pitching ? "pitching" : "hitting", value, entries.stream().map(Winner::player).toList());
        }).toList();
    }

    private static Object format(String label, int value) {
        return switch (label) {
            case "ERA" -> BigDecimal.valueOf(value, 2).toPlainString();
            case "WHIP" -> BigDecimal.valueOf(value, 3).toPlainString();
            case "AVG", "BAA" -> BigDecimal.valueOf(value, 3).toPlainString().replaceFirst("^0", "");
            default -> value;
        };
    }

    public record Observation(UUID id, String source, OffsetDateTime observedAt) {}
    public record Roster(UUID id, int season, LocalDate observedOn) {}
    public record LeaderPlayer(long id, String name, int mlbClubId, String mlbClubName, String mlbClubAbbreviation, String owner) {}
    public record Leader(String label, String group, Object value, List<LeaderPlayer> players) {}
    public record Response(int season, Observation observation, Roster roster, List<Leader> leaders) {}

    record Winner(String label, int value, long id, String name,
                          int mlbClubId, String mlbClubName, String mlbClubAbbreviation, String owner) {
        LeaderPlayer player() {
            return new LeaderPlayer(id, name, mlbClubId, mlbClubName, mlbClubAbbreviation, owner);
        }
    }
}
