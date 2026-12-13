package com.uti.fantasybaseball.statistics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"uti.http.public-player-stats=true", "uti.http.public-category-leaders=true",
        "uti.http.public-fantasy-period-leaders=true"})
@ActiveProfiles("production")
@EnabledIfEnvironmentVariable(named = "PHASE1_TEST_DB_URL", matches = ".+")
class MlbStatisticsIntegrationTest {
    private static final String SCHEMA = "phase5_" + UUID.randomUUID().toString().replace("-", "");
    private static final long OHTANI = 660271L;
    private final JsonMapper json = JsonMapper.builder().build();
    @Autowired JdbcClient jdbc;
    @Autowired MlbStatisticsImport importer;
    @Autowired MlbPeriodImport periods;
    @Autowired MlbPeriodLeaders periodLeaders;
    @Autowired PlatformTransactionManager transactions;
    @LocalServerPort int port;
    @TempDir Path directory;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("PHASE1_TEST_DB_URL");
        registry.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA);
        registry.add("spring.datasource.username", () -> System.getenv("PHASE1_TEST_DB_USER"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("PHASE1_TEST_DB_PASSWORD", ""));
        registry.add("spring.flyway.schemas", () -> SCHEMA);
    }

    @Test
    void importsCorrectsAndReadsWithoutChangingFantasyIdentity() throws Exception {
        assertThat(count("flyway_schema_history WHERE success AND version IS NOT NULL")).isEqualTo(6);
        UUID player = jdbc.sql("INSERT INTO player (mlb_id, display_name) VALUES (?, 'Shohei Ohtani') RETURNING id")
            .param(OHTANI).query(UUID.class).single();
        jdbc.sql("INSERT INTO player_asset (player_id, role) VALUES (?, 'HITTER'), (?, 'PITCHER')")
            .params(player, player).update();
        var assets = jdbc.sql("SELECT id FROM player_asset ORDER BY role").query(UUID.class).list();

        var first = read(snapshot(2025, "2025-12-01T00:00:00Z", 1, OHTANI));
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            importer.apply(first);
            status.setRollbackOnly();
        });
        assertThat(count("mlb_stat_observation")).isZero();
        assertThat(count("player")).isEqualTo(1);

        var imported = importer.apply(first);
        assertThat(importer.apply(first).observationId()).isEqualTo(imported.observationId());
        assertThat(importer.apply(first).status()).isEqualTo("UNCHANGED");
        var corrected = importer.apply(read(snapshot(2025, "2025-12-02T00:00:00Z", 2, OHTANI)));
        assertThat(corrected.observationId()).isNotEqualTo(imported.observationId());
        importer.apply(read(snapshot(2024, "2024-12-01T00:00:00Z", 1, OHTANI)));
        assertThatThrownBy(() -> importer.apply(read(snapshot(2025, "2025-12-01T23:00:00Z", 3, OHTANI))))
            .hasMessageContaining("Stale");

        var bad = snapshot(2025, "2025-12-05T00:00:00Z", 99, 9999999);
        assertThatThrownBy(() -> importer.apply(read(bad))).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(count("player WHERE mlb_id = 9999999")).isZero();
        assertThat(count("mlb_stat_observation")).isEqualTo(3);
        assertThat(jdbc.sql("SELECT id FROM player_asset ORDER BY role").query(UUID.class).list()).isEqualTo(assets);

        var response = json.readTree(get("/api/v1/player-stats/batting?season=2025&mlbId=660271&size=1", 200));
        assertThat(response.path("observation").path("id").asText()).isEqualTo(corrected.observationId().toString());
        assertThat(response.path("observation").path("source").asText()).isEqualTo("MLB_STATS_API");
        assertThat(response.path("observation").path("observedAt").asText()).startsWith("2025-12-02");
        var batter = response.path("players").get(0);
        assertThat(batter.path("playerId").asText()).isEqualTo(player.toString());
        assertThat(batter.path("hits").asInt()).isEqualTo(2);
        assertThat(batter.path("homeRuns").asInt(-1)).isZero();
        assertThat(batter.path("rbi").isNull()).isTrue();
        assertThat(json.readTree(get("/api/v1/player-stats/pitching?season=2024&mlbId=660271", 200))
            .path("players").get(0).path("outs").asInt()).isEqualTo(4);
        var nextPage = json.readTree(get("/api/v1/player-stats/batting?season=2025&mlbId=660271&page=1&size=1", 200));
        assertThat(nextPage.path("players").isEmpty()).isTrue();
        assertThat(nextPage.path("total").asInt()).isEqualTo(1);
        assertThat(json.readTree(get("/api/v1/player-stats/batting?season=2025&mlbId=1", 200))
            .path("total").asInt()).isZero();
        var unavailable = json.readTree(get("/api/v1/player-stats/batting?season=2022&mlbId=660271&size=100", 200));
        assertThat(unavailable.path("observation").isNull()).isTrue();
        assertThat(unavailable.path("players").isEmpty()).isTrue();
        for (String group : new String[]{"batting", "pitching"}) {
            for (String query : new String[]{"season=2025", "mlbId=660271", "season=1999&mlbId=1",
                    "season=9999&mlbId=1", "season=2025&mlbId=0", "season=2025&mlbId=-1",
                    "season=invalid&mlbId=1", "season=2025&mlbId=invalid", "season=2025&mlbId=1&size=101",
                    "season=2025&mlbId=1&page=-1"}) {
                get("/api/v1/player-stats/" + group + "?" + query, 400);
            }
        }

        String leaders = "/api/v1/category-leaders";
        assertThat(json.readTree(get(leaders + "?season=2025", 200)).path("observation").isNull()).isTrue();
        get(leaders + "?season=2022", 400);
        var version2 = expandedSnapshot();
        var expanded = read(version2);
        var saved = importer.apply(expanded);
        assertThat(importer.apply(expanded).status()).isEqualTo("UNCHANGED");
        assertThatThrownBy(() -> importer.apply(read(snapshot(2025, "2025-12-07T00:00:00Z", 3, OHTANI))))
            .hasMessageContaining("Version 1 cannot replace");
        assertThat(count("mlb_batting_club")).isEqualTo(3);
        assertThat(jdbc.sql("SELECT id FROM player_asset ORDER BY role").query(UUID.class).list()).isEqualTo(assets);
        seedTwoWayOwners(assets);

        var categories = json.readTree(get(leaders + "?season=2025", 200));
        assertThat(categories.path("observation").path("id").asText()).isEqualTo(saved.observationId().toString());
        assertThat(categories.path("leaders").size()).isEqualTo(12);
        var homeRuns = categories.path("leaders").get(1);
        assertThat(homeRuns.path("players").size()).isEqualTo(2);
        assertThat(homeRuns.path("players").get(0).path("id").asLong()).isEqualTo(OHTANI);
        assertThat(homeRuns.path("players").get(0).path("owner").asText()).isEqualTo("Batting Owner");
        assertThat(homeRuns.path("players").get(0).path("mlbClubAbbreviation").asText()).isEqualTo("LAD");
        assertThat(categories.path("leaders").get(5).path("value").asInt()).isEqualTo(8);
        assertThat(categories.path("leaders").get(5).path("players").get(0).path("owner").asText())
            .isEqualTo("Pitching Owner");
        assertThat(categories.path("leaders").get(4).path("value").asText()).isEqualTo("1.13");
        var batting = json.readTree(get("/api/v1/player-stats/batting?season=2025&mlbId=660271", 200))
            .path("players").get(0);
        assertThat(batting.path("doubles").isNull()).isTrue();
        assertThat(batting.path("triples").asInt(-1)).isZero();
        var invalid = expandedSnapshot();
        ((ObjectNode) invalid.path("batting").get(0)).putArray("clubIds").add(9999);
        assertThatThrownBy(() -> read(invalid)).hasMessageContaining("club membership");

        var revised = expandedSnapshot().put("observedAt", "2025-12-07T00:00:00Z");
        ((ObjectNode) revised.path("pitching").get(0)).putNull("holds");
        var revision = importer.apply(read(revised));
        var latest = json.readTree(get(leaders + "?season=2025", 200));
        assertThat(latest.path("observation").path("id").asText()).isEqualTo(revision.observationId().toString());
        assertThat(latest.path("leaders").get(5).path("value").asText()).isEqualTo("N/A");
        verifyPeriodPublication();
    }

    private void verifyPeriodPublication() throws Exception {
        var payload = (ObjectNode) json.readTree("""
            {"version":1,"season":2026,"leagueId":"fixture","observedAt":"2026-04-09T00:00:00Z",
             "periods":[{"number":1,"startsAt":"2026-04-01T20:10:00Z","endsAt":"2026-04-08T20:10:00Z","playoff":false},
                        {"number":2,"startsAt":"2026-04-08T20:10:00Z","endsAt":"2026-04-15T20:10:00Z","playoff":true}],
             "games":[]}
            """);
        var games = (tools.jackson.databind.node.ArrayNode) payload.path("games");
        var first = (ObjectNode) json.readTree("""
            {"gamePk":1,"officialDate":"2026-04-08","startsAt":"2026-04-08T20:09:59Z","status":"Final","facts":[
              {"mlbId":660271,"role":"HITTER","name":"Shohei Ohtani","clubId":119,"club":"LAD","clubName":"Los Angeles Dodgers",
               "runs":1,"homeRuns":1,"rbi":null,"totalBases":4,"baseOnBalls":0,"stolenBases":0,"caughtStealing":0,"hits":1,"atBats":4},
              {"mlbId":660271,"role":"PITCHER","name":"Shohei Ohtani","clubId":119,"club":"LAD","clubName":"Los Angeles Dodgers",
               "strikeOuts":5,"earnedRuns":0,"outs":9,"baseOnBalls":0,"hits":1,"atBats":10,"saves":0,"holds":0,"blownSaves":0}]}
            """);
        var second = first.deepCopy().put("gamePk", 2).put("startsAt", "2026-04-08T20:10:00Z");
        ((ObjectNode) second.path("facts").get(0)).put("homeRuns", 2).put("atBats", 5);
        games.add(first).add(second);
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            periods.apply(payload);
            status.setRollbackOnly();
        });
        assertThat(count("mlb_period_revision")).isZero();
        var receipt = periods.apply(payload);
        assertThat(periods.apply(payload).revisionId()).isEqualTo(receipt.revisionId());
        games.add(first);
        assertThatThrownBy(() -> periods.apply(payload)).hasMessageContaining("Duplicate game");
        games.remove(2);

        var schedule = json.readTree(get("/api/v1/fantasy-periods?season=2026", 200)).path("periods");
        assertThat(schedule.get(0).path("gameCount").asInt()).isEqualTo(1);
        assertThat(schedule.get(1).path("playoff").asBoolean()).isTrue();
        var route = "/api/v1/fantasy-period-leaders?season=2026&period=";
        var week = json.readTree(get(route + "1", 200)).path("leaders");
        assertThat(week.size()).isEqualTo(12);
        assertThat(week.get(1).path("value").asInt()).isEqualTo(1);
        assertThat(week.get(1).path("players").get(0).path("owner").asText()).isEqualTo("Batting Owner");
        assertThat(week.get(3).path("players").get(0).path("owner").asText()).isEqualTo("Pitching Owner");
        assertThat(week.get(2).path("value").asText()).isEqualTo("N/A");
        assertThat(week.get(7).path("value").asText()).isEqualTo("N/A");
        assertThat(week.get(4).path("value").asText()).isEqualTo("0.00");
        assertThat(json.readTree(get(route + "2", 200)).path("leaders").get(1).path("value").asInt()).isEqualTo(2);
        get(route + "0", 400);
        get("/api/v1/fantasy-periods?season=2022", 400);

        payload.put("observedAt", "2026-04-09T01:00:00Z");
        games.remove(1);
        assertThat(periods.applyDelta(payload, receipt.revisionId()).changedGames()).isZero();
        assertThat(count("mlb_game_sync_state")).isEqualTo(1);
        ((ObjectNode) first.path("facts").get(0)).put("homeRuns", 3);
        var preview = new TransactionTemplate(transactions).execute(status -> {
            var outcome = periods.applyDelta(payload, receipt.revisionId());
            status.setRollbackOnly();
            return outcome;
        });
        assertThat(preview.changedGames()).isEqualTo(1);
        assertThat(count("mlb_period_revision")).isEqualTo(1);
        var corrected = periods.applyDelta(payload, receipt.revisionId());
        assertThat(corrected.changedGames()).isEqualTo(1);
        assertThat(count("mlb_period_game")).isEqualTo(2);
        assertThat(json.readTree(get(route + "1", 200)).path("leaders").get(1).path("value").asInt()).isEqualTo(3);
        assertThat(json.readTree(get(route + "2", 200)).path("leaders").get(1).path("value").asInt()).isEqualTo(2);
        assertThatThrownBy(() -> periods.applyDelta(payload, receipt.revisionId())).hasMessageContaining("revision changed");
        first.putArray("facts");
        assertThatThrownBy(() -> periods.applyDelta(payload, corrected.revisionId())).hasMessageContaining("Incomplete box score");
        assertThat(count("mlb_period_revision")).isEqualTo(2);
        verifyLiveHandoff(payload, second, corrected.revisionId());
    }

    private void verifyLiveHandoff(ObjectNode payload, ObjectNode template, UUID revision) throws Exception {
        var window = periodLeaders.schedule(2026).periods().getFirst();
        var now = java.time.Instant.parse("2026-04-08T20:09:59Z");
        var live = template.deepCopy().put("gamePk", 3).put("startsAt", "2026-04-08T18:00:00Z");
        var batting = (ObjectNode) live.path("facts").get(0);
        batting.put("homeRuns", 1);
        var overlay = json.createArrayNode().add(live);
        var checkedAt = now.atOffset(java.time.ZoneOffset.UTC);
        var early = periodLeaders.overlay(2026, window, now, new MlbLivePeriodSource.Feed(overlay, 2), checkedAt, false);
        assertThat(early.freshness().mode()).isEqualTo("provisional");
        assertThat(early.period().gameCount()).isEqualTo(2);
        assertThat(early.leaders().get(1).value()).isEqualTo(4);
        assertThat(early.leaders().get(1).players().getFirst().owner()).isEqualTo("Batting Owner");
        batting.put("homeRuns", 2);
        long overlayStarted = System.nanoTime();
        var latest = periodLeaders.overlay(2026, window, now, new MlbLivePeriodSource.Feed(overlay, 2), checkedAt, true);
        if (System.getenv("PHASE6E3_REPLAY_DIR") != null) {
            System.out.printf("Warm local SQL/ownership overlay: %.1f ms%n",
                (System.nanoTime() - overlayStarted) / 1_000_000.0);
        }
        assertThat(latest.leaders().get(1).value()).isEqualTo(5);
        assertThat(latest.freshness().stale()).isTrue();
        payload.put("observedAt", "2026-04-09T02:00:00Z").set("games", overlay);
        periods.applyDelta(payload, revision);
        var published = periodLeaders.overlay(2026, window, now, new MlbLivePeriodSource.Feed(overlay, 2), checkedAt, false);
        assertThat(published.freshness().mode()).isEqualTo("finalized");
        assertThat(published.period().gameCount()).isEqualTo(2);
        assertThat(published.leaders()).isEqualTo(latest.leaders());
        var historical = json.readTree(get("/api/v1/fantasy-period-leaders?season=2026&period=1&onDemand=true", 200));
        assertThat(historical.has("freshness")).isFalse();
    }

    private void seedTwoWayOwners(java.util.List<UUID> assets) {
        UUID league = jdbc.sql("INSERT INTO league (slug, display_name) VALUES ('uti', 'UTI') RETURNING id")
            .query(UUID.class).single();
        UUID season = jdbc.sql("""
            INSERT INTO season (league_id, year, status, source_system)
            VALUES (?, 2027, 'ACTIVE', 'FANTRAX') RETURNING id
            """).param(league).query(UUID.class).single();
        UUID roster = jdbc.sql("""
            INSERT INTO roster_snapshot (season_id, observed_on, content_hash, source_reference, source_system, observed_at)
            VALUES (?, '2026-12-06', repeat('a', 64), 'fixture', 'FANTRAX', '2026-12-06T00:00:00Z') RETURNING id
            """).param(season).query(UUID.class).single();
        for (int i = 0; i < assets.size(); i++) {
            String slug = i == 0 ? "batting" : "pitching";
            String name = i == 0 ? "Batting Owner" : "Pitching Owner";
            UUID team = jdbc.sql("INSERT INTO team (league_id, slug) VALUES (?, ?) RETURNING id")
                .params(league, slug).query(UUID.class).single();
            UUID seasonTeam = jdbc.sql("""
                INSERT INTO season_team (season_id, league_id, team_id, display_name, legacy_slug)
                VALUES (?, ?, ?, ?, ?) RETURNING id
                """).params(season, league, team, name, slug).query(UUID.class).single();
            jdbc.sql("""
                INSERT INTO roster_snapshot_team (snapshot_id, season_id, season_team_id, source_team_name)
                VALUES (?, ?, ?, ?)
                """).params(roster, season, seasonTeam, name).update();
            jdbc.sql("""
                INSERT INTO roster_entry (snapshot_id, season_team_id, asset_id, slot, status, source_name,
                    mlb_team, position, display_order)
                VALUES (?, ?, ?, 'BN', 'RESERVE', 'Shohei Ohtani', 'LAD', 'UTIL', 0)
                """).params(roster, seasonTeam, assets.get(i)).update();
        }
    }

    private ObjectNode expandedSnapshot() {
        var root = snapshot(2025, "2025-12-06T00:00:00Z", 3, OHTANI).put("version", 2);
        var clubs = root.putArray("clubs");
        clubs.addObject().put("id", 119).put("name", "Los Angeles Dodgers").put("abbreviation", "LAD");
        clubs.addObject().put("id", 108).put("name", "Los Angeles Angels").put("abbreviation", "LAA");
        for (int i = 0; i < 2; i++) {
            var row = (ObjectNode) root.path("batting").get(i);
            row.put("displayClubId", 119).put("sourceOrder", i).put("averageMilli", 300)
                .put("triples", 0).putNull("doubles").putNull("hitByPitch").putNull("sacrificeFlies");
            var membership = row.putArray("clubIds").add(119);
            if (i == 0) membership.add(108);
        }
        var pitcher = (ObjectNode) root.path("pitching").get(0);
        pitcher.put("displayClubId", 119).put("sourceOrder", 0).put("outs", 120)
            .put("eraCenti", 113).put("whipMilli", 750).put("averageAgainstMilli", 160)
            .put("saves", 3).put("holds", 6).put("blownSaves", 1).putArray("clubIds").add(119);
        return root;
    }

    @Test
    void rejectsDuplicateAndMalformedSourceRows() {
        var duplicate = snapshot(2025, "2025-11-01T00:00:00Z", 1, OHTANI);
        ((ObjectNode) duplicate.path("batting").get(1)).put("mlbId", OHTANI);
        assertThatThrownBy(() -> read(duplicate)).hasMessageContaining("duplicate MLB ID");
        var malformed = snapshot(2025, "2025-11-01T00:00:00Z", 1, OHTANI);
        ((ObjectNode) malformed.path("pitching").get(0)).put("outs", 1.2);
        assertThatThrownBy(() -> read(malformed)).hasMessageContaining("outs");
    }

    private ObjectNode snapshot(int season, String observed, int hits, long id) {
        var root = json.createObjectNode().put("version", 1).put("source", "MLB_STATS_API").put("gameType", "R")
            .put("season", season).put("observedAt", observed).put("battingCount", 2).put("pitchingCount", 1);
        var batting = root.putArray("batting");
        for (long mlbId : new long[]{id, 7777777}) {
            var row = batting.addObject().put("name", mlbId == OHTANI ? "Shohei Ohtani" : "Test Player").put("mlbId", mlbId);
            for (String field : new String[]{"gamesPlayed", "plateAppearances", "atBats", "hits", "runs", "homeRuns", "rbi", "stolenBases", "caughtStealing", "totalBases", "strikeOuts", "baseOnBalls"}) row.putNull(field);
            row.put("atBats", 10).put("plateAppearances", 12).put("hits", hits).put("homeRuns", 0);
        }
        var pitcher = root.putArray("pitching").addObject().put("name", id == OHTANI ? "Shohei Ohtani" : "Test Player").put("mlbId", id);
        for (String field : new String[]{"gamesPitched", "gamesStarted", "atBats", "hits", "earnedRuns", "wins", "losses", "qualityStarts", "saves", "blownSaves", "strikeOuts", "baseOnBalls", "outs"}) pitcher.putNull(field);
        pitcher.put("outs", 4);
        return root;
    }

    private MlbSeasonExport read(ObjectNode source) throws Exception {
        return MlbSeasonExport.read(Files.write(directory.resolve("season.json"), json.writeValueAsBytes(source)));
    }

    private int count(String from) {
        return jdbc.sql("SELECT count(*) FROM " + from).query(Integer.class).single();
    }

    private String get(String path, int expected) throws Exception {
        try (var http = HttpClient.newHttpClient()) {
            var response = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(response.body()).isEqualTo(expected);
            return response.body();
        }
    }
}
