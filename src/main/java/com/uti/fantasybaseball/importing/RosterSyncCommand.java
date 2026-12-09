package com.uti.fantasybaseball.importing;

import com.uti.fantasybaseball.FantasybaseballApplication;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

public final class RosterSyncCommand {
    private RosterSyncCommand() {}

    public static void run(String[] args) {
        boolean fetchFailed = args.length == 2 && "--fetch-failed".equals(args[1]);
        boolean dryRun = args.length == 4 && "--dry-run".equals(args[3]);
        if (!fetchFailed && !dryRun && (args.length != 4 || !"--apply".equals(args[3]))) {
            throw new IllegalArgumentException("Usage: sync-rosters <export.json> <manifest.json> <--dry-run|--apply>");
        }

        var application = new SpringApplication(FantasybaseballApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        try (var context = application.run()) {
            var jdbc = context.getBean(JdbcClient.class);
            var tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            UUID run = dryRun ? null : jdbc.sql("INSERT INTO roster_sync_run (status, started_at) VALUES ('RUNNING', ?) RETURNING id")
                .param(startTime()).query(UUID.class).single();
            RosterImportInput input = null;
            try {
                if (fetchFailed) throw new SyncFailure("Fantrax or MLB roster export failed", List.of());
                try {
                    input = RosterImportInput.read(Path.of(args[1]), Path.of(args[2]));
                } catch (Exception invalid) {
                    // Parser exceptions may echo source content. Emit only a controlled message.
                    throw new SyncFailure("Invalid roster export or season manifest", List.of());
                }
                if (input.observedAt() == null) throw new SyncFailure("A versioned Fantrax export is required", List.of());
                if (!input.unresolved().isEmpty()) throw new SyncFailure("Roster identities require review", input.unresolved());

                var roster = input;
                var summary = tx.execute(status -> {
                    var result = context.getBean(RosterImportService.class).apply(roster);
                    if (dryRun) status.setRollbackOnly();
                    else finish(jdbc, run, result.status(), roster, result.snapshotId(), 0, null);
                    return result;
                });
                System.out.println(dryRun ? "Dry run passed; roster transaction rolled back." : "Roster synchronization completed.");
                System.out.println(JsonMapper.builder().build().writeValueAsString(summary));
            } catch (Exception failure) {
                List<String> identities = failure instanceof SyncFailure known ? known.identities
                    : failure instanceof RosterImportService.UnresolvedRosterAssets unresolved ? unresolved.identities : List.of();
                String message = failure instanceof SyncFailure known ? known.getMessage()
                    : failure instanceof RosterImportService.UnresolvedRosterAssets ? "Roster identities require review"
                    : failure instanceof IllegalArgumentException ? "Roster identity, chronology or completeness validation failed"
                    : "Roster database transaction failed";
                for (String identity : identities) System.err.println(sanitize(identity));
                if (!dryRun) finish(jdbc, run, "FAILED", input, null, identities.size(), message);
                throw new IllegalStateException(message);
            }
        }
    }

    private static void finish(JdbcClient jdbc, UUID run, String status, RosterImportInput input,
                               UUID snapshot, int unresolved, String message) {
        Integer players = snapshot == null ? null : jdbc.sql("""
            SELECT count(DISTINCT a.player_id) FROM roster_entry e JOIN player_asset a ON a.id = e.asset_id
            WHERE e.snapshot_id = ?
            """).param(snapshot).query(Integer.class).single();
        jdbc.sql("""
            UPDATE roster_sync_run SET finished_at = clock_timestamp(), source_observed_at = ?, status = ?,
                snapshot_id = ?, team_count = ?, entry_count = ?, player_count = ?, unresolved_count = ?, message = ?
            WHERE id = ?
            """).params(input == null || input.observedAt() == null ? null : input.observedAt().atOffset(ZoneOffset.UTC),
                status, snapshot, input == null ? null : input.teams().size(),
                input == null ? null : input.teams().stream().mapToInt(t -> t.entries().size()).sum(),
                players, unresolved, message, run).update();
    }

    private static OffsetDateTime startTime() {
        Instant now = Instant.now();
        String supplied = System.getenv("ROSTER_SYNC_STARTED_AT");
        if (supplied != null) {
            Instant started = Instant.parse(supplied);
            if (!started.isAfter(now) && started.isAfter(now.minusSeconds(1800))) return started.atOffset(ZoneOffset.UTC);
        }
        return now.atOffset(ZoneOffset.UTC);
    }

    private static String sanitize(String text) {
        String safe = text.replaceAll("[\\p{Cntrl}\\p{Cf}]", "?");
        return safe.substring(0, Math.min(safe.length(), 300));
    }

    private static final class SyncFailure extends IllegalArgumentException {
        private final List<String> identities;
        SyncFailure(String message, List<String> identities) {
            super(message);
            this.identities = identities;
        }
    }
}
