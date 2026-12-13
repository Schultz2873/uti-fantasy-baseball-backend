package com.uti.fantasybaseball.statistics;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.function.IntFunction;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
class CategoryLeadersOnDemand {
    private static final Duration RETRY_DELAY = Duration.ofSeconds(30);
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(CategoryLeadersOnDemand.class);
    private final boolean enabled;
    private final CategoryLeaders stored;
    private final Cache cache;

    CategoryLeadersOnDemand(CategoryLeaders stored, MlbBulkLeaderSource source,
            @Value("${uti.mlb.on-demand-category-leaders:false}") boolean enabled,
            @Value("${uti.mlb.category-leaders-ttl:PT5M}") Duration ttl) {
        this.enabled = enabled;
        this.stored = stored;
        this.cache = new Cache(Clock.systemUTC(), ttl, source::read);
    }

    CategoryLeaders.Response read(int season, boolean onDemand) {
        if (!enabled || !onDemand || season != Instant.now().atOffset(ZoneOffset.UTC).getYear()) {
            return stored.read(season);
        }
        var result = cache.get(season);
        if (result != null && !result.stale()) return response(season, result);
        var fallback = stored.read(season);
        if (result != null && (fallback.observation() == null ||
                !fallback.observation().observedAt().toInstant().isAfter(result.snapshot().at()))) {
            return response(season, result);
        }
        return new CategoryLeaders.Response(season, fallback.observation(), fallback.roster(), fallback.leaders(),
            new CategoryLeaders.Freshness("stored", fallback.observation() == null ? null : fallback.observation().observedAt(), true));
    }

    private CategoryLeaders.Response response(int season, Cached result) {
        var snapshot = result.snapshot();
        var observed = snapshot.at().atOffset(ZoneOffset.UTC);
        return stored.withOwners(season, new CategoryLeaders.Observation(snapshot.id(), "MLB_STATS_API", observed),
            snapshot.winners(), new CategoryLeaders.Freshness("on-demand", observed, result.stale()));
    }

    record Snapshot(UUID id, Instant at, List<CategoryLeaders.Winner> winners) {}
    record Cached(Snapshot snapshot, boolean stale) {}

    // One active MLB season per API instance. The synchronized miss path coalesces
    // callers and keeps failures from causing another round of upstream requests.
    static final class Cache {
        private final Clock clock;
        private final Duration ttl;
        private final IntFunction<List<CategoryLeaders.Winner>> fetch;
        private int season;
        private Snapshot snapshot;
        private Instant retryAt = Instant.MIN;

        Cache(Clock clock, Duration ttl, IntFunction<List<CategoryLeaders.Winner>> fetch) {
            if (ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("MLB cache TTL must be positive");
            this.clock = clock;
            this.ttl = ttl;
            this.fetch = fetch;
        }

        synchronized Cached get(int requestedSeason) {
            if (season != requestedSeason) {
                season = requestedSeason;
                snapshot = null;
                retryAt = Instant.MIN;
            }
            var now = clock.instant();
            if (snapshot != null && now.isBefore(snapshot.at().plus(ttl))) return new Cached(snapshot, false);
            if (!now.isBefore(retryAt)) {
                try {
                    snapshot = new Snapshot(UUID.randomUUID(), now, List.copyOf(fetch.apply(season)));
                    return new Cached(snapshot, false);
                } catch (RuntimeException error) {
                    retryAt = clock.instant().plus(RETRY_DELAY);
                    LOG.warn("MLB season refresh failed for {} ({})", season, error.getClass().getSimpleName());
                }
            }
            return snapshot == null ? null : new Cached(snapshot, true);
        }
    }
}
