package lab.ecommerce;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "lab.seed.enabled", havingValue = "true")
class HistorySeeder {
    private static final Instant HISTORY_START = Instant.parse("2024-01-01T00:00:00Z");
    private static final int BATCH_SIZE = 1000;

    @Bean
    ApplicationRunner seedOrders(JdbcTemplate database, @Value("${lab.seed.rows:100000}") int rows) {
        return args -> {
            if (rows < 1 || rows > 10_000_000) {
                throw new IllegalArgumentException("lab.seed.rows must be between 1 and 10000000");
            }
            for (int offset = 0; offset < rows; offset += BATCH_SIZE) {
                var orders = new ArrayList<Object[]>(BATCH_SIZE);
                int end = Math.min(rows, offset + BATCH_SIZE);
                for (int index = offset; index < end; index++) {
                    // Group each period across 10,000 users, with extra traffic for user 1.
                    int userId = index % 10 == 0 ? 1 : 2 + (index / 10 + index % 10) % 9999;
                    orders.add(new Object[]{
                            "00000000-0000-5000-8000-" + HexFormat.of().toHexDigits((long) index, 12),
                            userId, 1 + index % 2, 1 + index % 4,
                            Timestamp.from(HISTORY_START.plusSeconds(index))
                    });
                }
                database.batchUpdate("""
                        INSERT INTO purchase_orders (request_id, user_id, product_id, quantity, created_at)
                        VALUES (?, ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE request_id = VALUES(request_id)
                        """, orders);
            }
            System.out.printf("Historical seed complete. Target rows: %,d%n", rows);
        };
    }
}
