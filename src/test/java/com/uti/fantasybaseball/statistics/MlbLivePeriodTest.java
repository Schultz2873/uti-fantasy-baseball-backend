package com.uti.fantasybaseball.statistics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.json.JsonMapper;

class MlbLivePeriodTest {
    private static final Instant OPEN = Instant.parse("2026-03-26T00:05:00Z");
    private static final Instant END = Instant.parse("2026-04-06T20:10:00Z");
    private static final MlbPeriodLeaders.Period WINDOW = new MlbPeriodLeaders.Period(1,
        OPEN.atOffset(ZoneOffset.UTC), END.atOffset(ZoneOffset.UTC), false, true, 0, 5, 9);
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void selectsOriginalListingAndHandlesFinalsDoubleheadersPostponementsAndCutoffs() {
        var entries = json.createArrayNode();
        entries.add(game(1, "2026-03-26T00:04:59Z", "In Progress"));
        entries.add(game(2, "2026-03-26T00:05:00Z", "Suspended"));
        entries.add(game(2, "2026-03-26T17:05:00Z", "Final").put("resumedFromDate", "2026-03-25"));
        entries.add(game(3, "2026-03-26T22:05:00Z", "Final"));
        entries.add(game(4, "2026-03-26T22:05:00Z", "In Progress"));
        entries.add(game(5, "2026-03-26T22:05:00Z", "Postponed"));
        entries.add(game(6, "2026-04-06T20:10:00Z", "In Progress"));
        var schedule = json.createObjectNode().put("totalGames", entries.size());
        schedule.putArray("dates").addObject().put("date", "2026-03-25").set("games", entries);
        assertThat(MlbLivePeriodSource.games(schedule, WINDOW, Set.of(3)))
            .extracting(MlbLivePeriodSource.Game::id).containsExactly(2, 4);
        assertThat(MlbLivePeriodSource.games(schedule, WINDOW, Set.of()))
            .filteredOn(MlbLivePeriodSource.Game::finalized).extracting(MlbLivePeriodSource.Game::id).containsExactly(3);
        assertThat(WINDOW.active(OPEN)).isTrue();
        assertThat(WINDOW.active(END)).isFalse();
        schedule.put("totalGames", 8);
        assertThatThrownBy(() -> MlbLivePeriodSource.games(schedule, WINDOW, Set.of()))
            .hasMessage("Incomplete MLB schedule");
    }

