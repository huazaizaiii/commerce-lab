package lab.ecommerce.detail;

import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

record BloomIndex(String prefix, DetailSettings settings, StringRedisTemplate redis, RedisGuard guard) {
    private static final DefaultRedisScript<Long> ABSENT = new DefaultRedisScript<>("""
            if redis.call('exists',KEYS[1]) == 0 then return 0 end
            for _,bit in ipairs(ARGV) do
              if redis.call('getbit',KEYS[1],bit) == 0 then return 1 end
            end
            return 0
            """, Long.class);

    // A change in capacity or hash count must never reuse a differently encoded bitmap.
    String key() { return prefix + "bloom:" + settings.bloomBitsExponent() + ":" + hashes(); }
    String delta() { return key() + ":delta"; }
    int bytes() { return 1 << (settings.bloomBitsExponent() - 3); }
    int hashes() { return settings.bloomHashes(); }

    int position(long id, int i) {
        long z = id + 0x9e3779b97f4a7c15L * i;
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return (int) (z ^ (z >>> 31)) & ((1 << settings.bloomBitsExponent()) - 1);
    }

    String[] offsets(long id) {
        String[] values = new String[hashes()];
        for (int i = 0; i < values.length; i++) values[i] = Integer.toString(position(id, i));
        return values;
    }

    boolean reject(long id) {
        return settings.bloomEnabled() && Long.valueOf(1).equals(guard.call(() ->
                redis.execute(ABSENT, List.of(key()), (Object[]) offsets(id))));
    }
}
