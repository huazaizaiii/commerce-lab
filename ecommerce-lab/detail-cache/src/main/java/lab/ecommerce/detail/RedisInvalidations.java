package lab.ecommerce.detail;

import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/** Bounded fan-out log. Each JVM has its own cursor, so every reader sees every eviction. */
final class RedisInvalidations {
    private static final DefaultRedisScript<Long> INVALIDATE = new DefaultRedisScript<>("""
            redis.call('del',KEYS[1],KEYS[2])
            for i=3,4 do
              if #ARGV > 1 and redis.call('exists',KEYS[i]) == 1 then
                for j=2,#ARGV do redis.call('setbit',KEYS[i],ARGV[j],1) end
              end
            end
            redis.call('lpush',KEYS[6],ARGV[1])
            redis.call('ltrim',KEYS[6],0,4095)
            return redis.call('incr',KEYS[5])
            """, Long.class);
    private static final DefaultRedisScript<String> CHANGES = new DefaultRedisScript<>("""
            local rev = redis.call('get',KEYS[1]) or '0'
            local n = tonumber(rev) - tonumber(ARGV[1])
            if n == 0 then return rev end
            if n < 0 or n > redis.call('llen',KEYS[2]) then return rev..',*' end
            return rev..','..table.concat(redis.call('lrange',KEYS[2],0,n-1),',')
            """, String.class);

    private final String prefix;
    private final BloomIndex bloom;
    private final StringRedisTemplate redis;
    private final RedisGuard guard;
    private final LocalDetails<?> local;
    private final String instance = java.util.UUID.randomUUID() + ":";
    private String cursor = "-1";

    RedisInvalidations(String prefix, BloomIndex bloom, StringRedisTemplate redis,
                       RedisGuard guard, LocalDetails<?> local) {
        this.prefix = prefix;
        this.bloom = bloom;
        this.redis = redis;
        this.guard = guard;
        this.local = local;
    }

    void publish(ChangeOutbox.Event event) {
        long id = event.id();
        String key = prefix + id;
        var args = new java.util.ArrayList<String>();
        args.add(instance + id);
        if (event.creation()) args.addAll(List.of(bloom.offsets(id)));
        try {
            guard.call(() -> redis.execute(INVALIDATE, List.of(key, key + ":lock", bloom.delta(),
                    bloom.key(), prefix + "revision", prefix + "changes"), args.toArray()));
        } finally {
            local.invalidate(id);
        }
    }

    void poll() {
        String batch = guard.call(() -> redis.execute(CHANGES,
                List.of(prefix + "revision", prefix + "changes"), cursor));
        String[] parts = batch.split(",");
        for (int i = 1; i < parts.length; i++) {
            String entry = parts[i];
            if ("*".equals(entry)) local.clear();
            else if (!entry.startsWith(instance)) local.invalidate(Long.parseLong(entry.substring(entry.indexOf(':') + 1)));
        }
        cursor = parts[0];
    }
}
