package lab.ecommerce.baseline;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.net.SocketTimeoutException;
import java.util.concurrent.ConcurrentHashMap;
import java.sql.SQLTimeoutException;
import java.sql.SQLTransientConnectionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

// One synchronous MVC request. Pause application timing while JDBC owns the thread.
final class RequestStages {
    static final String KEY = RequestStages.class.getName();
    private final MeterRegistry registry;
    private final ConcurrentHashMap<Tags, AtomicInteger> gauges;
    private final Tags route;
    private String stage;
    private AtomicInteger active;
    private long since;
    private long appNanos;

    RequestStages(MeterRegistry registry, ConcurrentHashMap<Tags, AtomicInteger> gauges, String method, String uri) {
        this.registry = registry;
        this.gauges = gauges;
        route = Tags.of("method", method, "uri", uri);
    }

    static RequestStages current() {
        var request = RequestContextHolder.getRequestAttributes();
        return request == null ? null : (RequestStages) request.getAttribute(KEY, RequestAttributes.SCOPE_REQUEST);
    }

    void start(String name) {
        stage = name;
        active = gauges.computeIfAbsent(route.and("stage", name), tags -> {
            var count = new AtomicInteger();
            Gauge.builder("commerce.stage.active", count, AtomicInteger::get).tags(tags).register(registry);
            return count;
        });
        active.incrementAndGet();
        since = System.nanoTime();
    }

    void finish(String outcome) {
        long elapsed = System.nanoTime() - since;
        active.decrementAndGet();
        if ("app".equals(stage)) elapsed += appNanos;
        registry.timer("commerce.stage", route.and("stage", stage, "outcome", outcome))
                .record(elapsed, TimeUnit.NANOSECONDS);
    }

    interface Operation<T> { T run() throws Throwable; }

    <T> T jdbc(String name, Operation<T> action) throws Throwable {
        if (!"app".equals(stage)) return action.run();
        appNanos += System.nanoTime() - since;
        active.decrementAndGet();
        start(name);
        String result = "ok";
        try {
            return action.run();
        } catch (Throwable e) {
            result = "error";
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof SocketTimeoutException || cause instanceof SQLTimeoutException
                        || ("acquire".equals(name) && cause instanceof SQLTransientConnectionException)) {
                    result = "timeout";
                    break;
                }
            }
            throw e;
        } finally {
            finish(result);
            start("app");
        }
    }
}
