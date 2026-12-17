package lab.ecommerce.detail;

import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;
import lab.ecommerce.detail.port.DetailWrites;

final class DirectWrites implements DetailWrites {
    @Override public <T> T create(Supplier<T> mutation, ToLongFunction<T> id) {
        return mutation.get();
    }

    @Override public <T> Optional<T> update(long id, Supplier<Optional<T>> mutation) {
        return mutation.get();
    }
}
