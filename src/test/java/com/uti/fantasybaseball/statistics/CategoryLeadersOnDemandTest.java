package com.uti.fantasybaseball.statistics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class CategoryLeadersOnDemandTest {
    @Test
    void sharesSuccessfulRefreshAndKeepsStaleDataWhenRefreshFails() throws Exception {
        var clock = new MutableClock();
        var fetches = new AtomicInteger();
        var cache = new CategoryLeadersOnDemand.Cache(clock, Duration.ofMinutes(5), season -> {
            if (fetches.incrementAndGet() == 2) throw new IllegalStateException("upstream unavailable");
            return List.of(new CategoryLeaders.Winner("HR", 10, 660271, "Shohei Ohtani",
                119, "Los Angeles Dodgers", "LAD", null));
        });
        var original = cache.get(2026);
        try (var threads = Executors.newFixedThreadPool(4)) {
            var requests = threads.invokeAll(java.util.Collections.nCopies(8, () -> cache.get(2026)));
            for (var result : requests) assertThat(result.get()).isEqualTo(original);
        }
        assertThat(fetches.get()).isEqualTo(1);
        clock.now = clock.now.plus(Duration.ofMinutes(5));
        assertThat(cache.get(2026)).isEqualTo(new CategoryLeadersOnDemand.Cached(original.snapshot(), true));
        assertThat(cache.get(2026).stale()).isTrue();
        assertThat(fetches.get()).isEqualTo(2);
        clock.now = clock.now.plusSeconds(30);
        assertThat(cache.get(2026).stale()).isFalse();
        assertThat(fetches.get()).isEqualTo(3);
    }

    @Test
    void rejectsTruncatedBulkDataAndPreservesTieOrderAndRateMinimums() {
        var json = JsonMapper.builder().build();
        var hitter = """
            {"season":"2026","player":{"id":%d,"fullName":"Player %d"},"team":{"id":119,"name":"Los Angeles Dodgers"},
             "stat":{"runs":1,"homeRuns":3,"rbi":2,"stolenBases":1,"caughtStealing":0,"atBats":99,
              "avg":".900","totalBases":4,"baseOnBalls":2}}
            """;
        var battingJson = """
            {"stats":[{"type":{"displayName":"season"},"group":{"displayName":"hitting"},
              "totalSplits":2,"splits":[%s,%s]}]}
            """.formatted(hitter.formatted(2, 2), hitter.formatted(1, 1));
        var pitching = json.readTree("""
            {"stats":[{"type":{"displayName":"season"},"group":{"displayName":"pitching"},
              "totalSplits":1,"splits":[{"season":"2026","player":{"id":1,"fullName":"Player 1"},
                "team":{"id":119,"name":"Los Angeles Dodgers"},"stat":{"strikeOuts":9,"saves":1,
                "holds":2,"blownSaves":1,"inningsPitched":"39.2","era":"0.00","whip":"0.900","avg":".200"}}]}]}
            """);
        var cards = CategoryLeaders.cards(MlbBulkLeaderSource.rank(2026, json.readTree(battingJson), pitching));
        assertThat(cards.get(1).players()).extracting(CategoryLeaders.LeaderPlayer::id).containsExactly(2L, 1L);
        assertThat(cards.get(4).value()).isEqualTo("N/A");
        assertThat(cards.get(5).value()).isEqualTo(2);
        assertThat(cards.get(7).value()).isEqualTo("N/A");
        assertThatThrownBy(() -> MlbBulkLeaderSource.rank(2026,
            json.readTree(battingJson.replace("\"totalSplits\":2", "\"totalSplits\":3")), pitching))
            .hasMessageContaining("Incomplete");
    }

    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-06-01T00:00:00Z");

        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
    }
}
