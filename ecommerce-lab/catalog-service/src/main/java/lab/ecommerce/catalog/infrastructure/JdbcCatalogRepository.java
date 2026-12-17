package lab.ecommerce.catalog.infrastructure;

import lab.ecommerce.catalog.service.port.CatalogRepository;

import lab.ecommerce.catalog.domain.Product;
import lab.ecommerce.catalog.domain.ProductDetails;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCatalogRepository implements CatalogRepository {
    private final JdbcClient database;

    JdbcCatalogRepository(JdbcClient database) {
        this.database = database;
    }

    private static final String FIELDS =
            "id, name, price_cents, sku, brand, category, description, status, created_at, updated_at";

    @Override
    public Product create(ProductDetails details) {
        var key = new GeneratedKeyHolder();
        database.sql("""
                INSERT INTO products (name, price_cents, sku, brand, category, description, status, created_at, updated_at)
                VALUES (:name, :priceCents, :sku, :brand, :category, :description, :state, :now, :now)
                """).param("name", details.name()).param("priceCents", details.priceCents())
                .param("sku", details.sku()).param("brand", details.brand())
                .param("category", details.category()).param("description", details.description())
                .param("state", details.status().name())
                .param("now", System.currentTimeMillis()).update(key, "id");
        return find(key.getKey().longValue()).orElseThrow();
    }

    @Override
    public Optional<Product> update(long id, ProductDetails details) {
        int updated = database.sql("""
                UPDATE products SET name = :name, price_cents = :priceCents, sku = COALESCE(:sku, sku),
                    brand = COALESCE(:brand, brand), category = COALESCE(:category, category),
                    description = COALESCE(:description, description), status = COALESCE(:state, status),
                    updated_at = :now WHERE id = :id
                """).param("name", details.name()).param("priceCents", details.priceCents())
                .param("sku", details.sku()).param("brand", details.brand())
                .param("category", details.category()).param("description", details.description())
                .param("state", details.status() == null ? null : details.status().name())
                .param("now", System.currentTimeMillis()).param("id", id).update();
        return updated == 0 ? Optional.empty() : find(id);
    }

    @Override
    public boolean delete(long id) {
        return database.sql("DELETE FROM products WHERE id = :id").param("id", id).update() == 1;
    }

    @Override
    public Optional<Product> find(long id) {
        return database.sql("SELECT " + FIELDS + " FROM products WHERE id = :id")
                .param("id", id).query((row, index) -> new Product(
                        row.getLong("id"), row.getString("name"), row.getLong("price_cents"),
                        row.getString("sku"), row.getString("brand"), row.getString("category"),
                        row.getString("description"), Product.Status.valueOf(row.getString("status")),
                        row.getObject("created_at", Long.class), row.getObject("updated_at", Long.class)))
                .optional();
    }

    @Override
    public List<Product> list(int limit) {
        return database.sql("SELECT " + FIELDS + " FROM products ORDER BY id DESC LIMIT :limit")
                .param("limit", limit).query(Product.class).list();
    }

    @Override
    public Page page(int page, int size, String keyword, String state, String sort, boolean ascending) {
        String column = switch (sort) {
            case "id" -> "id";
            case "name" -> "name";
            case "sku" -> "sku";
            case "brand" -> "brand";
            case "category" -> "category";
            case "status" -> "status";
            case "priceCents" -> "price_cents";
            default -> "id";
        };
        String order = " ORDER BY " + column + (ascending ? " ASC" : " DESC")
                + (column.equals("id") ? "" : ", id DESC");
        var filter = filter(keyword, state);
        var items = database.sql("SELECT " + FIELDS + filter.from() + order + " LIMIT :size OFFSET :offset")
                .params(filter.params()).param("size", size + 1).param("offset", (long) (page - 1) * size)
                .query(Product.class).list();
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
        String from = " FROM products WHERE 1=1";
        var params = new java.util.HashMap<String, Object>();
        if (!state.isBlank()) {
            from += " AND (CASE status WHEN 'ACTIVE' THEN '在售' WHEN 'DRAFT' THEN '草稿' ELSE '已归档' END) = :state";
            params.put("state", state);
        }
        if (!keyword.isBlank()) {
            from += " AND LOCATE(LOWER(:keyword), LOWER(CONCAT_WS(' ', id, name, sku, brand, category, status, price_cents, CASE status WHEN 'ACTIVE' THEN '在售' WHEN 'DRAFT' THEN '草稿' ELSE '已归档' END))) > 0";
            params.put("keyword", keyword);
        }
        return new Filter(from, params);
    }
}
