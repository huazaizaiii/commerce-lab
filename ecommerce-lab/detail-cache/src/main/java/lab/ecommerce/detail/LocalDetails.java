package lab.ecommerce.detail;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lab.ecommerce.detail.port.DetailBusy;
import java.util.function.Supplier;

/** Publish the future before loading. Invalidating it also detaches an in-flight read. */
final class LocalDetails<T> {
    private final Cache<Long, CompletableFuture<Optional<T>>> entries;
    private final DetailMetrics metrics;
    private final int waitMs;

    LocalDetails(DetailSettings settings, DetailMetrics metrics) {
        this.metrics = metrics;
        this.waitMs = settings.lockWaitMs();
        entries = Caffeine.newBuilder().maximumSize(settings.localCapacity())
                .expireAfterWrite(Duration.ofMillis(settings.localTtlMs())).build();
    }

    Optional<T> read(long id, Supplier<Optional<T>> load) {
        var hit = entries.getIfPresent(id);
        if (hit != null) return await(hit);
        var task = new CompletableFuture<Optional<T>>();
        var active = entries.asMap().putIfAbsent(id, task);
        if (active != null) return await(active);
        try {
            Optional<T> result = load.get();
            if (result.isEmpty()) entries.asMap().remove(id, task);
            task.complete(result);
            return result;
        } catch (RuntimeException | Error failure) {
            entries.asMap().remove(id, task);
            task.completeExceptionally(failure);
            throw failure;
        }
    }

    private Optional<T> await(CompletableFuture<Optional<T>> active) {
        metrics.count(active.isDone() ? "local" : "coalesced");
        try {
            return active.get(waitMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            metrics.count("coalesced_timeout");
            throw new DetailBusy();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new DetailBusy();
        } catch (ExecutionException error) {
            if (error.getCause() instanceof RuntimeException cause) throw cause;
            if (error.getCause() instanceof Error cause) throw cause;
            throw new IllegalStateException(error.getCause());
        }
    }

    void invalidate(long id) { entries.invalidate(id); }
    void clear() { entries.invalidateAll(); }
}
