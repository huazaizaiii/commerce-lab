package lab.ecommerce.catalog.domain;

import java.util.Locale;
import java.util.UUID;

public record ProductDetails(String name, long priceCents, String sku, String brand, String category,
                             String description, Product.Status status) {
    public ProductDetails {
        name = clean(name, 120);
        if (name == null || name.isEmpty() || priceCents < 1) {
            throw new IllegalArgumentException("Provide a name and positive priceCents");
        }
        if (sku != null) {
            sku = sku.strip().toUpperCase(Locale.ROOT);
            if (!sku.matches("[A-Z0-9][A-Z0-9._-]{0,47}")) {
                throw new IllegalArgumentException("SKU 需以字母或数字开头，最多 48 位，可包含 . _ -");
            }
        }
        brand = clean(brand, 80);
        category = clean(category, 80);
        description = clean(description, 1000);
    }

    private static String clean(String value, int limit) {
        if (value == null) return null;
        if (value.length() > limit) throw new IllegalArgumentException("Maximum length is " + limit);
        return value.strip();
    }

    public ProductDetails forCreation() {
        return new ProductDetails(name, priceCents, sku == null ? "SKU-" + UUID.randomUUID() : sku,
                brand == null ? "" : brand, category == null ? "" : category,
                description == null ? "" : description, status == null ? Product.Status.ACTIVE : status);
    }
}
