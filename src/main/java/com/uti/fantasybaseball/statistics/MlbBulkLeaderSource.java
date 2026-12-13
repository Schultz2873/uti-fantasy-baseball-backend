package com.uti.fantasybaseball.statistics;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class MlbBulkLeaderSource {
    private static final String ENDPOINT = "https://statsapi.mlb.com/api/v1/stats";
    private static final int LIMIT = 5000;
    private static final Map<Integer, String> CLUBS = Map.ofEntries(
        Map.entry(108, "LAA"), Map.entry(109, "AZ"), Map.entry(110, "BAL"), Map.entry(111, "BOS"),
        Map.entry(112, "CHC"), Map.entry(113, "CIN"), Map.entry(114, "CLE"), Map.entry(115, "COL"),
        Map.entry(116, "DET"), Map.entry(117, "HOU"), Map.entry(118, "KC"), Map.entry(119, "LAD"),
        Map.entry(120, "WSH"), Map.entry(121, "NYM"), Map.entry(133, "ATH"), Map.entry(134, "PIT"),
        Map.entry(135, "SD"), Map.entry(136, "SEA"), Map.entry(137, "SF"), Map.entry(138, "STL"),
        Map.entry(139, "TB"), Map.entry(140, "TEX"), Map.entry(141, "TOR"), Map.entry(142, "MIN"),
        Map.entry(143, "PHI"), Map.entry(144, "ATL"), Map.entry(145, "CWS"), Map.entry(146, "MIA"),
        Map.entry(147, "NYY"), Map.entry(158, "MIL"));
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final JsonMapper json = JsonMapper.builder().build();

    List<CategoryLeaders.Winner> read(int season) {
        var batting = fetch(season, "hitting");
        var pitching = fetch(season, "pitching");
        return CompletableFuture.allOf(batting, pitching)
            .thenApply(ignored -> rank(season, batting.join(), pitching.join())).join();
    }

    private CompletableFuture<JsonNode> fetch(int season, String group) {
        var uri = URI.create(ENDPOINT + "?stats=season&group=" + group + "&playerPool=all&sportIds=1"
            + "&gameType=R&season=" + season + "&limit=" + LIMIT);
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(4))
            .header("User-Agent", "UTI-Fantasy-Baseball/1.0").GET().build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(reply -> {
            require(reply.statusCode() == 200, "MLB response unavailable");
            return json.readTree(reply.body());
        });
    }

    static List<CategoryLeaders.Winner> rank(int season, JsonNode batting, JsonNode pitching) {
        var candidates = new ArrayList<CategoryLeaders.Winner>();
        collect(season, batting, "hitting", candidates);
        collect(season, pitching, "pitching", candidates);
        return CategoryLeaders.LABELS.stream().flatMap(label -> {
            var matching = candidates.stream().filter(winner -> label.equals(winner.label())).toList();
            var values = matching.stream().mapToInt(CategoryLeaders.Winner::value);
            var best = switch (label) {
                case "ERA", "WHIP", "BAA" -> values.min();
                default -> values.max();
            };
            return matching.stream().filter(winner -> winner.value() == best.orElseThrow());
        }).toList();
    }

    private static void collect(int season, JsonNode payload, String group, List<CategoryLeaders.Winner> result) {
        var blocks = payload.path("stats");
        require(blocks.isArray() && blocks.size() == 1, "Unexpected MLB statistics block count");
        var block = blocks.get(0);
        require(group.equals(block.path("group").path("displayName").asText()) &&
            "season".equals(block.path("type").path("displayName").asText()), "Unexpected MLB statistics group");
        var splits = block.path("splits");
        require(splits.isArray() && !splits.isEmpty() && splits.size() < LIMIT &&
            block.path("totalSplits").isIntegralNumber() &&
            block.path("totalSplits").asInt() == splits.size(), "Incomplete MLB season feed");
        var ids = new HashSet<Long>();
        for (var split : splits) {
            var player = split.path("player");
            var playerId = player.path("id");
            long id = playerId.asLong();
            String name = player.path("fullName").asText();
            var team = split.path("team");
            int club = team.path("id").asInt();
            String clubName = team.path("name").asText();
            var stat = split.path("stat");
            require(String.valueOf(season).equals(split.path("season").asText()) &&
                playerId.isIntegralNumber() && id > 0 && ids.add(id) && !name.isBlank() && !clubName.isBlank() &&
                CLUBS.containsKey(club) && stat.isObject(), "Invalid MLB player, club or season");
            var entry = new Entry(id, name, club, clubName);
            if ("hitting".equals(group)) {
                entry.add(result, "R", count(stat, "runs"));
                entry.add(result, "HR", count(stat, "homeRuns"));
                entry.add(result, "RBI", count(stat, "rbi"));
                entry.add(result, "NSB", net(stat, "stolenBases", "caughtStealing"));
                entry.add(result, "TB", count(stat, "totalBases"));
                entry.add(result, "BB", count(stat, "baseOnBalls"));
                if (atLeast(count(stat, "atBats"), 100)) entry.add(result, "AVG", rate(stat, "avg", 3));
            } else {
                entry.add(result, "K", count(stat, "strikeOuts"));
                entry.add(result, "SV+H", net(stat, "saves", "holds", "blownSaves"));
                if (outs(stat) >= 120) {
                    entry.add(result, "ERA", rate(stat, "era", 2));
                    entry.add(result, "WHIP", rate(stat, "whip", 3));
                    entry.add(result, "BAA", rate(stat, "avg", 3));
                }
            }
        }
        var needed = "hitting".equals(group) ? List.of("R", "HR", "RBI", "NSB", "TB", "BB") : List.of("K", "SV+H");
        require(needed.stream().allMatch(label -> result.stream().anyMatch(w -> label.equals(w.label()))),
            "Missing MLB counting categories");
    }

    private static boolean atLeast(Integer value, int threshold) {
        return value != null && value >= threshold;
    }

    private static Integer count(JsonNode stat, String key) {
        var value = stat.path(key);
        if (value.isMissingNode() || value.isNull()) return null;
        require(value.isIntegralNumber() && value.canConvertToInt() && value.asInt() >= 0, "Invalid MLB counting statistic");
        return value.asInt();
    }

    private static Integer net(JsonNode stat, String... keys) {
        int total = 0;
        for (int index = 0; index < keys.length; index++) {
            var value = count(stat, keys[index]);
            if (value == null) return null;
            total += index == keys.length - 1 ? -value : value;
        }
        return total;
    }

    private static int outs(JsonNode stat) {
        String innings = stat.path("inningsPitched").asText();
        require(innings.matches("\\d+\\.[012]"), "Invalid MLB innings");
        var parts = innings.split("\\.");
        return Math.addExact(Math.multiplyExact(Integer.parseInt(parts[0]), 3), Integer.parseInt(parts[1]));
    }

    private static Integer rate(JsonNode stat, String key, int scale) {
        String value = stat.path(key).asText();
        if (value.isEmpty() || value.equals("-.--") || value.equals("-.---")) return null;
        require(value.matches("\\d*\\.\\d+"), "Invalid MLB rate");
        return new BigDecimal(value).movePointRight(scale).intValueExact();
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }

    private record Entry(long id, String name, int club, String clubName) {
        void add(List<CategoryLeaders.Winner> result, String label, Integer value) {
            if (value != null) result.add(new CategoryLeaders.Winner(label, value, id, name, club, clubName, CLUBS.get(club), null));
        }
    }
}
