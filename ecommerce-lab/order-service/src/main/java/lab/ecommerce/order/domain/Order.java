package lab.ecommerce.order.domain;

public record Order(long id, long userId, long productId, int quantity, Status status,
                    String productName, Long unitPriceCents, String note, Long createdAt, Long updatedAt) {
    public Long totalCents() {
        return unitPriceCents == null ? null : Math.multiplyExact(unitPriceCents, quantity);
    }

    public boolean matches(OrderRequest request) {
        return new OrderRequest(userId, productId, quantity, productName, unitPriceCents, note).equals(request);
    }

    public enum Status {
        PENDING
    }
}
