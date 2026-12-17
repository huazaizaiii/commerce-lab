package lab.ecommerce.detail;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;
import java.time.Duration;
import java.util.Optional;
import java.util.function.LongFunction;
import lab.ecommerce.detail.port.DetailBusy;

final class OriginReader {
    private final Bulkhead bulkhead;
    private final DetailMetrics metrics;

    OriginReader(DetailSettings settings, DetailMetrics metrics) {
        this.metrics = metrics;
        bulkhead = Bulkhead.of("detail-db", BulkheadConfig.custom()
                .maxConcurrentCalls(settings.maxReads())
                .maxWaitDuration(Duration.ofMillis(settings.waitMs())).build());
    }

    <T> Optional<T> load(long id, LongFunction<Optional<T>> loader) {
        try {
            return bulkhead.executeSupplier(() -> {
                metrics.count("database");
                return loader.apply(id);
            });
        } catch (BulkheadFullException full) {
            metrics.count("rejected");
            throw new DetailBusy();
        }
    }
}
