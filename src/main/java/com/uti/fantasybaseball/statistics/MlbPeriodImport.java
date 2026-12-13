package com.uti.fantasybaseball.statistics;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
class MlbPeriodImport {
    private static final Set<String> FINAL_STATUSES = Set.of("Final", "Completed Early", "Game Over");
    private static final List<String> BATTING_FIELDS = List.of("runs", "homeRuns", "rbi", "totalBases",
        "baseOnBalls", "stolenBases", "caughtStealing", "hits", "atBats");
    private static final List<String> PITCHING_FIELDS = List.of("strikeOuts", "earnedRuns", "outs",
        "baseOnBalls", "hits", "atBats", "saves", "holds", "blownSaves");
    private static final String GAME_INPUT = """
        jsonb_to_recordset(CAST(:games AS jsonb)) AS g(
            "gamePk" integer, "officialDate" date, "startsAt" timestamptz, status text, facts jsonb)
        """;
    private static final String FACT_INPUT = GAME_INPUT + """
        CROSS JOIN LATERAL jsonb_to_recordset(g.facts) AS f(
            "mlbId" bigint, name text, role text, "clubId" integer, club text, "clubName" text,
            runs integer, "homeRuns" integer, rbi integer, "totalBases" integer, "baseOnBalls" integer,
            "stolenBases" integer, "caughtStealing" integer, hits integer, "atBats" integer,
            "strikeOuts" integer, "earnedRuns" integer, outs integer, saves integer, holds integer, "blownSaves" integer)
        """;
    private final JdbcClient jdbc;
    private final String publishSql;

    MlbPeriodImport(JdbcClient jdbc) throws IOException {
        this.jdbc = jdbc;
        publishSql = new ClassPathResource("statistics/publish-period-leaders.sql")
            .getContentAsString(StandardCharsets.UTF_8);
    }

    @Transactional
    public Receipt apply(JsonNode document) {
        var payload = validate(document);
        jdbc.sql("SELECT pg_advisory_xact_lock(1946250811)").query((rs, row) -> true).single();
        var latest = jdbc.sql("""
            SELECT id, observed_at, content_hash, fantrax_league_id
            FROM mlb_period_revision WHERE season = ? ORDER BY observed_at DESC LIMIT 1
            """).param(payload.season()).query(Previous.class).optional().orElse(null);
        int oldGames = jdbc.sql("SELECT count(*) FROM mlb_period_game WHERE season = ?")
            .param(payload.season()).query(Integer.class).single();
        if (latest != null) {
            require(latest.fantraxLeagueId().equals(payload.leagueId()), "Fantrax league ID changed");
            if (latest.contentHash().equals(payload.hash())) {
                return new Receipt("UNCHANGED", latest.id(), payload.season(), payload.periods().size(), oldGames);
            }
            require(payload.observedAt().isAfter(latest.observedAt()), "Stale or conflicting period observation");
        }
        var games = payload.games();
        require(games.isNull() ? oldGames == 0 : games.size() >= oldGames,
            "Period export is missing previously imported games; review before refreshing");
        UUID revision = jdbc.sql("""
            INSERT INTO mlb_period_revision (season, fantrax_league_id, observed_at, content_hash)
            VALUES (?, ?, ?, ?) RETURNING id
            """).params(payload.season(), payload.leagueId(), payload.observedAt(), payload.hash()).query(UUID.class).single();
        jdbc.sql("""
            INSERT INTO mlb_scoring_period (revision_id, period_number, starts_at, ends_at, playoff)
            SELECT :revision, number, "startsAt", "endsAt", playoff
            FROM jsonb_to_recordset(CAST(:periods AS jsonb))
                AS p(number integer, "startsAt" timestamptz, "endsAt" timestamptz, playoff boolean)
            """).param("revision", revision).param("periods", payload.periods().toString()).update();
        if (games.isArray() && !games.isEmpty()) {
            var source = games.toString();
            require(jdbc.sql("""
                SELECT count(*) FROM mlb_period_game
                WHERE season = :season AND game_pk NOT IN (
                    SELECT g."gamePk" FROM %s
                )
                """.formatted(GAME_INPUT)).param("season", payload.season()).param("games", source)
                .query(Integer.class).single() == 0, "Previously imported game IDs are missing");
            replaceGameFacts(payload.season(), source);
            jdbc.sql("""
                UPDATE mlb_scoring_period p SET game_count = c.games,
                    minimum_ab = greatest(5, ceil(c.games * 10 / 90.0)::integer),
                    minimum_outs = greatest(9, ceil(c.games * 15 / 90.0)::integer)
                FROM (
                    SELECT p.period_number, count(g.game_pk)::integer AS games
                    FROM mlb_scoring_period p JOIN mlb_period_game g
                      ON g.season = :season AND g.starts_at >= p.starts_at AND g.starts_at < p.ends_at
                    WHERE p.revision_id = :revision GROUP BY p.period_number
                ) c WHERE p.revision_id = :revision AND p.period_number = c.period_number
                """).param("season", payload.season()).param("revision", revision).update();
            jdbc.sql(publishSql).param("season", payload.season()).param("revision", revision).update();
        }
        return new Receipt("IMPORTED", revision, payload.season(), payload.periods().size(), games.size());
    }

