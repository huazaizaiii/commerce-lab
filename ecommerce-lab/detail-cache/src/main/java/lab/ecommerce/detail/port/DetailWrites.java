package lab.ecommerce.detail.port;

import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/** Store a cache invalidation in the same transaction as a successful mutation. */
public interface DetailWrites {
    <T> T create(Supplier<T> mutation, ToLongFunction<T> id);
    <T> Optional<T> update(long id, Supplier<Optional<T>> mutation);

    default boolean modify(long id, BooleanSupplier mutation) {
        return update(id, () -> mutation.getAsBoolean() ? Optional.of(true) : Optional.empty()).isPresent();
    }
}
