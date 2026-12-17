package lab.ecommerce.order.infrastructure;

import lab.ecommerce.order.service.port.OrderRepository;

import java.util.List;
import java.util.Optional;

import lab.ecommerce.order.domain.Order;
import lab.ecommerce.order.domain.OrderRequest;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOrderRepository implements OrderRepository {
    private static final String ORDER_FIELDS =
            "id, user_id, product_id, quantity, status, product_name, unit_price_cents, note, created_at, updated_at";

    private final JdbcClient database;

    JdbcOrderRepository(JdbcClient database) {
        this.database = database;
    }

    @Override
    public Order create(OrderRequest request, Order.Status status) {
        var key = new GeneratedKeyHolder();
        database.sql("""
                INSERT INTO orders (user_id, product_id, quantity, status, product_name,
                                    unit_price_cents, note, created_at, updated_at)
                VALUES (:user, :product, :quantity, :status, :name, :price, :note, :now, :now)
                """)
                .param("user", request.userId()).param("product", request.productId())
                .param("name", request.productName()).param("price", request.unitPriceCents())
                .param("note", request.note()).param("now", System.currentTimeMillis())
                .param("quantity", request.quantity()).param("status", status.name()).update(key, "id");
        return find(key.getKey().longValue()).orElseThrow();
    }

    @Override
    public void bindRequest(long userId, String requestId, long orderId) {
        database.sql("""
                INSERT INTO order_requests (user_id, request_id, order_id)
                VALUES (:user, :request, :order)
                """)
                .param("user", userId).param("request", requestId).param("order", orderId).update();
    }

    @Override
    public Optional<Order> findByRequest(long userId, String requestId) {
        return database.sql("""
                SELECT o.*
                FROM order_requests AS r
                JOIN orders AS o ON o.id = r.order_id
                WHERE r.user_id = :user AND r.request_id = :request
                """)
                .param("user", userId).param("request", requestId).query(Order.class).optional();
    }

    @Override
    public Optional<Order> find(long id) {
        return database.sql("SELECT " + ORDER_FIELDS + " FROM orders WHERE id = :id")
                .param("id", id).query(Order.class).optional();
    }

    @Override
    public List<Order> list(Long userId, int limit) {
        String filter = userId == null ? "" : " WHERE user_id = :user";
        var query = database.sql("SELECT " + ORDER_FIELDS + " FROM orders" + filter + " ORDER BY id DESC LIMIT :limit")
                .param("limit", limit);
        if (userId != null) {
            query.param("user", userId);
        }
        return query.query(Order.class).list();
    }

    @Override
    public boolean update(long id, OrderRequest request) {
        return database.sql("""
                UPDATE orders SET user_id = :user, product_id = :product, quantity = :quantity,
                    product_name = :name, unit_price_cents = :price, note = :note, updated_at = :now
                WHERE id = :id AND NOT EXISTS (SELECT 1 FROM order_requests WHERE order_id = :id)
                """)
                .param("id", id).param("user", request.userId()).param("product", request.productId())
                .param("name", request.productName()).param("price", request.unitPriceCents())
                .param("note", request.note()).param("now", System.currentTimeMillis())
                .param("quantity", request.quantity()).update() == 1;
    }

    @Override
    public boolean delete(long id) {
        return database.sql("""
                DELETE FROM orders WHERE id = :id
                AND NOT EXISTS (SELECT 1 FROM order_requests WHERE order_id = :id)
                """).param("id", id).update() == 1;
    }

    @Override
    public Page page(int page, int size, String keyword, String state, String sort, boolean ascending) {
        String column = switch (sort) {
            case "id" -> "id";
            case "userId" -> "user_id";
            case "productId" -> "product_id";
            case "productName" -> "product_name";
            case "quantity" -> "quantity";
            case "unitPriceCents" -> "unit_price_cents";
            case "totalCents" -> "unit_price_cents * quantity";
            case "status" -> "status";
            default -> "id";
        };
        String order = " ORDER BY " + column + (ascending ? " ASC" : " DESC")
                + (column.equals("id") ? "" : ", id DESC");
        var filter = filter(keyword, state);
        var items = database.sql("SELECT " + ORDER_FIELDS + filter.from() + order + " LIMIT :size OFFSET :offset")
                .params(filter.params()).param("size", size + 1).param("offset", (long) (page - 1) * size)
                .query(Order.class).list();
        boolean hasNext = items.size() > size;
        return new Page(hasNext ? items.subList(0, size) : items, hasNext);
    }

    @Override
    public long count(String keyword, String state) {
        var filter = filter(keyword, state);
        return database.sql("SELECT COUNT(*)" + filter.from())
                .params(filter.params()).query(Long.class).single();
    }

    private record Filter(String from, java.util.Map<String, Object> params) {}

    private static Filter filter(String keyword, String state) {
        String from = " FROM orders WHERE 1=1";
        var params = new java.util.HashMap<String, Object>();
        if (!state.isBlank()) {
            from += " AND ('待处理') = :state";
            params.put("state", state);
        }
        if (!keyword.isBlank()) {
            from += " AND LOCATE(LOWER(:keyword), LOWER(CONCAT_WS(' ', id, user_id, product_id, product_name, quantity, unit_price_cents, unit_price_cents * quantity, status, '待处理'))) > 0";
            params.put("keyword", keyword);
        }
        return new Filter(from, params);
    }
}
