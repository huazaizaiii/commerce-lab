package lab.ecommerce.detail;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import lab.ecommerce.detail.port.DetailBusy;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;

import static org.junit.jupiter.api.Assertions.*;

class DetailPoliciesTest {
    private final DetailMetrics metrics = new DetailMetrics(new SimpleMeterRegistry());
    private final DetailSettings settings = new DetailSettings(true, true, 1, 0, 10, 2000,
            120, 30, 30, 5000, 125, 24, 7);

    @Test void lateReaderCannotReinsertEvictedValue() throws Exception {
        var local = new LocalDetails<String>(settings, metrics);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var old = pool.submit(() -> local.read(1, () -> {
                started.countDown();
                try {
                    assertTrue(release.await(3, TimeUnit.SECONDS));
                } catch (InterruptedException error) {
                    throw new AssertionError(error);
                }
                return Optional.of("old");
            }));
            assertTrue(started.await(3, TimeUnit.SECONDS));
            local.invalidate(1);
            assertEquals("new", local.read(1, () -> Optional.of("new")).orElseThrow());
            release.countDown();
            assertEquals("old", old.get().orElseThrow());
            assertEquals("new", local.read(1, () -> fail("lost latest value")).orElseThrow());
        }
    }

    @Test void failureAndMissingValueAreNotRetainedInL1() {
        var local = new LocalDetails<String>(settings, metrics);
        assertThrows(DetailBusy.class, () -> local.read(1, () -> { throw new DetailBusy(); }));
        assertTrue(local.read(1, Optional::empty).isEmpty());
        assertEquals("added", local.read(1, () -> Optional.of("added")).orElseThrow());
    }

    @Test void bulkheadRejectsAndReleasesPermitOnFailure() {
        var reader = new OriginReader(settings, metrics);
        assertThrows(DetailBusy.class, () -> reader.load(1, id -> reader.load(2, key -> Optional.of("full"))));
        assertThrows(QueryTimeoutException.class, () -> reader.load(1, id -> { throw new QueryTimeoutException("SQL"); }));
        assertEquals("ok", reader.load(2, id -> Optional.of("ok")).orElseThrow());
    }

    @Test void circuitOpensAndSkipsRedis() {
        var guard = new RedisGuard(metrics);
        for (int i = 0; i < 5; i++) {
            assertThrows(RedisGuard.Unavailable.class, () -> guard.call(() -> { throw new QueryTimeoutException("Redis"); }));
        }
        assertThrows(RedisGuard.Unavailable.class, () -> guard.call(() -> fail("open breaker called Redis")));
    }

    @Test void cacheMissMalformedPayloadAndNegativeEntryAreDistinct() {
        var codec = new CacheCodec<>(new ObjectMapper(), String.class, settings, metrics);
        assertNull(codec.decode("invalid"));
        assertTrue(codec.decode(CacheCodec.ABSENT).value().isEmpty());
        assertEquals("30", codec.encode(Optional.empty()).ttl());
        var payload = codec.encode(Optional.of("!"));
        assertEquals("!", codec.decode(payload.text()).value().orElseThrow());
        assertTrue(Integer.parseInt(payload.ttl()) >= 90 && Integer.parseInt(payload.ttl()) <= 150);
    }
}
