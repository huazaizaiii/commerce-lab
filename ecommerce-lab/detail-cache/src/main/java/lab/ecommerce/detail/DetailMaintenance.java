package lab.ecommerce.detail;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;

/** A table scan must not block the L1 invalidation or outbox workers. */
record DetailMaintenance(OutboxRelay relay, RedisInvalidations invalidations, BloomBuilder bloom,
                         DetailMetrics metrics, ScheduledExecutorService workers)
        implements InitializingBean, DisposableBean {
    private static final Logger log = LoggerFactory.getLogger(DetailMaintenance.class);

    DetailMaintenance(OutboxRelay relay, RedisInvalidations invalidations, BloomBuilder bloom, DetailMetrics metrics) {
        this(relay, invalidations, bloom, metrics, Executors.newScheduledThreadPool(3,
                Thread.ofPlatform().daemon().name("detail-maintenance-", 0).factory()));
    }

    @Override public void afterPropertiesSet() {
        schedule("outbox", relay::drain, 1000);
        schedule("eviction", invalidations::poll, 250);
        if (bloom != null) schedule("bloom_build", bloom::ensureReady, 5000);
    }

    private void schedule(String operation, Runnable task, int delay) {
        workers.scheduleWithFixedDelay(() -> {
            try {
                task.run();
            } catch (RedisGuard.Unavailable unavailable) {
                metrics.count(operation + "_error");
            } catch (RuntimeException failure) {
                metrics.count(operation + "_error");
                log.warn("Detail maintenance failed during {}", operation, failure);
            }
        }, 0, delay, TimeUnit.MILLISECONDS);
    }

    @Override public void destroy() {
        workers.shutdownNow();
    }
}
