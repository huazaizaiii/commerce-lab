package lab.ecommerce.detail;

import java.util.Optional;
import java.util.function.LongFunction;
import lab.ecommerce.detail.port.DetailReads;

record CachedDetails<T>(LocalDetails<T> local, RedisDetails<T> shared,
                        OriginReader origin, OutboxRelay relay) implements DetailReads<T> {
    @Override public Optional<T> get(long id, LongFunction<Optional<T>> loader) {
        if (relay.recovering()) return origin.load(id, loader);
        return local.read(id, () -> lookup(id, loader).value());
    }

    @Override public Result<T> lookup(long id, LongFunction<Optional<T>> loader) {
        if (!relay.recovering()) {
            try {
                return shared.lookup(id, loader);
            } catch (RedisGuard.Unavailable unavailable) {
                local.invalidate(id);
            }
        }
        return new Result<>(origin.load(id, loader), false);
    }
}
