package lab.ecommerce.detail;

import java.util.Optional;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;
import lab.ecommerce.detail.port.DetailWrites;
import org.springframework.transaction.support.TransactionTemplate;

record TransactionalWrites(TransactionTemplate transactions, ChangeOutbox outbox,
                           OutboxRelay relay) implements DetailWrites {
    private record Mutation<T>(T value, ChangeOutbox.Event event) {}

    @Override public <T> T create(Supplier<T> mutation, ToLongFunction<T> id) {
        Mutation<T> result = transactions.execute(status -> {
            T value = mutation.get();
            return new Mutation<>(value, outbox.append(id.applyAsLong(value), true));
        });
        relay.committed(result.event());
        return result.value();
    }

    @Override public <T> Optional<T> update(long id, Supplier<Optional<T>> mutation) {
        Mutation<Optional<T>> result = transactions.execute(status -> {
            Optional<T> value = mutation.get();
            return new Mutation<>(value, value.isPresent() ? outbox.append(id, false) : null);
        });
        relay.committed(result.event());
        return result.value();
    }
}
