package com.uti.fantasybaseball.importing;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Adapts the provider export to the existing validated roster input. */
record FantraxRosterExport(ObjectNode roster, RosterImportInput.Manifest manifest, Instant observedAt) {
    static FantraxRosterExport read(JsonNode export, RosterImportInput.Manifest manifest, JsonMapper json) {
        require("fantrax-rosters".equals(export.path("format").asText()) &&
            export.path("version").isIntegralNumber() && export.path("version").asInt() == 1,
            "Unsupported Fantrax roster export");
        require(export.path("season").isIntegralNumber() && export.path("season").asInt() == manifest.season()
            && manifest.fantraxLeagueId().equals(export.path("leagueId").asText()), "Fantrax league or season mismatch");
        require(export.path("observedAt").isTextual(), "Fantrax observation time is required");
        Instant observedAt = Instant.parse(export.path("observedAt").asText());
        require(!observedAt.isAfter(Instant.now().plusSeconds(300)), "Fantrax observation is in the future");

        var crosswalk = new HashMap<String, String>();
        manifest.teams().forEach((name, team) -> {
            require(team != null && providerId(team.fantraxTeamId())
                && crosswalk.putIfAbsent(team.fantraxTeamId(), name) == null, "Verified team IDs are required in the sync manifest");
        });
        var exportTeams = export.path("teams");
        require(exportTeams.isArray() && exportTeams.size() == crosswalk.size(), "Fantrax team coverage differs from the manifest");
        var mapped = new HashMap<String, RosterImportInput.TeamMapping>();
        var identifiers = new HashMap<String, String>();
        var roster = json.createObjectNode();
        roster.put("updated", observedAt.atZone(ZoneOffset.UTC).toLocalDate().toString());
        var teams = roster.putObject("teams");
        for (var team : exportTeams) {
            String teamId = team.path("teamId").asText();
            String name = crosswalk.get(teamId);
            require(name != null && !mapped.containsKey(name), "Unknown or duplicate Fantrax team ID");
            var mapping = manifest.teams().get(name);
            var entries = team.path("entries");
            require(entries.isArray() && entries.size() >= 30, "Unexpectedly short roster for " + name);
            mapped.put(name, new RosterImportInput.TeamMapping(mapping.franchise(), mapping.legacySlug(), teamId, entries.size()));
            var rows = teams.putArray(name);
            for (var entry : entries) {
                require(entry.path("name").isTextual() && entry.path("fantraxId").isTextual()
                    && providerId(entry.path("fantraxId").asText()), "Invalid Fantrax asset for " + name);
                String key = name + "/" + entry.path("name").asText();
                require(identifiers.putIfAbsent(key, entry.path("fantraxId").asText()) == null,
                    "Ambiguous roster display name: " + key);
                var row = rows.addArray();
                for (String field : new String[]{"slot", "status", "name", "mlbTeam", "position"}) {
                    require(entry.path(field).isTextual(), "Invalid Fantrax roster field: " + field);
                    row.add(entry.path(field).asText());
                }
                JsonNode mlbId = entry.path("mlbId");
                require(mlbId.isNull() || mlbId.isIntegralNumber(), "Invalid Fantrax export MLB ID");
                row.add(mlbId);
            }
        }
        return new FantraxRosterExport(roster, new RosterImportInput.Manifest(manifest.league(), manifest.leagueName(),
            manifest.season(), manifest.seasonStatus(), manifest.fantraxLeagueId(), Map.copyOf(mapped), Map.copyOf(identifiers)), observedAt);
    }

    private static boolean providerId(String value) {
        return value != null && value.matches("[a-zA-Z0-9]{1,100}");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
