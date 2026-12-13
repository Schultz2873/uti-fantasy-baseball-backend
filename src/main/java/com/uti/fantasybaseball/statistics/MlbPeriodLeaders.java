package com.uti.fantasybaseball.statistics;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class MlbPeriodLeaders {
    private static final String PERIOD_FIELDS = """
        period_number AS number, starts_at, ends_at, playoff, ends_at - starts_at > interval '8 days' AS extended,
        game_count, minimum_ab, minimum_outs
        """;
    private final JdbcClient jdbc;
    private final CategoryLeaders categoryLeaders;

    MlbPeriodLeaders(JdbcClient jdbc, CategoryLeaders categoryLeaders) {
        this.jdbc = jdbc;
        this.categoryLeaders = categoryLeaders;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Schedule schedule(int season) {
        var revision = revision(season);
        if (revision == null) return new Schedule(season, null, List.of());
        var periods = jdbc.sql("SELECT " + PERIOD_FIELDS
                + " FROM mlb_scoring_period WHERE revision_id = ? ORDER BY period_number")
            .param(revision.id()).query(Period.class).list();
        return new Schedule(season, revision, periods);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Response leaders(int season, int number) {
        var revision = revision(season);
        if (revision == null) return new Response(season, null, null, null, List.of());
        var period = jdbc.sql("SELECT " + PERIOD_FIELDS
                + " FROM mlb_scoring_period WHERE revision_id = ? AND period_number = ?")
            .params(revision.id(), number).query(Period.class).optional().orElse(null);
        if (period == null || period.gameCount() == 0) return new Response(season, revision, period, null, List.of());
        var roster = categoryLeaders.currentRoster();
        var winners = jdbc.sql("""
            SELECT l.category AS label, l.value, p.mlb_id AS id, l.source_name AS name,
                l.club_id AS mlb_club_id, l.club_name AS mlb_club_name, l.club AS mlb_club_abbreviation,
                t.display_name AS owner
            FROM mlb_period_leader l JOIN player p ON p.id = l.player_id
            LEFT JOIN player_asset a ON a.player_id = l.player_id AND a.role =
                CASE WHEN l.category IN ('K', 'ERA', 'SV+H', 'WHIP', 'BAA') THEN 'PITCHER' ELSE 'HITTER' END
            LEFT JOIN roster_entry e ON e.asset_id = a.id AND e.snapshot_id = :snapshot
            LEFT JOIN season_team t ON t.id = e.season_team_id
            WHERE l.revision_id = :revision AND l.period_number = :period
            ORDER BY l.category, p.mlb_id
            """).param("revision", revision.id()).param("period", number)
            .param("snapshot", roster == null ? null : roster.id(), java.sql.Types.OTHER)
            .query(CategoryLeaders.Winner.class).list();
        return new Response(season, revision, period, roster, CategoryLeaders.cards(winners));
    }

    private Revision revision(int season) {
        return jdbc.sql("""
            SELECT id, observed_at FROM mlb_period_revision WHERE season = ? ORDER BY observed_at DESC LIMIT 1
            """).param(season).query(Revision.class).optional().orElse(null);
    }

    public record Revision(UUID id, OffsetDateTime observedAt) {}
    public record Period(int number, OffsetDateTime startsAt, OffsetDateTime endsAt, boolean playoff,
                         boolean extended, int gameCount, int minimumAb, int minimumOuts) {}
    public record Schedule(int season, Revision revision, List<Period> periods) {}
    public record Response(int season, Revision revision, Period period, CategoryLeaders.Roster currentRoster,
                           List<CategoryLeaders.Leader> leaders) {}
}
