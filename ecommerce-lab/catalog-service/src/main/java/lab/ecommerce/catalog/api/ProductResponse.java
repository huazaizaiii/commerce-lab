package lab.ecommerce.catalog.api;

import io.swagger.v3.oas.annotations.media.Schema;
import lab.ecommerce.catalog.domain.Product;

@Schema(name = "Product")
record ProductResponse(long id, String name, long priceCents, String sku, String brand, String category,
                       String description, Product.Status status, Long createdAt, Long updatedAt) {
    static ProductResponse from(Product product) {
        return new ProductResponse(product.id(), product.name(), product.priceCents(), product.sku(),
                product.brand(), product.category(), product.description(), product.status(),
                product.createdAt(), product.updatedAt());
    }
}
