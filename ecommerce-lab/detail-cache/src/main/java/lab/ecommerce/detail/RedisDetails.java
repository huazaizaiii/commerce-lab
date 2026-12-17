package lab.ecommerce.detail;

import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.LongFunction;
import lab.ecommerce.detail.port.DetailBusy;
import lab.ecommerce.detail.port.DetailReads.Result;
import org.springframework.data.redis.core.StringRedisTemplate;

record RedisDetails<T>(String prefix, StringRedisTemplate redis, RedisGuard guard,
                       RedisLease lease, CacheCodec<T> codec, BloomIndex bloom,
                       OriginReader origin, LocalDetails<T> local, int lockWaitMs, DetailMetrics metrics) {

    Result<T> lookup(long id, LongFunction<Optional<T>> loader) {
        String key = prefix + id;
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(lockWaitMs);
        int delay = 3;
        while (true) {
            Result<T> hit = read(key);
            if (hit != null) return hit;
            if (bloom.reject(id)) {
                metrics.count("bloom");
                return new Result<>(Optional.empty(), true);
            }
            String token = lease.acquire(key);
            if (token != null) return fill(id, key, token, loader);
            if (System.nanoTime() >= deadline) {
                metrics.count("lock_timeout");
                throw new DetailBusy();
            }
            try {
                Thread.sleep(ThreadLocalRandom.current().nextInt(1, delay + 1));
                delay = Math.min(20, delay * 2);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new DetailBusy();
            }
        }
    }

    private Result<T> read(String key) {
        String data = guard.call(() -> redis.opsForValue().get(key));
        return data == null ? null : codec.decode(data);
    }

    private Result<T> fill(long id, String key, String token, LongFunction<Optional<T>> loader) {
        CacheCodec.Payload payload = null;
        try {
            Result<T> second = read(key);
            if (second != null) return second;
            Optional<T> value = origin.load(id, loader);
            payload = codec.encode(value);
            return new Result<>(value, false);
        } finally {
            try {
                if (!lease.finish(key, token, payload)) local.invalidate(id);
            } catch (RedisGuard.Unavailable unavailable) {
                // Never repeat a completed database read on a failed cache write.
                local.invalidate(id);
            }
        }
    }
}