    private void replaceGameFacts(int season, String games) {
        jdbc.sql("DELETE FROM mlb_period_game WHERE season = ?").param(season).update();
        jdbc.sql("""
            INSERT INTO mlb_period_game (game_pk, season, official_date, starts_at, status)
            SELECT "gamePk", :season, "officialDate", "startsAt", status FROM %s
            """.formatted(GAME_INPUT)).param("season", season).param("games", games).update();
        jdbc.sql("""
            INSERT INTO player (mlb_id, display_name)
            SELECT DISTINCT ON (f."mlbId") f."mlbId", f.name FROM %s
            ORDER BY f."mlbId", g."startsAt" DESC, g."gamePk" DESC, f.name
            ON CONFLICT (mlb_id) DO NOTHING
            """.formatted(FACT_INPUT)).param("games", games).update();
        jdbc.sql("""
            INSERT INTO mlb_period_game_fact
                (game_pk, player_id, role, club_id, club, club_name, source_name,
                runs, home_runs, rbi, total_bases, walks, steals, caught_stealing, hits, at_bats,
                strikeouts, earned_runs, outs, saves, holds, blown_saves)
            SELECT g."gamePk", p.id, f.role, f."clubId", f.club, f."clubName", f.name,
                f.runs, f."homeRuns", f.rbi, f."totalBases", f."baseOnBalls", f."stolenBases", f."caughtStealing",
                f.hits, f."atBats", f."strikeOuts", f."earnedRuns", f.outs, f.saves, f.holds, f."blownSaves"
            FROM %s JOIN player p ON p.mlb_id = f."mlbId"
            """.formatted(FACT_INPUT)).param("games", games).update();
    }

    private static Payload validate(JsonNode document) {
        require(document.path("version").asInt() == 1, "Unsupported period export");
        int season = document.path("season").asInt();
        require(season == 2026 || season == 2027, "Unsupported fantasy period season");
        String leagueId = document.path("leagueId").asText();
        require(leagueId.matches("[a-zA-Z0-9]{1,50}"), "Invalid Fantrax league ID");
        var observedAt = OffsetDateTime.parse(document.path("observedAt").asText());
        require(!observedAt.toInstant().isAfter(Instant.now().plusSeconds(300)), "Observation time is in the future");
        var periods = document.path("periods");
        require(periods.isArray() && !periods.isEmpty() && periods.size() <= 60, "Missing or invalid scoring periods");
        OffsetDateTime previous = null;
        int number = 0;
        for (var period : periods) {
            var start = OffsetDateTime.parse(period.path("startsAt").asText());
            var end = OffsetDateTime.parse(period.path("endsAt").asText());
            require(period.path("number").isIntegralNumber() && period.path("number").asInt() == ++number
                && period.path("playoff").isBoolean() && start.isBefore(end)
                && start.withOffsetSameInstant(ZoneOffset.UTC).getYear() == season
                && (previous == null || previous.isEqual(start)), "Invalid or discontinuous scoring periods");
            previous = end;
        }
        var games = document.path("games");
        require(games.isNull() || games.isArray() && games.size() <= 4000, "Invalid game coverage");
        var gameIds = new HashSet<Long>();
        for (var game : games) {
            require(gameIds.add(positive(game.path("gamePk"), "game ID")), "Duplicate game ID");
            require(FINAL_STATUSES.contains(game.path("status").asText())
                && LocalDate.parse(game.path("officialDate").asText()).getYear() == season, "Invalid game date or status");
            OffsetDateTime.parse(game.path("startsAt").asText());
            var facts = game.path("facts");
            require(facts.isArray() && facts.size() <= 200, "Invalid box score");
            var playerRoles = new HashSet<List<Object>>();
            var roles = new HashSet<String>();
            for (var fact : facts) {
                long id = positive(fact.path("mlbId"), "MLB ID");
                long club = positive(fact.path("clubId"), "club ID");
                String role = fact.path("role").asText();
                require(Set.of("HITTER", "PITCHER").contains(role) && playerRoles.add(List.of(id, role, club)),
                    "Invalid or duplicate game player role");
                roles.add(role);
                require(!fact.path("name").asText().isBlank() && !fact.path("clubName").asText().isBlank()
                    && fact.path("club").asText().matches("[A-Z0-9]{2,5}"), "Missing game identity metadata");
                for (String field : "HITTER".equals(role) ? BATTING_FIELDS : PITCHING_FIELDS) {
                    var value = fact.path(field);
                    require(value.isNull() || value.isIntegralNumber() && value.canConvertToInt() && value.asInt() >= 0,
                        "Invalid game statistic: " + field);
                }
            }
            require(roles.size() == 2, "Incomplete box score");
        }
        var content = JsonMapper.builder().build().writeValueAsBytes(List.of(periods, games));
        try {
            return new Payload(season, leagueId, observedAt, periods, games,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static long positive(JsonNode node, String label) {
        require(node.isIntegralNumber() && node.canConvertToLong() && node.asLong() > 0, "Invalid " + label);
        return node.asLong();
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }

    private record Payload(int season, String leagueId, OffsetDateTime observedAt, JsonNode periods, JsonNode games,
                           String hash) {}
    record Previous(UUID id, OffsetDateTime observedAt, String contentHash, String fantraxLeagueId) {}
    record Receipt(String status, UUID revisionId, int season, int periods, int games) {}
}
