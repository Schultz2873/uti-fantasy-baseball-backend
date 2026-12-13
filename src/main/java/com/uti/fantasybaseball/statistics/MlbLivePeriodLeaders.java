package com.uti.fantasybaseball.statistics;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.function.Supplier;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
class MlbLivePeriodLeaders {
    private final MlbPeriodLeaders stored;
    private final MlbLivePeriodSource source;
    private final boolean enabled;
    private final Clock clock = Clock.systemUTC();
    private final Cache cache;

    MlbLivePeriodLeaders(MlbPeriodLeaders stored, MlbLivePeriodSource source,
            @Value("${uti.mlb.live-period-leaders:false}") boolean enabled,
            @Value("${uti.mlb.live-period-leaders-ttl:PT5M}") Duration ttl) {
        this.stored = stored;
        this.source = source;
        this.enabled = enabled;
        this.cache = new Cache(clock, ttl);
    }

    MlbPeriodLeaders.Response read(int season, int number, boolean onDemand) {
        if (!enabled || !onDemand) return stored.leaders(season, number);
        var now = clock.instant();
        var period = stored.schedule(season).periods().stream()
            .filter(window -> window.number() == number && window.active(now)).findFirst();
        if (period.isEmpty()) return stored.leaders(season, number);
        var window = period.get();
        var result = cache.get(new Key(season, number, window.startsAt().toInstant(), window.endsAt().toInstant()),
            () -> {
                if (!window.active(clock.instant())) throw new IllegalStateException("Fantasy period ended");
                return source.read(window, stored.published(season, window));
            });
        return stored.overlay(season, window, clock.instant(), result.feed(),
            result.checkedAt() == null ? null : result.checkedAt().atOffset(ZoneOffset.UTC), result.stale());
    }

    record Key(int season, int period, Instant startsAt, Instant endsAt) {}
    record Cached(MlbLivePeriodSource.Feed feed, Instant checkedAt, boolean stale) {}

    static final class Cache {
        private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(Cache.class);
        private static final Duration RETRY_DELAY = Duration.ofSeconds(30);
        private static final Duration MAX_STALE = Duration.ofHours(2);
        private final Clock clock;
        private final Duration ttl;
        private Key key;
        private Cached snapshot;
        private Instant retryAt = Instant.MIN;

        Cache(Clock clock, Duration ttl) {
            if (ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("Live period cache TTL must be positive");
            this.clock = clock;
            this.ttl = ttl;
        }

        synchronized Cached get(Key requested, Supplier<MlbLivePeriodSource.Feed> fetch) {
            if (!requested.equals(key)) {
                key = requested;
                snapshot = null;
                retryAt = Instant.MIN;
            }
            var now = clock.instant();
            if (snapshot != null && now.isBefore(snapshot.checkedAt().plus(ttl))) return snapshot;
            if (!now.isBefore(retryAt)) {
                long started = System.nanoTime();
                try {
                    var feed = fetch.get();
                    snapshot = new Cached(feed, clock.instant(), false);
                    LOG.info("MLB period refresh season={} period={} requests={} games={} elapsedMs={}", key.season(),
                        key.period(), feed.requests(), feed.games().size(), (System.nanoTime() - started) / 1_000_000);
                    return snapshot;
                } catch (RuntimeException failure) {
                    retryAt = clock.instant().plus(RETRY_DELAY);
                    LOG.warn("MLB period refresh failed for {} period {} ({})", key.season(), key.period(),
                        failure.getClass().getSimpleName());
                }
            }
            if (snapshot != null && now.isBefore(snapshot.checkedAt().plus(MAX_STALE))) {
                return new Cached(snapshot.feed(), snapshot.checkedAt(), true);
            }
            return new Cached(null, null, true);
        }
    }
}
