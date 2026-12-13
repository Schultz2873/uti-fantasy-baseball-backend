package com.uti.fantasybaseball.statistics;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

@Component
class MlbLivePeriodSource {
    private static final String MLB = "https://statsapi.mlb.com/api/v1/";
    private static final Set<String> FINALS = Set.of("Final", "Game Over", "Completed Early");
    private static final Set<String> UNPLAYED = Set.of("Postponed", "Cancelled", "Canceled", "Delayed Start");
    private static final int MAX_BOXES = 36;
    private static final long REFRESH_NANOS = Duration.ofSeconds(8).toNanos();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final JsonMapper json = JsonMapper.builder().build();

    record Game(int id, Instant start, boolean finalized) {}
    record Feed(ArrayNode games, int requests) {}

    Feed read(MlbPeriodLeaders.Period period, Set<Integer> published) {
        return read(period, published, this::get);
    }

    Feed read(MlbPeriodLeaders.Period period, Set<Integer> published,
            Function<String, CompletableFuture<JsonNode>> get) {
        var from = period.startsAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDate().minusDays(1);
        var to = period.endsAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDate().plusDays(1);
        long deadline = System.nanoTime() + REFRESH_NANOS;
        var schedule = get.apply("schedule?sportId=1&gameType=R&startDate=" + from + "&endDate=" + to)
            .orTimeout(deadline - System.nanoTime(), TimeUnit.NANOSECONDS).join();
        var games = games(schedule, period, published);
        require(games.size() <= MAX_BOXES, "Unpublished game budget exceeded");
        var result = json.createArrayNode();
        for (int start = 0; start < games.size(); start += 6) {
            require(System.nanoTime() < deadline, "MLB refresh deadline exceeded");
            var batch = games.subList(start, Math.min(start + 6, games.size()));
            var boxes = batch.stream().map(game -> get.apply("game/" + game.id() + "/boxscore")).toList();
            CompletableFuture.allOf(boxes.toArray(CompletableFuture[]::new))
                .orTimeout(deadline - System.nanoTime(), TimeUnit.NANOSECONDS).join();
            for (int i = 0; i < batch.size(); i++) {
                var game = batch.get(i);
                var facts = facts(boxes.get(i).join(), game.finalized());
                result.addObject().put("gamePk", game.id())
                    .put("startsAt", game.start().toString()).set("facts", facts);
            }
        }
        return new Feed(result, 1 + games.size());
    }

    private CompletableFuture<JsonNode> get(String path) {
        var request = HttpRequest.newBuilder(URI.create(MLB + path)).timeout(Duration.ofSeconds(3))
            .header("User-Agent", "UTI-Fantasy-Baseball/1.0").GET().build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(reply -> {
            require(reply.statusCode() == 200 && reply.body().length() <= 4_000_000, "MLB response unavailable");
            return json.readTree(reply.body());
        });
    }

    static List<Game> games(JsonNode schedule, MlbPeriodLeaders.Period period, Set<Integer> published) {
        var dates = schedule.path("dates");
        require(dates.isArray() && schedule.path("totalGames").isIntegralNumber(), "Incomplete MLB schedule");
        int count = 0;
        var selected = new LinkedHashMap<Integer, Game>();
        for (var date : dates) {
            var rows = date.path("games");
            require(rows.isArray(), "Missing games in MLB schedule");
            count += rows.size();
            for (var row : rows) {
                if (!"R".equals(row.path("gameType").asText()) || row.hasNonNull("resumedFromDate")
                    || !date.path("date").asText().equals(row.path("officialDate").asText())) continue;
                int id = row.path("gamePk").asInt();
                require(id > 0, "Invalid MLB game ID");
                if (published.contains(id)) continue;
                var start = Instant.parse(row.path("gameDate").asText());
                if (start.isBefore(period.startsAt().toInstant()) || !start.isBefore(period.endsAt().toInstant())) continue;
                var status = row.path("status");
                String detail = status.path("detailedState").asText();
                boolean finalized = FINALS.contains(detail);
                boolean started = "Live".equals(status.path("abstractGameState").asText()) || "Suspended".equals(detail);
                if (UNPLAYED.contains(detail) || (!finalized && !started)) continue;
                var game = new Game(id, start, finalized);
                var previous = selected.putIfAbsent(id, game);
                require(previous == null || previous.equals(game), "Conflicting MLB game attribution");
            }
        }
        require(count == schedule.path("totalGames").asInt(), "Incomplete MLB schedule");
        return new ArrayList<>(selected.values());
    }

    private ArrayNode facts(JsonNode box, boolean finalized) {
        var result = json.createArrayNode();
        var teams = box.path("teams");
        int priorClub = -1;
        for (var side : List.of("home", "away")) {
            var team = teams.path(side).path("team");
            int clubId = team.path("id").asInt();
            String club = MlbBulkLeaderSource.CLUBS.get(clubId);
            String clubName = team.path("name").asText();
            var players = teams.path(side).path("players");
            require(club != null && clubId != priorClub && !clubName.isBlank() && players.isObject()
                && players.size() > 0 && players.size() <= 100, "Incomplete MLB box score");
            priorClub = clubId;
            var ids = new java.util.HashSet<Long>();
            var seen = new java.util.HashSet<String>();
            for (var player : players) {
                var person = player.path("person");
                long id = person.path("id").asLong();
                String name = person.path("fullName").asText();
                require(id > 0 && ids.add(id) && !name.isBlank(), "Invalid MLB player identity");
                for (var group : List.of("batting", "pitching")) {
                    var stats = player.path("stats").path(group);
                    if (!stats.isObject() || stats.isEmpty()) continue;
                    seen.add(group);
                    boolean batting = "batting".equals(group);
                    var row = result.addObject().put("mlbId", id).put("name", name)
                        .put("role", batting ? "HITTER" : "PITCHER").put("clubId", clubId)
                        .put("club", club).put("clubName", clubName);
                    for (String field : batting ? MlbPeriodImport.BATTING_FIELDS : MlbPeriodImport.PITCHING_FIELDS) {
                        var value = stats.path(field);
                        require(value.isMissingNode() || value.isNull() ||
                            (value.isIntegralNumber() && value.canConvertToInt() && value.asInt() >= 0),
                            "Invalid MLB box score count");
                        if (value.isMissingNode() || value.isNull()) row.putNull(field);
                        else row.put(field, value.asInt());
                    }
                }
            }
            require(!seen.isEmpty() && (!finalized || seen.size() == 2), "Incomplete MLB box score statistics");
        }
        return result;
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }
}
