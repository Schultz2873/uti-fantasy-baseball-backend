package com.uti.fantasybaseball.importing;

import com.uti.fantasybaseball.FantasybaseballApplication;
import java.io.IOException;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import tools.jackson.databind.json.JsonMapper;

public final class RosterImportCommand {
    private RosterImportCommand() {}

    public static void run(String[] args) throws IOException {
        if (args.length != 4 || !("--dry-run".equals(args[3]) || "--apply".equals(args[3]))) {
            throw new IllegalArgumentException("Usage: import-rosters <rosters.js> <manifest.json> <--dry-run|--apply>");
        }
        var input = RosterImportInput.read(Path.of(args[1]), Path.of(args[2]));
        if ("--dry-run".equals(args[3]) || !input.unresolved().isEmpty()) {
            String status = input.unresolved().isEmpty() ? "VALID" : "UNRESOLVED";
            print(RosterImportService.Summary.of(status, input, null));
            if (!input.unresolved().isEmpty()) {
                throw new IllegalArgumentException("Resolve the reported identities before importing");
            }
            return;
        }

        var application = new SpringApplication(FantasybaseballApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        try (var context = application.run()) {
            print(context.getBean(RosterImportService.class).apply(input));
        }
    }

    private static void print(RosterImportService.Summary summary) {
        System.out.println(JsonMapper.builder().build().writerWithDefaultPrettyPrinter().writeValueAsString(summary));
    }
}
