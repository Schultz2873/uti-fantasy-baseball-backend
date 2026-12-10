package com.uti.fantasybaseball.statistics;

import com.uti.fantasybaseball.FantasybaseballApplication;
import java.io.IOException;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

public final class MlbStatisticsCommand {
    private MlbStatisticsCommand() {}

    public static void run(String[] args) throws IOException {
        if (args.length != 3 || !("--dry-run".equals(args[2]) || "--apply".equals(args[2]))) {
            throw new IllegalArgumentException("Usage: import-mlb-stats <season.json> <--dry-run|--apply>");
        }
        var input = MlbSeasonExport.read(Path.of(args[1]));
        boolean dryRun = "--dry-run".equals(args[2]);
        var app = new SpringApplication(FantasybaseballApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        try (var context = app.run()) {
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            var outcome = transaction.execute(status -> {
                var result = context.getBean(MlbStatisticsImport.class).apply(input);
                if (dryRun) status.setRollbackOnly();
                return result;
            });
            if (dryRun) System.out.println("Dry run passed; no statistics or player changes committed.");
            System.out.println(JsonMapper.builder().build().writeValueAsString(outcome));
        }
    }
}
