package lab.ecommerce.detail;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import java.time.Duration;
import java.util.function.Supplier;
import org.springframework.dao.DataAccessException;

/** Only Redis operations cross this boundary. A SQL or codec failure cannot trip this breaker. */
final class RedisGuard {
    static final class Unavailable extends RuntimeException {
        Unavailable(Exception cause) { super(cause); }
    }

    private final DetailMetrics metrics;
    private final CircuitBreaker breaker = CircuitBreaker.of("detail-redis", CircuitBreakerConfig.custom()
            .slidingWindowSize(20).minimumNumberOfCalls(5).failureRateThreshold(50)
            .waitDurationInOpenState(Duration.ofSeconds(2))
            .permittedNumberOfCallsInHalfOpenState(2)
            .recordExceptions(DataAccessException.class).build());

    RedisGuard(DetailMetrics metrics) {
        this.metrics = metrics;
        breaker.getEventPublisher().onStateTransition(event ->
                metrics.count("breaker_" + event.getStateTransition().getToState().name().toLowerCase(java.util.Locale.ROOT)));
    }

    <V> V call(Supplier<V> operation) {
        try {
            return breaker.executeSupplier(operation);
        } catch (CallNotPermittedException open) {
            metrics.count("redis_bypass");
            throw new Unavailable(open);
        } catch (DataAccessException failure) {
            metrics.count("redis_error");
            throw new Unavailable(failure);
        }
    }
}
