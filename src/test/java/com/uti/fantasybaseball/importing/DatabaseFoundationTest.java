package com.uti.fantasybaseball.importing;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.UUID;
import java.time.Instant;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "PHASE1_TEST_DB_URL", matches = ".+")
class DatabaseFoundationTest {
    private static final String SCHEMA = "phase1_" + UUID.randomUUID().toString().replace("-", "");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("PHASE1_TEST_DB_URL");
        registry.add("spring.datasource.url", () -> url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA);
        registry.add("spring.datasource.username", () -> System.getenv("PHASE1_TEST_DB_USER"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("PHASE1_TEST_DB_PASSWORD", ""));
        registry.add("spring.flyway.schemas", () -> SCHEMA);
    }

    @TempDir Path directory;
    @LocalServerPort int port;
    @Autowired JdbcClient jdbc;
    @Autowired RosterImportService importer;
    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void migrationImportQueriesAndHttpContract() throws Exception {
        assertThat(count("flyway_schema_history WHERE version = '1' AND success")).isEqualTo(1);

        var first = RosterImportInputTest.read(directory, 2027, "2026-11-13", 1, 660271L, "pitcher-1");
        var imported = importer.apply(first);
        assertThat(imported.status()).isEqualTo("IMPORTED");
        var repeated = importer.apply(first);
        assertThat(repeated.snapshotId()).isEqualTo(imported.snapshotId());
        assertThat(repeated.status()).isEqualTo("UNCHANGED");
        assertThat(count("roster_snapshot")).isEqualTo(1);
        assertThat(count("player")).isEqualTo(1);
        assertThat(count("player_asset")).isEqualTo(2);
        assertThat(count("roster_entry")).isEqualTo(2);
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO player (display_name, mlb_id) VALUES ('Duplicate', 660271)")
            .update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
            INSERT INTO player_asset (player_id, role) SELECT id, 'HITTER' FROM player WHERE mlb_id = 660271
            """).update()).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
            INSERT INTO season_team (season_id, league_id, team_id, display_name, legacy_slug)
            SELECT season_id, league_id, team_id, 'Duplicate', 'duplicate' FROM season_team LIMIT 1
            """).update()).isInstanceOf(DataIntegrityViolationException.class);

        importer.apply(RosterImportInputTest.read(directory, 2028, "2027-11-13", 1, 660271L, "pitcher-1"));
        assertThat(count("team")).isEqualTo(2);
        assertThat(count("season_team")).isEqualTo(4);
        assertThat(count("roster_snapshot")).isEqualTo(2);
        assertThatThrownBy(() -> jdbc.sql("""
            INSERT INTO roster_snapshot_team (snapshot_id, season_id, season_team_id, source_team_name)
            SELECT ?, s.id, t.id, t.display_name FROM season s JOIN season_team t ON t.season_id = s.id
            WHERE s.year = 2028 LIMIT 1
            """).param(imported.snapshotId()).update()).isInstanceOf(DataIntegrityViolationException.class);

        var conflicting = RosterImportInputTest.read(directory, 2027, "2026-11-15", 1, 123456L, "pitcher-1");
        assertThatThrownBy(() -> importer.apply(conflicting)).hasMessageContaining("Conflicting Fantrax asset");
        assertThat(count("roster_snapshot")).isEqualTo(2);
        assertThat(count("roster_entry")).isEqualTo(4);

        importer.apply(RosterImportInputTest.read(directory, 2027, "2026-11-16", 1, 660271L, "pitcher-1"));
        assertThat(count("roster_snapshot")).isEqualTo(3);
        assertThat(get("/api/health", 200)).contains("\"UP\"");
        assertThat(get("/actuator/health/database", 200)).contains("\"UP\"").doesNotContain("PostgreSQL");
        assertThat(json.readTree(get("/api/v1/leagues", 200)).size()).isEqualTo(1);
        assertThat(json.readTree(get("/api/v1/seasons?league=uti&season=2027", 200)).get(0)
            .get("sourceLeagueId").asText()).isEqualTo("league-2027");
        var players = json.readTree(get("/api/v1/players?query=ohtani", 200));
        assertThat(players.get("total").asInt()).isEqualTo(1);
        assertThat(players.get("players").get(0).get("assets").size()).isEqualTo(2);
        assertThat(json.readTree(get("/api/v1/players?query=%25", 200)).get("total").asInt()).isZero();

        var teams = json.readTree(get("/api/v1/teams?season=2027&league=uti", 200));
        assertThat(teams.size()).isEqualTo(2);
        String a = "/api/v1/teams/" + teams.get(0).get("id").asText() + "/roster";
        String b = "/api/v1/teams/" + teams.get(1).get("id").asText() + "/roster";
        var hitter = json.readTree(get(a, 200)).get("entries").get(0);
        var pitcher = json.readTree(get(b, 200)).get("entries").get(0);
        assertThat(hitter.get("role").asText()).isEqualTo("HITTER");
        assertThat(pitcher.get("role").asText()).isEqualTo("PITCHER");
        assertThat(hitter.get("playerId").asText()).isEqualTo(pitcher.get("playerId").asText());
        assertThat(hitter.get("assetId").asText()).isNotEqualTo(pitcher.get("assetId").asText());
        assertThat(get(a + "?asOf=2026-11-13", 200)).contains(imported.snapshotId().toString());
        assertThat(get(a, 200)).contains("2026-11-16");
        assertThat(get(a + "?asOf=2026-11-12", 404)).contains("Roster observation not found");
        assertThat(get(a + "?season=2028", 404)).contains("Season team not found");
        get("/api/v1/teams", 400);
        get("/api/v1/players?size=0", 400);

        // Concurrent application must publish exactly one snapshot for the same source observation.
        var input = RosterImportInputTest.read(directory, 2027, "2026-11-17", 1, 660271L, "pitcher-1");
        var versioned = timed(input);
        var gate = new CyclicBarrier(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var submit = (java.util.concurrent.Callable<RosterImportService.Summary>) () -> {
                gate.await(10, TimeUnit.SECONDS);
                return importer.apply(versioned);
            };
            var left = workers.submit(submit);
            var right = workers.submit(submit);
            var firstResult = left.get(20, TimeUnit.SECONDS);
            var secondResult = right.get(20, TimeUnit.SECONDS);
            assertThat(java.util.List.of(firstResult.status(), secondResult.status()))
                .containsExactlyInAnyOrder("IMPORTED", "UNCHANGED");
            assertThat(firstResult.snapshotId()).isEqualTo(secondResult.snapshotId());
        }
        assertThat(count("roster_snapshot")).isEqualTo(4);
        assertThat(get(a, 200)).contains("2026-11-17");

        // A timestamped observation in the next season keeps franchises and player assets.
        importer.apply(timed(RosterImportInputTest.read(directory, 2028, "2027-11-14", 1, 660271L, "pitcher-1")));
        assertThat(count("team")).isEqualTo(2);
        assertThat(count("season_team")).isEqualTo(4);
        assertThat(count("player_asset")).isEqualTo(2);
        assertThat(count("roster_snapshot")).isEqualTo(5);
        assertThat(get(a, 200)).contains("2026-11-17");
    }

    private RosterImportInput timed(RosterImportInput input) {
        return new RosterImportInput(input.manifest(), input.observedOn(),
            Instant.parse(input.observedOn() + "T12:00:00Z"), input.sourceReference(),
            input.contentHash(), input.teams(), input.unresolved());
    }

    private int count(String from) {
        return jdbc.sql("SELECT count(*) FROM " + from).query(Integer.class).single();
    }

    private String get(String path, int status) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        var result = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as("%s %s", path, result.body()).isEqualTo(status);
        return result.body();
    }
}
