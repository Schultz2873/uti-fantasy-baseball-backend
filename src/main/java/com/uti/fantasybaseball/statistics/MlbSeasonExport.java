package com.uti.fantasybaseball.statistics;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

record MlbSeasonExport(int season, Instant observedAt, String hash, List<Row> batting, List<Row> pitching,
                       Map<Long, String> names) {
    private static final List<String> BATTING = List.of("gamesPlayed", "plateAppearances", "atBats", "hits", "runs", "homeRuns", "rbi", "stolenBases", "caughtStealing", "totalBases", "strikeOuts", "baseOnBalls");
    private static final List<String> PITCHING = List.of("gamesPitched", "gamesStarted", "atBats", "hits", "earnedRuns", "wins", "losses", "qualityStarts", "saves", "blownSaves", "strikeOuts", "baseOnBalls", "outs");

    static MlbSeasonExport read(Path file) throws IOException {
        var json = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
        JsonNode root = json.readTree(Files.readString(file));
        require(root != null && root.isObject() && root.path("version").isIntegralNumber()
            && root.path("version").asInt() == 1 && "MLB_STATS_API".equals(root.path("source").asText())
            && "R".equals(root.path("gameType").asText()), "Unsupported MLB season export");
        int season = integer(root.path("season"), "season");
        require(season >= 2000 && season <= Instant.now().atOffset(java.time.ZoneOffset.UTC).getYear(), "Invalid MLB season");
        require(root.path("observedAt").isTextual(), "Missing observation time");
        Instant observed = Instant.parse(root.path("observedAt").asText());
        require(!observed.isAfter(Instant.now().plusSeconds(300)), "Observation time is in the future");
        var names = new HashMap<Long, String>();
        var batting = rows(root.path("batting"), integer(root.path("battingCount"), "battingCount"), BATTING, names);
        var pitching = rows(root.path("pitching"), integer(root.path("pitchingCount"), "pitchingCount"), PITCHING, names);
        byte[] content = json.writeValueAsBytes(List.of(batting, pitching));
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
            return new MlbSeasonExport(season, observed, hash, batting, pitching, Map.copyOf(names));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private static List<Row> rows(JsonNode rows, int count, List<String> fields, Map<Long, String> names) {
        require(rows.isArray() && count > 0 && count <= 10000 && rows.size() == count,
            "Missing or inconsistent MLB group count");
        var seen = new HashSet<Long>();
        var result = new ArrayList<Row>();
        for (var node : rows) {
            var id = node.path("mlbId");
            require(id.isIntegralNumber() && id.canConvertToLong() && id.asLong() > 0 && seen.add(id.asLong()),
                "Invalid or duplicate MLB ID in statistics group");
            String name = node.path("name").asText();
            require(node.path("name").isTextual() && !name.isBlank() && name.length() <= 200, "Invalid MLB player name");
            String previous = names.putIfAbsent(id.asLong(), name);
            require(previous == null || previous.equals(name), "Conflicting names for a single MLB ID");
            List<Integer> values = new ArrayList<>(fields.size());
            for (String field : fields) {
                JsonNode stat = node.path(field);
                if (stat.isNull() && !"outs".equals(field)) values.add(null);
                else values.add(integer(stat, field));
            }
            result.add(new Row(id.asLong(), name, Collections.unmodifiableList(values)));
        }
        result.sort(Comparator.comparingLong(Row::mlbId));
        return List.copyOf(result);
    }

    private static int integer(JsonNode node, String field) {
        require(node.isIntegralNumber() && node.canConvertToInt() && node.asInt() >= 0, "Invalid statistic: " + field);
        return node.asInt();
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }

    record Row(long mlbId, String name, List<Integer> values) {}
}
