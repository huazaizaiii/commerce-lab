package lab.ecommerce.detail;

import static java.nio.charset.StandardCharsets.UTF_8;
import java.util.List;
import java.util.UUID;
import org.springframework.data.redis.connection.RedisStringCommands.SetOption;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.types.Expiration;
import org.springframework.jdbc.core.JdbcTemplate;

/** Only a complete snapshot can reject requests. Concurrent inserts accumulate in a temporary bitmap. */
final class BloomBuilder {
    private static final DefaultRedisScript<Long> START = new DefaultRedisScript<>("""
            if redis.call('exists',KEYS[1],KEYS[2]) > 0 then return 0 end
            redis.call('set',KEYS[1],ARGV[1],'EX',120)
            redis.call('set',KEYS[3],string.char(0),'EX',120)
            return 1
            """, Long.class);
    private static final DefaultRedisScript<Long> INSTALL = new DefaultRedisScript<>("""
            if redis.call('get',KEYS[1]) ~= ARGV[1] then return 0 end
            if redis.call('exists',KEYS[2],KEYS[4]) ~= 2 then return 0 end
            redis.call('bitop','OR',KEYS[3],KEYS[2],KEYS[4])
            redis.call('expire',KEYS[3],3600)
            redis.call('del',KEYS[1],KEYS[2],KEYS[4])
            return 1
            """, Long.class);
    private final StringRedisTemplate redis;
    private final JdbcTemplate jdbc;
    private final String sql;
    private final BloomIndex index;
    private final String key;
    private final String building;
    private final String delta;

    BloomBuilder(StringRedisTemplate redis, JdbcTemplate jdbc, BloomIndex index, String table, String column) {
        this.redis = redis;
        this.jdbc = jdbc;
        this.index = index;
        key = index.key();
        delta = index.delta();
        building = key + ":building";
        // Table and column are constants supplied by the service configuration.
        sql = "SELECT " + column + " FROM " + table + " WHERE " + column
                + " > ? ORDER BY " + column + " LIMIT 5000";
    }

    void ensureReady() {
        if (Boolean.TRUE.equals(redis.hasKey(key))) return;
        String token = UUID.randomUUID().toString();
        if (!Long.valueOf(1).equals(redis.execute(START, List.of(building, key, delta), token))) return;
        byte[] bitmap = new byte[index.bytes()];
        long cursor = Long.MIN_VALUE;
        while (!Thread.currentThread().isInterrupted()) {
            List<Long> ids = jdbc.queryForList(sql, Long.class, cursor);
            for (long id : ids) {
                for (int i = 0; i < index.hashes(); i++) {
                    int bit = index.position(id, i);
                    bitmap[bit >>> 3] |= (byte) (128 >>> (bit & 7));
                }
            }
            if (ids.size() < 5000) break;
            cursor = ids.getLast();
            if (!token.equals(redis.opsForValue().get(building))) return;
        }
        if (Thread.currentThread().isInterrupted()) return;
        String temp = key + ":" + token;
        redis.execute((RedisCallback<Boolean>) connection -> connection.stringCommands()
                .set(temp.getBytes(UTF_8), bitmap, Expiration.seconds(120), SetOption.UPSERT));
        redis.execute(INSTALL, List.of(building, temp, key, delta), token);
    }
}
