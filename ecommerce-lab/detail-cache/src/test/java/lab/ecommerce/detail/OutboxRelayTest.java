package lab.ecommerce.detail;

import static org.junit.jupiter.api.Assertions.*;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

class OutboxRelayTest {
    private final org.springframework.jdbc.datasource.embedded.EmbeddedDatabase database =
            new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    private final JdbcTemplate jdbc = new JdbcTemplate(database);
    private final ChangeOutbox outbox = new ChangeOutbox(jdbc);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    OutboxRelayTest() {
        jdbc.execute("""
                CREATE TABLE detail_outbox (
                    event_id VARCHAR(36) PRIMARY KEY, entity_id BIGINT, is_creation BOOLEAN,
                    recorded_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)
                """);
    }

    @AfterEach void close() {
        database.shutdown();
        registry.close();
    }

    private OutboxRelay relay(Consumer<ChangeOutbox.Event> publish) {
        return new OutboxRelay(outbox, publish, new DetailMetrics(registry));
    }

    @Test void exactBatchRecoversWithoutExtraPoll() {
        var sent = new ArrayList<ChangeOutbox.Event>();
        var relay = relay(sent::add);
        for (int i = 0; i < ChangeOutbox.BATCH_SIZE; i++) outbox.append(i, false);
        assertTrue(relay.recovering());
        relay.drain();
        assertFalse(relay.recovering());
        assertEquals(ChangeOutbox.BATCH_SIZE, sent.size());
        assertTrue(outbox.pending().events().isEmpty());
    }

    @Test void backlogBypassesCacheUntilLastEventAndKeepsOrderOnTies() {
        var sent = new ArrayList<Long>();
        var relay = relay(event -> sent.add(event.id()));
        relay.drain();
        assertFalse(relay.recovering());
        for (int i = ChangeOutbox.BATCH_SIZE; i >= 0; i--) {
            jdbc.update("INSERT INTO detail_outbox VALUES (?, ?, FALSE, TIMESTAMP '2020-01-01 00:00:00')",
                    "%06d".formatted(i), i);
        }
        relay.drain();
        assertTrue(relay.recovering());
        assertEquals(ChangeOutbox.BATCH_SIZE, sent.size());
        assertEquals(0L, sent.getFirst());
        assertEquals(1, outbox.pending().events().size());
        relay.drain();
        assertFalse(relay.recovering());
        assertEquals((long) ChangeOutbox.BATCH_SIZE, sent.getLast());
        assertEquals(ChangeOutbox.BATCH_SIZE + 1, sent.stream().distinct().count());
    }

    @Test void failedPublishLeavesTheSameEventForRetry() {
        var event = outbox.append(17, true);
        var attempts = new ArrayList<ChangeOutbox.Event>();
        var relay = relay(item -> {
            attempts.add(item);
            if (attempts.size() == 1) throw new RedisGuard.Unavailable(new Exception("offline"));
        });
        relay.drain();
        assertTrue(relay.recovering());
        assertEquals(List.of(event), outbox.pending().events());
        relay.drain();
        assertFalse(relay.recovering());
        assertEquals(List.of(event, event), attempts);
        assertTrue(outbox.pending().events().isEmpty());
    }
}
