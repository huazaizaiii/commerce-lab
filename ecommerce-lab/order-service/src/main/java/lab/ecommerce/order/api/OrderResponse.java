package lab.ecommerce.order.api;

import io.swagger.v3.oas.annotations.media.Schema;
import lab.ecommerce.order.domain.Order;

@Schema(name = "Order")
record OrderResponse(long id, long userId, long productId, int quantity, String status, String productName,
                     Long unitPriceCents, Long totalCents, String note, Long createdAt, Long updatedAt) {
    static OrderResponse from(Order order) {
        return new OrderResponse(order.id(), order.userId(), order.productId(), order.quantity(), order.status().name(),
                order.productName(), order.unitPriceCents(), order.totalCents(), order.note(),
                order.createdAt(), order.updatedAt());
    }
}
