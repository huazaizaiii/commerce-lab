package lab.ecommerce.catalog.domain;

public record Product(long id, String name, long priceCents, String sku, String brand, String category,
                      String description, Status status, Long createdAt, Long updatedAt) {
    public enum Status { DRAFT, ACTIVE, ARCHIVED }
}
