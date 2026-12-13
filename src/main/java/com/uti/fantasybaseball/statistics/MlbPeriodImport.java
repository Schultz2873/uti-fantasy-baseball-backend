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
    static final List<String> BATTING_FIELDS = List.of("runs", "homeRuns", "rbi", "totalBases",
        "baseOnBalls", "stolenBases", "caughtStealing", "hits", "atBats");
    static final List<String> PITCHING_FIELDS = List.of("strikeOuts", "earnedRuns", "outs",
        "baseOnBalls", "hits", "atBats", "saves", "holds", "blownSaves");
    private static final String GAME_INPUT = """
        jsonb_to_recordset(CAST(:games AS jsonb)) AS g(
            "gamePk" integer, "officialDate" date, "startsAt" timestamptz, status text, facts jsonb)
        """;
    static final String FACT_INPUT = GAME_INPUT + """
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
        publishSql = rankingSql("publish-period-leaders.sql");
    }

    static String rankingSql(String file) throws IOException {
        return new ClassPathResource("statistics/" + file).getContentAsString(StandardCharsets.UTF_8)
            .replace("@rank@", new ClassPathResource("statistics/rank-period-leaders.sql")
                .getContentAsString(StandardCharsets.UTF_8));
    }

    @Transactional
    public Receipt apply(JsonNode document) {
        return publish(document, false, null);
    }

    @Transactional
    public Receipt applyDelta(JsonNode document, UUID expectedRevision) {
        return publish(document, true, expectedRevision);
    }

    private Receipt publish(JsonNode document, boolean delta, UUID expectedRevision) {
        var payload = validate(document);
        jdbc.sql("SELECT pg_advisory_xact_lock(1946250811)").query((rs, row) -> true).single();
        var latest = jdbc.sql("""
            SELECT id, observed_at, content_hash, fantrax_league_id
            FROM mlb_period_revision WHERE season = ? ORDER BY observed_at DESC LIMIT 1
            """).param(payload.season()).query(Previous.class).optional().orElse(null);
        int oldGames = jdbc.sql("SELECT count(*) FROM mlb_period_game WHERE season = ?")
            .param(payload.season()).query(Integer.class).single();
        var games = payload.games();
        if (delta) {
            require(java.util.Objects.equals(expectedRevision, latest == null ? null : latest.id()),
                "Scoring revision changed during collection");
            require(games.isArray(), "Missing game delta");
            for (var game : games) {
                var start = OffsetDateTime.parse(game.path("startsAt").asText());
                boolean inPeriod = false;
                for (var period : payload.periods()) {
                    if (!start.isBefore(OffsetDateTime.parse(period.path("startsAt").asText()))
                        && start.isBefore(OffsetDateTime.parse(period.path("endsAt").asText()))) {
                        inPeriod = true;
                        break;
                    }
                }
                require(inPeriod, "Game falls outside the approved scoring periods");
            }
        }
        if (latest != null) {
            require(latest.fantraxLeagueId().equals(payload.leagueId()), "Fantrax league ID changed");
        }
        if (delta) {
            boolean sameSchedule = latest != null && sameSchedule(latest.id(), payload.periods().toString());
            require(oldGames == 0 || sameSchedule, "Published scoring period boundaries changed; review before refreshing");
            if (!games.isEmpty()) {
                require(!hasChangedAttribution(payload.season(), games.toString()), "Published game attribution changed");
                recordChecks(payload.season(), payload.observedAt(), games.toString());
                games = changedGames(payload.season(), games.toString());
            }
            if (sameSchedule && games.isEmpty()) {
                return new Receipt("UNCHANGED", latest.id(), payload.season(), payload.periods().size(), oldGames, 0);
            }
        } else {
            if (latest != null && latest.contentHash().equals(payload.hash())) {
                return new Receipt("UNCHANGED", latest.id(), payload.season(), payload.periods().size(), oldGames, 0);
            }
            require(games.isNull() ? oldGames == 0 : games.size() >= oldGames,
                "Period export is missing previously imported games; review before refreshing");
        }
        if (latest != null) {
            require(payload.observedAt().isAfter(latest.observedAt()), "Stale or conflicting period observation");
        }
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
            require(delta || jdbc.sql("""
                SELECT count(*) FROM mlb_period_game
                WHERE season = :season AND game_pk NOT IN (
                    SELECT g."gamePk" FROM %s
                )
                """.formatted(GAME_INPUT)).param("season", payload.season()).param("games", source)
                .query(Integer.class).single() == 0, "Previously imported game IDs are missing");
            replaceGameFacts(payload.season(), source, delta);
        }
        if (games.isArray() && (delta || !games.isEmpty())) {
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
        return new Receipt("IMPORTED", revision, payload.season(), payload.periods().size(),
            delta ? jdbc.sql("SELECT count(*) FROM mlb_period_game WHERE season = ?")
                .param(payload.season()).query(Integer.class).single() : games.isArray() ? games.size() : 0,
            games.isArray() ? games.size() : 0);
    }

    private void replaceGameFacts(int season, String games, boolean delta) {
        if (delta) {
            jdbc.sql("""
                DELETE FROM mlb_period_game WHERE season = :season AND game_pk IN (SELECT g."gamePk" FROM %s)
                """.formatted(GAME_INPUT)).param("season", season).param("games", games).update();
        } else {
            jdbc.sql("DELETE FROM mlb_game_sync_state WHERE season = ?").param(season).update();
            jdbc.sql("DELETE FROM mlb_period_game WHERE season = ?").param(season).update();
        }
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

    private boolean sameSchedule(UUID revision, String periods) {
        return jdbc.sql("""
            SELECT NOT EXISTS (
                SELECT number, "startsAt", "endsAt", playoff
                FROM jsonb_to_recordset(CAST(:periods AS jsonb))
                    AS p(number integer, "startsAt" timestamptz, "endsAt" timestamptz, playoff boolean)
                EXCEPT SELECT period_number, starts_at, ends_at, playoff FROM mlb_scoring_period WHERE revision_id = :revision
            ) AND (SELECT count(*) FROM mlb_scoring_period WHERE revision_id = :revision) =
                jsonb_array_length(CAST(:periods AS jsonb))
            """).param("periods", periods).param("revision", revision).query(Boolean.class).single();
    }

    private boolean hasChangedAttribution(int season, String games) {
        return jdbc.sql("""
            SELECT EXISTS (SELECT 1 FROM %s JOIN mlb_period_game old ON old.game_pk = g."gamePk"
                WHERE old.season <> :season OR old.official_date <> g."officialDate" OR old.starts_at <> g."startsAt")
            """.formatted(GAME_INPUT)).param("season", season).param("games", games).query(Boolean.class).single();
    }

    private void recordChecks(int season, OffsetDateTime observed, String games) {
        jdbc.sql("""
            INSERT INTO mlb_game_sync_state (season, game_pk, checked_at)
            SELECT :season, g."gamePk", :observed FROM %s
            ON CONFLICT (season, game_pk) DO UPDATE SET checked_at = EXCLUDED.checked_at
            WHERE mlb_game_sync_state.checked_at < EXCLUDED.checked_at
            """.formatted(GAME_INPUT)).param("season", season).param("observed", observed)
            .param("games", games).update();
    }

    private JsonNode changedGames(int season, String games) {
        var changed = jdbc.sql("""
            SELECT coalesce(jsonb_agg(to_jsonb(g) ORDER BY g."gamePk"), '[]'::jsonb)::text
            FROM %s LEFT JOIN mlb_period_game old ON old.season = :season AND old.game_pk = g."gamePk"
            LEFT JOIN LATERAL (
                SELECT jsonb_agg(jsonb_build_object(
                    'mlbId',p.mlb_id,'name',f.source_name,'role',f.role,'clubId',f.club_id,'club',f.club,'clubName',f.club_name,
                    'baseOnBalls',f.walks,'hits',f.hits,'atBats',f.at_bats
                ) || CASE WHEN f.role = 'HITTER' THEN jsonb_build_object(
                    'runs',f.runs,'homeRuns',f.home_runs,'rbi',f.rbi,'totalBases',f.total_bases,
                    'stolenBases',f.steals,'caughtStealing',f.caught_stealing
                ) ELSE jsonb_build_object(
                    'strikeOuts',f.strikeouts,'earnedRuns',f.earned_runs,'outs',f.outs,
                    'saves',f.saves,'holds',f.holds,'blownSaves',f.blown_saves
                ) END ORDER BY p.mlb_id, f.club_id, f.role) AS facts
                FROM mlb_period_game_fact f JOIN player p ON p.id = f.player_id WHERE f.game_pk = old.game_pk
            ) current ON true
            WHERE old.game_pk IS NULL OR old.status <> g.status OR current.facts IS DISTINCT FROM
               (SELECT jsonb_agg(f ORDER BY (f->>'mlbId')::bigint, (f->>'clubId')::integer, f->>'role')
                FROM jsonb_array_elements(g.facts) f)
            """.formatted(GAME_INPUT)).param("season", season).param("games", games).query(String.class).single();
        return JsonMapper.builder().build().readTree(changed);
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
    record Receipt(String status, UUID revisionId, int season, int periods, int games, int changedGames) {}
}
