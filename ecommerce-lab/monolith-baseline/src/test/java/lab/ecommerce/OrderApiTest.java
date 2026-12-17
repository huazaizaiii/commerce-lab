package lab.ecommerce;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class OrderApiTest {
    @Autowired MockMvc http;
    @Autowired JdbcTemplate database;

    @BeforeEach
    void reset() {
        database.update("DELETE FROM purchase_orders");
        database.update("UPDATE products SET stock = 10 WHERE id = 1");
    }

    @Test
    void concurrentOrdersCannotOversellOrLeaveUnfulfilledOrders() throws Exception {
        assertThat(race(50, null)).containsExactlyInAnyOrderEntriesOf(Map.of(201, 10L, 409, 40L));
        assertThat(database.queryForObject("SELECT COUNT(*) FROM purchase_orders", Long.class)).isEqualTo(10L);
        assertThat(database.queryForObject("SELECT stock FROM products WHERE id = 1", Integer.class)).isZero();
    }

    @Test
    void concurrentRetriesOnlyDeductStockOnce() throws Exception {
        String key = UUID.randomUUID().toString();
        assertThat(race(25, key)).containsExactlyInAnyOrderEntriesOf(Map.of(201, 1L, 200, 24L));
        assertThat(database.queryForObject("SELECT COUNT(*) FROM purchase_orders", Long.class)).isEqualTo(1L);
        assertThat(database.queryForObject("SELECT stock FROM products WHERE id = 1", Integer.class)).isEqualTo(9);
        assertThat(buy(key, 2)).isEqualTo(409);
    }

    @Test
    void orderHistoryRespectsUserAndCursor() throws Exception {
        assertThat(buy(UUID.randomUUID().toString(), 1)).isEqualTo(201);
        assertThat(buy(UUID.randomUUID().toString(), 1)).isEqualTo(201);
        assertThat(buy(UUID.randomUUID().toString(), 2)).isEqualTo(201);
        long latest = database.queryForObject("SELECT MAX(id) FROM purchase_orders WHERE user_id = 1", Long.class);
        http.perform(get("/users/1/orders").param("limit", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(latest));
        http.perform(get("/users/1/orders").param("before", Long.toString(latest)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].userId").value(1));
    }

    @Test
    void historicalImportCanBeRepeatedWithoutUsingCurrentStock() throws Exception {
        var seeder = new HistorySeeder().seedOrders(database, 1001);
        seeder.run(null);
        seeder.run(null);
        assertThat(database.queryForObject("SELECT COUNT(*) FROM purchase_orders", Long.class)).isEqualTo(1001L);
        assertThat(database.queryForObject("SELECT stock FROM products WHERE id = 1", Integer.class)).isEqualTo(10);
    }

    private Map<Integer, Long> race(int count, String sharedKey) throws Exception {
        var tasks = new ArrayList<Callable<Integer>>();
        for (int index = 0; index < count; index++) {
            String key = sharedKey == null ? UUID.randomUUID().toString() : sharedKey;
            tasks.add(() -> buy(key, 1));
        }
        try (var pool = Executors.newFixedThreadPool(16)) {
            var statuses = new java.util.HashMap<Integer, Long>();
            for (var result : pool.invokeAll(tasks, 20, TimeUnit.SECONDS)) {
                statuses.merge(result.get(), 1L, Long::sum);
            }
            return statuses;
        }
    }

    private int buy(String key, int user) throws Exception {
        return http.perform(post("/orders").header("Idempotency-Key", key)
                        .contentType("application/json")
                        .content("""
                                {"userId": %d, "productId": 1, "quantity": 1}
                                """.formatted(user)))
                .andReturn().getResponse().getStatus();
    }
}
