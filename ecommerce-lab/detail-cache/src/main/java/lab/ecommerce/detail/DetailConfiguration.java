package lab.ecommerce.detail;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import lab.ecommerce.detail.port.DetailReads;
import lab.ecommerce.detail.port.DetailWrites;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DetailSettings.class)
@Import(DetailBusyAdvice.class)
public class DetailConfiguration {
    record Components<T>(DetailReads<T> reads, DetailWrites writes, DetailMaintenance maintenance) {}

    @Bean
    @DependsOnDatabaseInitialization
    <T> Components<T> detailComponents(DetailTable<T> schema, DetailSettings settings, StringRedisTemplate redis,
                                       JdbcTemplate jdbc, ObjectMapper mapper, MeterRegistry registry,
                                       TransactionTemplate transactions) {
        if (!settings.enabled()) {
            return new Components<>(new DirectDetails<>(), new DirectWrites(), null);
        }
        String prefix = "commerce:v3:" + schema.table() + ":";
        var metrics = new DetailMetrics(registry);
        var guard = new RedisGuard(metrics);
        var local = new LocalDetails<T>(settings, metrics);
        var origin = new OriginReader(settings, metrics);
        var bloom = new BloomIndex(prefix, settings, redis, guard);
        var builder = settings.bloomEnabled()
                ? new BloomBuilder(redis, jdbc, bloom, schema.table(), schema.idColumn()) : null;
        var feed = new RedisInvalidations(prefix, bloom, redis, guard, local);
        var outbox = new ChangeOutbox(jdbc);
        var relay = new OutboxRelay(outbox, feed::publish, metrics);
        var lease = new RedisLease(redis, guard, Duration.ofMillis(settings.leaseMs()));
        var codec = new CacheCodec<>(mapper, schema.type(), settings, metrics);
        var shared = new RedisDetails<>(prefix, redis, guard, lease, codec, bloom, origin, local,
                settings.lockWaitMs(), metrics);
        return new Components<>(new CachedDetails<>(local, shared, origin, relay),
                new TransactionalWrites(transactions, outbox, relay),
                new DetailMaintenance(relay, feed, builder, metrics));
    }

    @Bean
    <T> DetailReads<T> detailReads(Components<T> components) { return components.reads(); }

    @Bean
    DetailWrites detailWrites(Components<?> components) { return components.writes(); }

    @Bean
    DetailMaintenance detailMaintenance(Components<?> components) { return components.maintenance(); }
}
