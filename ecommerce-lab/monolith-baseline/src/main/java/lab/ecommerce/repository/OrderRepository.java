package lab.ecommerce.repository;

import java.util.List;
import java.util.Optional;

import lab.ecommerce.domain.Order;
import lab.ecommerce.domain.Product;
import lab.ecommerce.domain.Purchase;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OrderRepository {
    private static final String ORDER_FIELDS = "id, request_id, user_id, product_id, quantity, created_at";
    private static final RowMapper<Order> ORDER_MAPPER = (row, number) -> new Order(
            row.getLong("id"), row.getString("request_id"), row.getLong("user_id"),
            row.getLong("product_id"), row.getInt("quantity"), row.getTimestamp("created_at").toInstant());

    private final JdbcClient database;

    OrderRepository(JdbcClient database) {
        this.database = database;
    }

    public void verifyDatabase() {
        database.sql("SELECT id FROM products WHERE id = 1").query(Long.class).single();
    }

    public Optional<Product> findProduct(long productId) {
        return database.sql("SELECT id, name, stock FROM products WHERE id = :id")
                .param("id", productId).query(Product.class).optional();
    }

    public void record(String requestId, Purchase purchase) {
        database.sql("""
                INSERT INTO purchase_orders (request_id, user_id, product_id, quantity)
                VALUES (:requestId, :userId, :productId, :quantity)
                """)
                .param("requestId", requestId).param("userId", purchase.userId())
                .param("productId", purchase.productId()).param("quantity", purchase.quantity())
                .update();
    }

    public boolean deduct(Purchase purchase) {
        return database.sql("""
                UPDATE products SET stock = stock - :quantity
                WHERE id = :productId AND stock >= :quantity
                """)
                .param("productId", purchase.productId()).param("quantity", purchase.quantity()).update() == 1;
    }

    public List<Order> history(long userId, Long before, int limit) {
        String cursorFilter = before == null ? "" : " AND id < :before";
        var query = database.sql("SELECT " + ORDER_FIELDS + " FROM purchase_orders WHERE user_id = :userId"
                        + cursorFilter + " ORDER BY id DESC LIMIT :limit")
                .param("userId", userId).param("limit", limit);
        if (before != null) {
            query.param("before", before);
        }
        return query.query(ORDER_MAPPER).list();
    }

    public Optional<Order> findByRequest(String requestId) {
        return database.sql("SELECT " + ORDER_FIELDS + " FROM purchase_orders WHERE request_id = :requestId")
                .param("requestId", requestId).query(ORDER_MAPPER).optional();
    }
}
