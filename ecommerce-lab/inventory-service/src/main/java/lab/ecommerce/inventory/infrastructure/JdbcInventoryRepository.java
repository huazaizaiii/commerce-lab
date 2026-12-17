package lab.ecommerce.inventory.infrastructure;

import lab.ecommerce.inventory.service.port.InventoryRepository;

import java.util.List;
import java.util.Optional;

import lab.ecommerce.inventory.domain.StockDeduction;
import lab.ecommerce.inventory.domain.StockLevel;
import lab.ecommerce.inventory.domain.StockAdjustment;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcInventoryRepository implements InventoryRepository {
    private final JdbcClient database;

    JdbcInventoryRepository(JdbcClient database) {
        this.database = database;
    }

    private static final String FIELDS =
            "product_id, quantity, warehouse_code, reserved_quantity, reorder_point, version, updated_at";

    @Override
    public void initialize(StockAdjustment stock) {
        database.sql("""
                INSERT INTO stock (product_id, quantity, warehouse_code, reserved_quantity, reorder_point, updated_at)
                VALUES (:product, :quantity, COALESCE(:warehouse, 'MAIN'), COALESCE(:reserved, 0),
                        COALESCE(:point, 0), :now)
                """).param("product", stock.productId()).param("quantity", stock.quantity())
                .param("warehouse", stock.warehouseCode()).param("reserved", stock.reservedQuantity())
                .param("point", stock.reorderPoint()).param("now", System.currentTimeMillis()).update();
    }

    @Override
    public Optional<StockLevel> read(long productId) {
        return database.sql("SELECT " + FIELDS + " FROM stock WHERE product_id = :product")
                .param("product", productId).query(StockLevel.class).optional();
    }

    @Override
    public List<StockLevel> list(int limit) {
        return database.sql("SELECT " + FIELDS + " FROM stock ORDER BY product_id DESC LIMIT :limit")
                .param("limit", limit).query(StockLevel.class).list();
    }

    @Override
    public boolean update(StockAdjustment stock, int expectedQuantity, Long expectedVersion) {
        return database.sql("""
                UPDATE stock SET quantity = :quantity, version = version + 1, updated_at = :now,
                    warehouse_code = COALESCE(:warehouse, warehouse_code),
                    reserved_quantity = COALESCE(:reserved, reserved_quantity),
                    reorder_point = COALESCE(:point, reorder_point)
                WHERE product_id = :product AND quantity = :expected AND version = COALESCE(:version, version)
                """)
                .param("product", stock.productId()).param("quantity", stock.quantity())
                .param("warehouse", stock.warehouseCode()).param("reserved", stock.reservedQuantity())
                .param("point", stock.reorderPoint()).param("now", System.currentTimeMillis())
                .param("version", expectedVersion).param("expected", expectedQuantity).update() == 1;
    }

    @Override
    public boolean delete(long productId) {
        return database.sql("DELETE FROM stock WHERE product_id = :product")
                .param("product", productId).update() == 1;
    }

    @Override
    public boolean deduct(StockDeduction deduction) {
        return database.sql("""
                UPDATE stock SET quantity = quantity - :quantity, version = version + 1, updated_at = :now
                WHERE product_id = :product AND quantity >= :quantity
                """).param("now", System.currentTimeMillis())
                .param("product", deduction.productId()).param("quantity", deduction.quantity()).update() == 1;
    }

    @Override
    public void recordDeduction(String requestId, StockDeduction deduction) {
        database.sql("""
                INSERT INTO stock_deductions (request_id, product_id, quantity)
                VALUES (:request, :product, :quantity)
                """)
                .param("request", requestId).param("product", deduction.productId())
                .param("quantity", deduction.quantity()).update();
    }

    @Override
    public Optional<StockDeduction> findDeduction(String requestId) {
        return database.sql("SELECT product_id, quantity FROM stock_deductions WHERE request_id = :request")
                .param("request", requestId).query(StockDeduction.class).optional();
    }

    @Override
    public Page page(int page, int size, String keyword, String state, String sort, boolean ascending) {
        String column = switch (sort) {
            case "productId" -> "product_id";
            case "warehouseCode" -> "warehouse_code";
            case "quantity" -> "quantity";
            case "reservedQuantity" -> "reserved_quantity";
            case "onHand" -> "quantity + reserved_quantity";
            case "reorderPoint" -> "reorder_point";
            case "lowStock" -> "quantity <= reorder_point";
            default -> "product_id";
        };
        String order = " ORDER BY " + column + (ascending ? " ASC" : " DESC")
                + (column.equals("product_id") ? "" : ", product_id DESC");
        var filter = filter(keyword, state);
        var items = database.sql("SELECT " + FIELDS + filter.from() + order + " LIMIT :size OFFSET :offset")
                .params(filter.params()).param("size", size + 1).param("offset", (long) (page - 1) * size)
                .query(StockLevel.class).list();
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
        String from = " FROM stock WHERE 1=1";
        var params = new java.util.HashMap<String, Object>();
        if (!state.isBlank()) {
            from += " AND (CASE WHEN quantity <= reorder_point THEN '需补货' ELSE '充足' END) = :state";
            params.put("state", state);
        }
        if (!keyword.isBlank()) {
            from += " AND LOCATE(LOWER(:keyword), LOWER(CONCAT_WS(' ', product_id, warehouse_code, quantity, reserved_quantity, quantity + reserved_quantity, reorder_point, quantity <= reorder_point, CASE WHEN quantity <= reorder_point THEN '需补货' ELSE '充足' END))) > 0";
            params.put("keyword", keyword);
        }
        return new Filter(from, params);
    }
}