    @Test
    void normalizesEarlyAndLateBoxScoreReplaysWithoutConvertingNullToZero() {
        var schedule = json.createObjectNode().put("totalGames", 1);
        schedule.putArray("dates").addObject().put("date", "2026-03-25").putArray("games")
            .add(game(823244, OPEN.toString(), "In Progress"));
        var box = json.createObjectNode();
        var teams = box.putObject("teams");
        for (var side : List.of("home", "away")) {
            var team = teams.putObject(side);
            team.putObject("team").put("id", side.equals("home") ? 137 : 147).put("name", side);
            var hitter = team.putObject("players").putObject("hitter");
            hitter.putObject("person").put("id", side.equals("home") ? 1 : 2).put("fullName", side + " hitter");
            hitter.putObject("stats").putObject("batting").put("hits", 0);
        }
        var source = new MlbLivePeriodSource();
        var early = source.read(WINDOW, Set.of(), uri -> CompletableFuture.completedFuture(
            uri.startsWith("schedule") ? schedule : box));
        assertThat(early.requests()).isEqualTo(2);
        assertThat(early.games().get(0).path("facts").get(0).path("hits").asInt()).isZero();
        assertThat(early.games().get(0).path("facts").get(0).path("homeRuns").isNull()).isTrue();
        ((tools.jackson.databind.node.ObjectNode) teams.path("home").path("players").path("hitter")
            .path("stats").path("batting")).put("hits", 2).put("homeRuns", 1);
        var late = source.read(WINDOW, Set.of(), uri -> CompletableFuture.completedFuture(
            uri.startsWith("schedule") ? schedule : box));
        assertThat(late.games().get(0).path("facts").get(0).path("hits").asInt()).isEqualTo(2);
        assertThat(source.read(WINDOW, Set.of(823244), uri -> CompletableFuture.completedFuture(schedule)).requests())
            .isEqualTo(1);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "PHASE6E3_REPLAY_DIR", matches = ".+")
    void replaysOfficialYankeesGiantsTimecodes() {
        var directory = Path.of(System.getenv("PHASE6E3_REPLAY_DIR"));
        var source = new MlbLivePeriodSource();
        var memory = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long before = memory.getCurrentThreadAllocatedBytes();
        var elapsed = System.nanoTime();
        var hits = new java.util.ArrayList<Integer>();
        int totalBytes = 0;
        for (int index = 0; index < 3; index++) {
            var recorded = json.readTree(directory.resolve("recorded-" + index + ".json").toFile());
            var schedule = json.createObjectNode().put("totalGames", 1);
            schedule.putArray("dates").addObject().put("date", "2026-03-25").putArray("games")
                .add(game(823244, OPEN.toString(), recorded.path("status").path("detailedState").asText()));
            var replayed = source.read(WINDOW, Set.of(), request -> CompletableFuture.completedFuture(
                request.startsWith("schedule") ? schedule : recorded.path("box")));
            assertThat(replayed.requests()).isEqualTo(2);
            int hitsInGame = 0;
            for (var fact : replayed.games().get(0).path("facts")) {
                if ("HITTER".equals(fact.path("role").asText())) hitsInGame += fact.path("hits").asInt();
            }
            hits.add(hitsInGame);
            totalBytes += json.writeValueAsBytes(replayed.games()).length;
        }
        assertThat(hits).containsExactly(6, 11, 13);
        System.out.printf("Official replay: 3 box scores, %d normalized bytes, %.1f ms locally, %d thread bytes allocated%n",
            totalBytes, (System.nanoTime() - elapsed) / 1_000_000.0, memory.getCurrentThreadAllocatedBytes() - before);
    }

    @Test
    void coalescesMissesAndFallsBackWithRetryBackoff() throws Exception {
        var clock = new TestClock(OPEN);
        var cache = new MlbLivePeriodLeaders.Cache(clock, Duration.ofMinutes(5));
        var key = new MlbLivePeriodLeaders.Key(2026, 1, OPEN, END);
        var calls = new AtomicInteger();
        var started = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        var feed = new MlbLivePeriodSource.Feed(json.createArrayNode(), 1);
        try (var workers = Executors.newFixedThreadPool(8)) {
            var tasks = java.util.stream.IntStream.range(0, 8).mapToObj(index -> workers.submit(() ->
                cache.get(key, () -> {
                    calls.incrementAndGet();
                    started.countDown();
                    try {
                        finish.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(interrupted);
                    }
                    return feed;
                }))).toList();
            assertThat(started.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            finish.countDown();
            for (var task : tasks) assertThat(task.get().feed()).isSameAs(feed);
        }
        assertThat(calls).hasValue(1);
        clock.now = OPEN.plus(Duration.ofMinutes(5));
        var stale = cache.get(key, () -> { throw new IllegalStateException("Unavailable"); });
        assertThat(stale.feed()).isSameAs(feed);
        assertThat(stale.stale()).isTrue();
        assertThat(cache.get(key, () -> { throw new AssertionError("Retry fired during backoff"); })).isEqualTo(stale);
        clock.now = OPEN.plus(Duration.ofHours(2));
        assertThat(cache.get(key, () -> { throw new IllegalStateException("Unavailable"); }).feed()).isNull();
    }

    private tools.jackson.databind.node.ObjectNode game(int id, String start, String state) {
        var row = json.createObjectNode().put("gamePk", id).put("gameType", "R")
            .put("officialDate", "2026-03-25").put("gameDate", start);
        row.putObject("status").put("detailedState", state).put("abstractGameState", "Live");
        return row;
    }

    private static final class TestClock extends Clock {
        private Instant now;
        TestClock(Instant now) { this.now = now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
