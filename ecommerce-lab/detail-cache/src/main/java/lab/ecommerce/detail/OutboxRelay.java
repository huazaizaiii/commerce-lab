package lab.ecommerce.detail;

import org.springframework.dao.DataAccessException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** At-least-once delivery. Repeating an eviction or setting the same Bloom bits is safe. */
final class OutboxRelay {
    private final ChangeOutbox outbox;
    private final RedisInvalidations invalidations;
    private final DetailMetrics metrics;
    private final java.util.concurrent.atomic.AtomicLong failures = new java.util.concurrent.atomic.AtomicLong();
    private volatile long recovered = -1;

    OutboxRelay(ChangeOutbox outbox, RedisInvalidations invalidations, DetailMetrics metrics) {
        this.outbox = outbox;
        this.invalidations = invalidations;
        this.metrics = metrics;
    }

    boolean recovering() { return recovered != failures.get(); }

    void committed(ChangeOutbox.Event event) {
        if (event == null) return;
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            // The caller owns an outer transaction. Do not acknowledge using its committed connection.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { deliver(event, false); }
            });
        } else {
            deliver(event, true);
        }
    }

    private boolean deliver(ChangeOutbox.Event event, boolean acknowledge) {
        try {
            invalidations.publish(event);
            if (acknowledge) outbox.acknowledge(event);
            return true;
        } catch (RedisGuard.Unavailable | DataAccessException failure) {
            failures.incrementAndGet();
            metrics.count("outbox_retry");
            return false;
        }
    }

    void drain() {
        long before = failures.get();
        var pending = outbox.pending();
        for (var event : pending) {
            if (!deliver(event, true)) return;
            metrics.count("outbox_replayed");
        }
        if (pending.size() < 100) recovered = before;
    }
}
