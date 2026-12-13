package com.uti.fantasybaseball.statistics;

import java.time.OffsetDateTime;
import java.time.Instant;
import java.io.IOException;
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
    private final String liveSql;

    MlbPeriodLeaders(JdbcClient jdbc, CategoryLeaders categoryLeaders) throws IOException {
        this.jdbc = jdbc;
        this.categoryLeaders = categoryLeaders;
        this.liveSql = MlbPeriodImport.rankingSql("live-period-leaders.sql");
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

    public java.util.Set<Integer> published(int season, Period period) {
        return jdbc.sql("SELECT game_pk FROM mlb_period_game WHERE season = ? AND starts_at >= ? AND starts_at < ?")
            .params(season, period.startsAt(), period.endsAt()).query(Integer.class).set();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Response overlay(int season, Period window, Instant now, MlbLivePeriodSource.Feed feed,
                            OffsetDateTime checkedAt, boolean stale) {
        var revision = revision(season);
        var period = revision == null ? null : jdbc.sql("SELECT " + PERIOD_FIELDS
                + " FROM mlb_scoring_period WHERE revision_id = ? AND period_number = ?")
            .params(revision.id(), window.number()).query(Period.class).optional().orElse(null);
        if (period == null || !period.active(now) || !period.startsAt().isEqual(window.startsAt())
            || !period.endsAt().isEqual(window.endsAt())) return leaders(season, window.number());
        var finalizedFreshness = new CategoryLeaders.Freshness("finalized", stale ? revision.observedAt() : checkedAt, stale);
        if (feed == null || feed.games().isEmpty()) return leaders(season, window.number()).withFreshness(
            finalizedFreshness);
        var roster = categoryLeaders.currentRoster();
        var rows = jdbc.sql(liveSql).param("games", feed.games().toString())
            .param("season", season).param("start", period.startsAt()).param("end", period.endsAt())
            .param("period", period.number()).param("snapshot", roster == null ? null : roster.id(), java.sql.Types.OTHER)
            .query((row, index) -> new LiveRow(row.getInt("overlay_count"), row.getInt("game_count"),
                row.getString("label") == null ? null : new CategoryLeaders.Winner(row.getString("label"),
                    row.getInt("value"), row.getLong("id"), row.getString("name"), row.getInt("mlb_club_id"),
                    row.getString("mlb_club_name"), row.getString("mlb_club_abbreviation"), row.getString("owner")))).list();
        var coverage = rows.getFirst();
        if (coverage.overlayCount() == 0) return leaders(season, window.number()).withFreshness(finalizedFreshness);
        int games = coverage.gameCount();
        var adjusted = new Period(period.number(), period.startsAt(), period.endsAt(), period.playoff(), period.extended(),
            games, Math.max(5, (games * 10 + 89) / 90), Math.max(9, (games * 15 + 89) / 90));
        var winners = rows.stream().map(LiveRow::winner).filter(java.util.Objects::nonNull).toList();
        return new Response(season, revision, adjusted, roster, CategoryLeaders.cards(winners),
            new CategoryLeaders.Freshness("provisional", checkedAt, stale));
    }

    private record LiveRow(int overlayCount, int gameCount, CategoryLeaders.Winner winner) {}

    public record Revision(UUID id, OffsetDateTime observedAt) {}
    public record Period(int number, OffsetDateTime startsAt, OffsetDateTime endsAt, boolean playoff,
                         boolean extended, int gameCount, int minimumAb, int minimumOuts) {
        boolean active(Instant now) {
            return !now.isBefore(startsAt.toInstant()) && now.isBefore(endsAt.toInstant());
        }
    }
    public record Schedule(int season, Revision revision, List<Period> periods) {}
    public record Response(int season, Revision revision, Period period, CategoryLeaders.Roster currentRoster,
                           List<CategoryLeaders.Leader> leaders,
                           @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                           CategoryLeaders.Freshness freshness) {
        Response(int season, Revision revision, Period period, CategoryLeaders.Roster currentRoster,
                 List<CategoryLeaders.Leader> leaders) {
            this(season, revision, period, currentRoster, leaders, null);
        }

        Response withFreshness(CategoryLeaders.Freshness value) {
            return new Response(season, revision, period, currentRoster, leaders, value);
        }
    }
}
