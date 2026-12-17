package lab.ecommerce.detail;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import lab.ecommerce.detail.port.DetailReads.Result;

record CacheCodec<T>(ObjectMapper mapper, Class<T> type, DetailSettings settings, DetailMetrics metrics) {
    static final String ABSENT = "!";
    record Payload(String text, String ttl) {}

    Result<T> decode(String value) {
        if (ABSENT.equals(value)) {
            metrics.count("negative");
            return new Result<>(Optional.empty(), true);
        }
        try {
            T item = mapper.readValue(value, type);
            if (item != null) {
                metrics.count("redis");
                return new Result<>(Optional.of(item), true);
            }
        } catch (JsonProcessingException malformed) {
            // An incompatible payload is a cache miss. Only the lease owner may replace it.
        }
        metrics.count("decode_error");
        return null;
    }

    Payload encode(Optional<T> result) {
        if (result.isEmpty()) return new Payload(ABSENT, Integer.toString(settings.negativeTtlSeconds()));
        try {
            long jitter = settings.jitterSeconds();
            long ttl = settings.ttlSeconds() + ThreadLocalRandom.current().nextLong(-jitter, jitter + 1);
            return new Payload(mapper.writeValueAsString(result.get()), Long.toString(ttl));
        } catch (JsonProcessingException failure) {
            metrics.count("encode_error");
            return null;
        }
    }
}
