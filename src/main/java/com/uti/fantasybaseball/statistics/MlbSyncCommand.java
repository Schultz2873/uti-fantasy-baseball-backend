package com.uti.fantasybaseball.statistics;

import com.uti.fantasybaseball.FantasybaseballApplication;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class MlbSyncCommand {
    private static final int JOB_LOCK = 1946250812;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Map<Integer, String> LEAGUES = Map.of(2026, "6cjtuqcvmicf87yd", 2027, "oiz2eqh6mvnrbhzy");

    private final ConfigurableApplicationContext context;
    private final JdbcClient jdbc;
    private final boolean dryRun;
    private final LocalDate today = LocalDate.now(ZoneOffset.UTC);
    private final Map<String, Object> detail = new LinkedHashMap<>();
    private final long started = System.nanoTime();
    private final int season;

    private MlbSyncCommand(ConfigurableApplicationContext context, boolean dryRun) {
        this.context = context;
        this.jdbc = context.getBean(JdbcClient.class);
        this.dryRun = dryRun;
        int defaultSeason = today.getYear() - (today.getMonthValue() < 3 ? 1 : 0);
        this.season = number("MLB_SYNC_SEASON", defaultSeason, 2000, 2100);
        detail.put("event", "mlb_sync");
        detail.put("season", season);
        detail.put("mode", dryRun ? "DRY_RUN" : "APPLY");
        detail.put("trigger", setting("MLB_SYNC_TRIGGER", "manual"));
        detail.put("exporterRef", setting("MLB_SYNC_EXPORTER_REF", "local"));
        detail.put("release", setting("RAILWAY_GIT_COMMIT_SHA", "local"));
    }

    public static void run(String[] args) {
        if (args.length != 2 || !("--dry-run".equals(args[1]) || "--apply".equals(args[1]))) {
            throw new IllegalArgumentException("Usage: sync-mlb <--dry-run|--apply>");
        }
        var app = new SpringApplication(FantasybaseballApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        try (var context = app.run("--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=validate")) {
            new MlbSyncCommand(context, "--dry-run".equals(args[1])).execute();
        } catch (SQLException | IOException error) {
            throw new IllegalStateException("MLB worker could not complete its local operation", error);
        }
    }

    private void execute() throws SQLException, IOException {
        if (!LEAGUES.containsKey(season) || season > today.getYear() + 1) {
            log("SKIPPED_UNCONFIGURED_SEASON");
            return;
        }
        var mode = setting("MLB_SYNC_CADENCE", "auto");
        if (!java.util.Set.of("auto", "weekly", "always", "off").contains(mode)) {
            throw new IllegalArgumentException("Invalid MLB_SYNC_CADENCE");
        }
        boolean weekly = mode.equals("weekly") || mode.equals("auto") &&
            (today.getMonthValue() < 3 || today.getMonthValue() > 10);
        if (mode.equals("off") || weekly && today.getDayOfWeek() != DayOfWeek.WEDNESDAY) {
            log("SKIPPED_CADENCE");
            return;
        }
        verifySchema();
        try (var session = context.getBean(DataSource.class).getConnection()) {
            if (!advisory(session, "pg_try_advisory_lock")) {
                log("SKIPPED_OVERLAP");
                return;
            }
            try {
                runLocked(session, weekly);
            } finally {
                if (session.isValid(2)) advisory(session, "pg_advisory_unlock");
            }
        }
    }

    private void verifySchema() {
        var versions = jdbc.sql("""
            SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL ORDER BY installed_rank
            """).query(String.class).list();
        if (!versions.equals(java.util.List.of("1", "2", "3", "4", "5", "6"))) {
            throw new IllegalStateException("MLB worker requires the reviewed Flyway V6 history");
        }
    }

    private void runLocked(Connection session, boolean weekly) throws IOException {
        UUID runId = UUID.randomUUID();
        detail.put("runId", runId);
        if (!dryRun) {
            jdbc.sql("""
                UPDATE mlb_sync_run SET status = 'FAILED', finished_at = clock_timestamp(),
                    detail = detail || '{"error":"PREVIOUS_RUN_INTERRUPTED"}'::jsonb WHERE status = 'RUNNING'
                """).update();
            jdbc.sql("INSERT INTO mlb_sync_run (id, season, status, detail) VALUES (?, ?, 'RUNNING', CAST(? AS jsonb))")
                .params(runId, season, JSON.writeValueAsString(detail)).update();
        }
        String status = "FAILED";
        try {
            var directory = Files.createTempDirectory("uti-mlb-sync-");
            try {
                status = collectAndPublish(session, directory, weekly, runId);
            } finally {
                try (var files = Files.walk(directory)) {
                    for (var file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
                }
            }
        } finally {
            log(status);
            if (!dryRun) {
                jdbc.sql("""
                    UPDATE mlb_sync_run SET finished_at = clock_timestamp(), status = ?, detail = CAST(? AS jsonb)
                    WHERE id = ?
                    """).params(status, JSON.writeValueAsString(detail), runId).update();
            }
        }
        if ("FAILED".equals(status) || "PARTIAL".equals(status)) {
            throw new IllegalStateException("MLB worker reported " + status + "; see structured receipt");
        }
    }

    private String collectAndPublish(Connection session, Path dir, boolean weekly, UUID runId) {
        UUID revision = jdbc.sql("""
            SELECT id FROM mlb_period_revision WHERE season = ? ORDER BY observed_at DESC LIMIT 1
            """).param(season).query(UUID.class).optional().orElse(null);
        var output = dir.resolve("weeks.json");
        JsonNode delta = null;
        boolean weekOk = false, seasonOk = false, seasonAttempted = false, changed = false;
        try {
            var input = dir.resolve("checkpoint.json");
            JSON.writeValue(input.toFile(), checkpoint(revision, weekly));
            node(session, setting("MLB_SYNC_PERIOD_COLLECTOR", "scripts/collect-mlb-sync.mjs"),
                input.toString(), output.toString());
            var candidate = JSON.readTree(output.toFile());
            if (candidate.path("season").asInt() != season || !LEAGUES.get(season).equals(candidate.path("leagueId").asText())) {
                throw new IllegalArgumentException("Wrong fantasy season");
            }
            delta = candidate;
            detail.put("weeksMetrics", delta.path("metrics"));
            if (candidate.path("weeksError").isTextual()) {
                throw new IllegalStateException(candidate.path("weeksError").asText());
            }
            detail.put("weeksObservedAt", candidate.path("observedAt").asText());
            var result = publish(session, runId, "weeks",
                () -> context.getBean(MlbPeriodImport.class).applyDelta(candidate, revision));
            detail.put("weeks", result);
            weekOk = true;
            changed = "IMPORTED".equals(result.status());
        } catch (IOException | RuntimeException error) {
            detail.put("weeksError", failureCode(error));
        }
        try {
            if (!seasonDue() || delta == null || !seasonWindowOpen(delta.path("metrics"))) {
                detail.put("seasonCheck", "DEFERRED");
            } else {
                seasonAttempted = true;
                var totals = dir.resolve("season.json");
                var metrics = dir.resolve("season-metrics.json");
                try {
                    node(session, setting("MLB_SYNC_SEASON_COLLECTOR", "scripts/collect-mlb-season.mjs"),
                        setting("MLB_SYNC_SEASON_EXPORTER", "../uti-fantasy-recap/scripts/player-values/update-mlb-stat-values.mjs"),
                        Integer.toString(season), totals.toString(), metrics.toString(),
                        Integer.toString(number("MLB_SYNC_SEASON_BUDGET", 90, 33, 400)));
                } finally {
                    if (Files.exists(metrics)) detail.put("seasonMetrics", JSON.readTree(metrics.toFile()));
                }
                var export = MlbSeasonExport.read(totals);
                JsonNode scheduleMetrics = delta.path("metrics");
                detail.put("seasonObservedAt", export.observedAt().toString());
                var result = publish(session, runId, "seasonTotals", () -> {
                    verifySeasonCoverage(export, scheduleMetrics);
                    return context.getBean(MlbStatisticsImport.class).apply(export);
                });
                detail.put("seasonTotals", result);
                seasonOk = true;
                changed |= "IMPORTED".equals(result.status());
            }
        } catch (IOException | RuntimeException error) {
            seasonAttempted = true;
            detail.put("seasonError", failureCode(error));
        }
        if (!weekOk || (seasonAttempted && !seasonOk)) return weekOk || seasonOk ? "PARTIAL" : "FAILED";
        return changed ? "IMPORTED" : "UNCHANGED";
    }

    private boolean seasonWindowOpen(JsonNode metrics) {
        var next = metrics.path("nextScheduledStart");
        // The pinned V2 exporter requires non-empty club splits for all 30 clubs.
        return metrics.path("playedClubs").size() == 30 && !metrics.path("gamesInProgress").asBoolean()
            && (!next.isTextual() || Instant.parse(next.asText()).isAfter(
                Instant.now().plusSeconds(60L * number("MLB_SYNC_DEADLINE_MINUTES", 25, 1, 90))));
    }

    private boolean seasonDue() {
        if (dryRun || number("MLB_SYNC_FORCE_SEASON", 0, 0, 1) == 1) return true;
        int hours = number("MLB_SYNC_SEASON_REFRESH_HOURS", 24, 1, 168);
        // A 24-hour setting runs once per UTC date despite small cron/start-time differences.
        return !jdbc.sql("""
            SELECT EXISTS (SELECT 1 FROM mlb_sync_run WHERE season = :season AND jsonb_exists(detail, 'seasonTotals')
              AND finished_at >= CASE WHEN :hours = 24 THEN date_trunc('day', now(), 'UTC')
                  ELSE now() - make_interval(hours => :hours) END)
            """)
            .param("season", season).param("hours", hours).query(Boolean.class).single();
    }

    private void verifySeasonCoverage(MlbSeasonExport export, JsonNode metrics) {
        if (export.season() != season || export.coverage() == null || export.coverage().clubs().size() != 30) {
            throw new IllegalArgumentException("Incomplete MLB season export");
        }
        var expectedClubs = new HashSet<Integer>();
        if (metrics != null) metrics.path("playedClubs").forEach(club -> expectedClubs.add(club.asInt()));
        var prior = jdbc.sql("""
            SELECT batting_count, pitching_count FROM mlb_stat_observation
            WHERE season = ? AND export_version = 2 ORDER BY observed_at DESC LIMIT 1
            """).param(season).query((row, index) -> new int[]{row.getInt(1), row.getInt(2)}).optional();
        if (prior.filter(counts -> export.batting().size() < counts[0] || export.pitching().size() < counts[1]).isPresent()
            || !covers(export.coverage().batting(), expectedClubs) || !covers(export.coverage().pitching(), expectedClubs)) {
            throw new IllegalArgumentException("Reduced MLB player or club coverage requires review");
        }
    }

    private static boolean covers(Map<Long, MlbSeasonExport.Detail> group, HashSet<Integer> expectedClubs) {
        var covered = new HashSet<Integer>();
        group.values().forEach(row -> covered.addAll(row.clubIds()));
        return covered.containsAll(expectedClubs);
    }

    private Map<String, Object> checkpoint(UUID revision, boolean weekly) {
        var periods = jdbc.sql("""
            SELECT period_number, starts_at, ends_at, playoff FROM mlb_scoring_period
            WHERE revision_id = ? ORDER BY period_number
            """).param(revision).query((row, index) -> Map.of(
                "number", row.getInt(1), "startsAt", row.getTimestamp(2).toInstant().toString(),
                "endsAt", row.getTimestamp(3).toInstant().toString(), "playoff", row.getBoolean(4))).list();
        var games = jdbc.sql("""
            SELECT g.game_pk, g.official_date, g.starts_at, g.status, s.checked_at
            FROM mlb_period_game g LEFT JOIN mlb_game_sync_state s USING (season, game_pk)
            WHERE season = ? ORDER BY game_pk
            """).param(season).query((row, index) -> {
                var checked = row.getTimestamp(5);
                return Map.of("gamePk", row.getInt(1), "officialDate", row.getString(2),
                    "startsAt", row.getTimestamp(3).toInstant().toString(), "status", row.getString(4),
                    "checkedAt", checked == null ? "" : checked.toInstant().toString());
            }).list();
        boolean force = number("MLB_SYNC_FORCE_RECONCILE", 0, 0, 1) == 1;
        boolean sweep = force || (weekly || today.getDayOfWeek() == DayOfWeek.WEDNESDAY) && (dryRun || !jdbc.sql("""
            SELECT EXISTS (SELECT 1 FROM mlb_sync_run WHERE season = ?
                AND finished_at >= date_trunc('day', now(), 'UTC')
                AND jsonb_exists(detail, 'weeks') AND detail->>'reconciliation' = 'true')
            """).param(season).query(Boolean.class).single());
        detail.put("reconciliation", sweep);
        return Map.of("season", season, "leagueId", LEAGUES.get(season), "today", today.toString(),
            "periods", periods, "games", games, "lookbackDays", number("MLB_SYNC_LOOKBACK_DAYS", 2, 0, 14),
            "reconcileLimit", sweep ? number("MLB_SYNC_RECONCILE_LIMIT", 585, 0, 2500) : 0,
            "budget", number("MLB_SYNC_PERIOD_BUDGET", 700, 2, 2700),
            "scheduleOnly", season > today.getYear() || number("MLB_SYNC_SCHEDULE_ONLY", 0, 0, 1) == 1);
    }

    private <T> T publish(Connection session, UUID runId, String unit, Supplier<T> writer) {
        var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        return transaction.execute(status -> {
            checkSession(session);
            jdbc.sql("SET LOCAL lock_timeout = '15s'").update();
            jdbc.sql("SET LOCAL statement_timeout = '120s'").update();
            var result = writer.get();
            checkSession(session);
            if (dryRun) {
                status.setRollbackOnly();
            } else {
                jdbc.sql("UPDATE mlb_sync_run SET detail = detail || CAST(? AS jsonb) WHERE id = ?")
                    .params(JSON.writeValueAsString(Map.of(unit, result)), runId).update();
            }
            return result;
        });
    }

    private void node(Connection session, String... args) throws IOException {
        var command = new java.util.ArrayList<String>();
        command.add("node");
        command.addAll(java.util.List.of(args));
        var process = new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        long deadline = started + TimeUnit.MINUTES.toNanos(number("MLB_SYNC_DEADLINE_MINUTES", 25, 1, 90));
        try {
            while (!process.waitFor(2, TimeUnit.SECONDS)) {
                checkSession(session);
                if (System.nanoTime() >= deadline) throw new IllegalStateException("COLLECTION_TIMEOUT");
            }
            if (process.exitValue() != 0) throw new IllegalStateException("COLLECTOR_EXIT_" + process.exitValue());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("COLLECTION_INTERRUPTED", error);
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                process.onExit().join();
            }
        }
    }

    private static boolean advisory(Connection connection, String function) throws SQLException {
        try (var query = connection.prepareStatement("SELECT " + function + "(?)")) {
            query.setInt(1, JOB_LOCK);
            try (var row = query.executeQuery()) {
                return row.next() && row.getBoolean(1);
            }
        }
    }

    private static void checkSession(Connection connection) {
        try {
            if (connection.isValid(2)) return;
        } catch (SQLException error) {
            throw new IllegalStateException("JOB_LOCK_LOST", error);
        }
        throw new IllegalStateException("JOB_LOCK_LOST");
    }

    private static String failureCode(Exception error) {
        var message = error.getMessage();
        return message != null && message.matches("[A-Z0-9_]{1,50}") ? message : error.getClass().getSimpleName();
    }

    private void log(String status) {
        detail.put("status", status);
        detail.put("elapsedMs", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
        detail.put("jvmHeapUsedBytes", java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
        detail.put("finishedAt", Instant.now().toString());
        System.out.println(JSON.writeValueAsString(detail));
    }

    private static String setting(String key, String fallback) {
        return System.getenv().getOrDefault(key, fallback);
    }

    private static int number(String key, int fallback, int minimum, int maximum) {
        int number = Integer.parseInt(setting(key, Integer.toString(fallback)));
        if (number < minimum || number > maximum) throw new IllegalArgumentException("Invalid " + key);
        return number;
    }
}
