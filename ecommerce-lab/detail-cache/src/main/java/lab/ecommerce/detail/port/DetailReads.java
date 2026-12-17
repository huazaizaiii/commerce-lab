package lab.ecommerce.detail.port;

import java.util.Optional;
import java.util.function.LongFunction;

public interface DetailReads<T> {
    record Result<T>(Optional<T> value, boolean fromRedis) {}

    Optional<T> get(long id, LongFunction<Optional<T>> loader);

    // The lab endpoint measures Redis alone, without the in-process cache.
    Result<T> lookup(long id, LongFunction<Optional<T>> loader);
}
