package com.uti.fantasybaseball.importing;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

record RosterImportInput(Manifest manifest, LocalDate observedOn, Instant observedAt, String sourceReference,
                         String contentHash, List<Team> teams, List<String> unresolved) {
    private static final Pattern ASSIGNMENT = Pattern.compile(
        "\\A(?:\\s*//[^\\r\\n]*(?:\\r?\\n|\\z))*\\s*window\\.UTI_ROSTERS\\s*=\\s*(\\{.*})\\s*;\\s*\\z",
        Pattern.DOTALL);
    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
    private static final Set<String> STATUSES = Set.of("ACTIVE", "RESERVE", "INJURED_RESERVE", "MINORS");
    private static final Set<String> PITCHING = Set.of("SP", "RP", "P");
    private static final Set<String> HITTING = Set.of("C", "1B", "2B", "3B", "SS", "LF", "CF", "RF",
        "OF", "DH", "UT", "UTIL", "MI", "CI");

    static RosterImportInput read(Path rosterFile, Path manifestFile) throws IOException {
        var json = JsonMapper.builder()
            .enable(tools.jackson.core.StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(tools.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
        var manifest = json.readValue(Files.readString(manifestFile), Manifest.class);
        require(manifest != null && isSlug(manifest.league()) && present(manifest.leagueName())
            && manifest.season() >= 1900 && manifest.season() <= 9999 && present(manifest.fantraxLeagueId())
            && present(manifest.seasonStatus()) && Set.of("PLANNED", "ACTIVE", "COMPLETED").contains(manifest.seasonStatus())
            && manifest.teams() != null && !manifest.teams().isEmpty(), "Invalid league, season or team manifest");

        String source = Files.readString(rosterFile).replaceFirst("^\\uFEFF", "");
        Instant observedAt = null;
        JsonNode root;
        if (source.stripLeading().startsWith("{")) {
            var export = FantraxRosterExport.read(json.readTree(source), manifest, json);
            root = export.roster();
            manifest = export.manifest();
            observedAt = export.observedAt();
        } else {
            var assignment = ASSIGNMENT.matcher(source);
            require(assignment.matches(), "Expected a generated window.UTI_ROSTERS assignment containing JSON");
            root = json.readTree(assignment.group(1));
        }
        require(root.path("updated").isTextual(), "Roster observation date is required");
        var observedOn = LocalDate.parse(root.get("updated").asText());
        var sourceTeams = root.path("teams");
        require(sourceTeams.isObject() && sourceTeams.size() == manifest.teams().size(),
            "Incomplete snapshot: team count differs from the manifest");

        var teams = new ArrayList<Team>();
        var unresolved = new ArrayList<String>();
        var seenAssets = new HashSet<String>();
        var seenFantrax = new HashSet<String>();
        var seenFranchises = new HashSet<String>();
        var seenTeamSlugs = new HashSet<String>();
        var seenTeamIds = new HashSet<String>();
        var playerIds = manifest.fantraxPlayerIds() == null ? Map.<String, String>of() : manifest.fantraxPlayerIds();
        for (var mapping : new TreeMap<>(manifest.teams()).entrySet()) {
            var name = mapping.getKey();
            var team = mapping.getValue();
            var rows = sourceTeams.path(name);
            require(team != null && present(name) && isSlug(team.franchise()) && isSlug(team.legacySlug())
                && seenFranchises.add(team.franchise()) && seenTeamSlugs.add(team.legacySlug())
                && (team.fantraxTeamId() == null || present(team.fantraxTeamId()) && seenTeamIds.add(team.fantraxTeamId())),
                "Invalid or duplicate team mapping: " + name);
            require(rows.isArray() && team.expectedEntries() != null && team.expectedEntries() >= 0
                && rows.size() == team.expectedEntries(),
                "Incomplete snapshot: unexpected roster size for " + name);

            var entries = new ArrayList<Entry>();
            for (var row : rows) {
                var entry = entry(row, playerIds, unresolved, name);
                if (entry.mlbId() != null && entry.role() != null) {
                    require(seenAssets.add(entry.mlbId() + ":" + entry.role()), "Duplicate MLB asset: " + entry.name());
                }
                if (entry.fantraxId() != null) {
                    require(seenFantrax.add(entry.fantraxId()), "Duplicate Fantrax asset: " + entry.name());
                }
                entries.add(entry);
            }
            teams.add(new Team(name, team, List.copyOf(entries)));
        }
        require(teams.stream().anyMatch(team -> !team.entries().isEmpty()), "Snapshot has no roster entries");
        require(seenFantrax.size() == playerIds.size(), "Player ID mappings must refer to a unique roster row");

        // Include mappings and explicit IDs so corrections can produce a new observation.
        byte[] canonical = json.writeValueAsBytes(observedAt == null ? List.of(teams) : List.of(teams, observedAt.toString()));
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
            return new RosterImportInput(manifest, observedOn, observedAt, rosterFile.getFileName().toString(), hash,
                List.copyOf(teams), List.copyOf(unresolved));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static Entry entry(JsonNode row, Map<String, String> playerIds, List<String> unresolved, String team) {
        require(row.isArray() && (row.size() == 5 || row.size() == 6), "Invalid roster tuple for " + team);
        for (int i = 0; i < 5; i++) {
            require(row.get(i).isTextual() && ((i == 3 || i == 4) || present(row.get(i).asText())),
                "Invalid roster tuple field " + i + " for " + team);
        }
        String name = row.get(2).asText();
        String status = row.get(1).asText();
        String slot = row.get(0).asText();
        String position = row.get(4).asText();
        require(STATUSES.contains(status), "Unknown roster status for " + name + ": " + status);
        Long mlbId = mlbId(row.path(5), name);
        String fantraxId = playerIds.get(team + "/" + name);
        if (fantraxId != null) {
            require(present(fantraxId), "Blank Fantrax player ID for " + name);
        }
        String role = role(name, position.isBlank() ? slot : position);
        if (role == null || mlbId == null && fantraxId == null) {
            unresolved.add(team + "/" + name + (role == null ? ": unknown role" : ": no MLB or Fantrax ID"));
        }
        return new Entry(name, name.replaceFirst("-[PH]$", ""), role, mlbId, fantraxId, slot, status,
            row.get(3).asText(), position);
    }

    private static Long mlbId(JsonNode node, String name) {
        if (node.isMissingNode() || node.isNull()) {
            return null;
        }
        require(node.isIntegralNumber() || node.isTextual(), "Invalid MLB ID for " + name);
        String value = node.asText();
        require(value.matches("[1-9][0-9]{0,17}"), "Invalid MLB ID for " + name);
        return Long.valueOf(value);
    }

    private static String role(String name, String position) {
        if (name.endsWith("-P") || !name.endsWith("-H") && PITCHING.contains(position)) {
            return "PITCHER";
        }
        if (name.endsWith("-H") || HITTING.contains(position)) {
            return "HITTER";
        }
        return null;
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private static boolean isSlug(String value) {
        return value != null && SLUG.matcher(value).matches();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }

    record Manifest(String league, String leagueName, int season, String seasonStatus, String fantraxLeagueId,
                    Map<String, TeamMapping> teams, Map<String, String> fantraxPlayerIds) {}
    record TeamMapping(String franchise, String legacySlug, String fantraxTeamId, Integer expectedEntries) {}
    record Team(String name, TeamMapping mapping, List<Entry> entries) {}
    record Entry(String name, String playerName, String role, Long mlbId, String fantraxId,
                 String slot, String status, String mlbTeam, String position) {}
}
