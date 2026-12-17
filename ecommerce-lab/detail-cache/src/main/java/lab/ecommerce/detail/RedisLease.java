package lab.ecommerce.detail;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/** Compare, optionally publish and unlock in one Redis operation. */
record RedisLease(StringRedisTemplate redis, RedisGuard guard, Duration duration) {
    private static final DefaultRedisScript<Long> FINISH = new DefaultRedisScript<>("""
            if redis.call('get',KEYS[1]) ~= ARGV[1] then return 0 end
            if #ARGV == 3 then redis.call('set',KEYS[2],ARGV[2],'EX',ARGV[3]) end
            redis.call('del',KEYS[1])
            return 1
            """, Long.class);

    String acquire(String key) {
        String token = UUID.randomUUID().toString();
        return Boolean.TRUE.equals(guard.call(() ->
                redis.opsForValue().setIfAbsent(key + ":lock", token, duration))) ? token : null;
    }

    boolean finish(String key, String token, CacheCodec.Payload payload) {
        Object[] args = payload == null ? new Object[]{token} : new Object[]{token, payload.text(), payload.ttl()};
        return Long.valueOf(1).equals(guard.call(() ->
                redis.execute(FINISH, List.of(key + ":lock", key), args)));
    }
}
