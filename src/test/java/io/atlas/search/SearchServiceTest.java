package io.atlas.search;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class SearchServiceTest {
    private static final SearchEngine.Rankings EMPTY =
            new SearchEngine.Rankings(List.of(), List.of(), List.of());

    @Test
    void concurrentRequestsForOneQueryRunOneInference() throws Exception {
        var engine = mock(SearchEngine.class);
        var registry = new SimpleMeterRegistry();
        var service = new SearchService(engine, registry);
        var start = new CountDownLatch(1);
        var ready = new CountDownLatch(20);
        when(engine.rank("cache")).thenReturn(EMPTY);

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var calls = new ArrayList<Future<SearchEngine.Rankings>>();
            for (int i = 0; i < 20; i++) {
                calls.add(executor.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return service.rankings("cache");
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (var call : calls) assertThat(call.get(5, TimeUnit.SECONDS)).isSameAs(EMPTY);
        }
        verify(engine, times(1)).rank("cache");
        assertThat(registry.timer("atlas.rank.duration").count()).isOne();
    }

    @Test
    void inferenceFailuresReleaseCapacityAndAreNeverCached() throws IOException {
        var engine = mock(SearchEngine.class);
        var service = new SearchService(engine, new SimpleMeterRegistry());
        when(engine.rank("retry")).thenThrow(new IOException("failed")).thenReturn(EMPTY);

        assertThatThrownBy(() -> service.rankings("retry")).isInstanceOf(UncheckedIOException.class);
        assertThat(service.rankings("retry")).isSameAs(EMPTY);
        verify(engine, times(2)).rank("retry");
    }
}
