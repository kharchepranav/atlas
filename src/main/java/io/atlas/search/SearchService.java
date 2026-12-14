package io.atlas.search;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.concurrent.Semaphore;

@Service
final class SearchService {
    private final SearchEngine engine;
    private final Timer rankTime;
    private final Counter rejected;
    private final Cache<String, SearchEngine.Rankings> cache = Caffeine.newBuilder()
            .maximumSize(512)
            .expireAfterWrite(Duration.ofMinutes(10))
            .build();
    private final Semaphore capacity = new Semaphore(Math.clamp(Runtime.getRuntime().availableProcessors(), 1, 4));

    SearchService(SearchEngine engine, MeterRegistry registry) {
        this.engine = engine;
        rankTime = registry.timer("atlas.rank.duration");
        rejected = registry.counter("atlas.rank.rejected");
    }

    static final class Busy extends RuntimeException {}

    SearchEngine.Rankings rankings(String query) {
        // Per-key atomic loading coalesces simultaneous requests, including uncached ones.
        return cache.get(query, key -> {
            if (!capacity.tryAcquire()) {
                rejected.increment();
                throw new Busy();
            }
            try {
                return rankTime.record(() -> {
                    try {
                        return engine.rank(key);
                    } catch (IOException ex) {
                        throw new UncheckedIOException(ex);
                    }
                });
            } finally {
                capacity.release();
            }
        });
    }
}
