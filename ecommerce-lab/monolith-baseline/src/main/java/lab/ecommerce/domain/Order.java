package lab.ecommerce.domain;

import java.time.Instant;

public record Order(long id, String requestId, long userId, long productId, int quantity, Instant createdAt) {
    public boolean matches(Purchase purchase) {
        return userId == purchase.userId() && productId == purchase.productId() && quantity == purchase.quantity();
    }
}
