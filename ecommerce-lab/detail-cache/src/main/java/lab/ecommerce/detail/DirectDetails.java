package lab.ecommerce.detail;

import java.util.Optional;
import java.util.function.LongFunction;
import lab.ecommerce.detail.port.DetailReads;

/** Baseline profile keeps the original JDBC execution and transaction boundaries. */
final class DirectDetails<T> implements DetailReads<T> {
    @Override public Optional<T> get(long id, LongFunction<Optional<T>> loader) {
        return loader.apply(id);
    }

    @Override public Result<T> lookup(long id, LongFunction<Optional<T>> loader) {
        return new Result<>(loader.apply(id), false);
    }
}
