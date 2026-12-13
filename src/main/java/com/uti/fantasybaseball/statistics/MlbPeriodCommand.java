package com.uti.fantasybaseball.statistics;

import com.uti.fantasybaseball.FantasybaseballApplication;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

public final class MlbPeriodCommand {
    private MlbPeriodCommand() {}

    public static void run(String[] args) throws IOException {
        if (args.length != 3 || !Set.of("--dry-run", "--apply").contains(args[2])) {
            throw new IllegalArgumentException("Usage: import-mlb-periods <export.json> <--dry-run|--apply>");
        }
        var json = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
        var path = Path.of(args[1]);
        if (Files.size(path) > 60_000_000) throw new IllegalArgumentException("Period export exceeds 60 MB");
        var document = json.readTree(path);
        boolean dryRun = "--dry-run".equals(args[2]);
        var app = new SpringApplication(FantasybaseballApplication.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        try (var context = app.run()) {
            var transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            var receipt = transaction.execute(status -> {
                var result = context.getBean(MlbPeriodImport.class).apply(document);
                if (dryRun) status.setRollbackOnly();
                return result;
            });
            if (dryRun) System.out.println("Dry run passed; period changes rolled back.");
            System.out.println(json.writeValueAsString(receipt));
        }
    }
}
