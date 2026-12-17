package lab.ecommerce.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import lab.ecommerce.domain.Order;
import lab.ecommerce.domain.Product;
import lab.ecommerce.domain.Purchase;
import lab.ecommerce.service.OrderService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class OrderApi {
    private final OrderService orders;

    OrderApi(OrderService orders) {
        this.orders = orders;
    }

    @GetMapping("/health/live")
    Map<String, String> live() {
        return Map.of("status", "up");
    }

    @GetMapping("/health/ready")
    Map<String, String> ready() {
        orders.verifyDatabase();
        return live();
    }

    @GetMapping("/products/{productId}")
    ProductResponse product(@PathVariable long productId) {
        return orders.findProduct(productId).map(ProductResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
    }

    @PostMapping("/orders")
    ResponseEntity<OrderResponse> buy(@RequestHeader("Idempotency-Key") String key, @RequestBody PurchaseRequest input) {
        String requestId = canonicalUuid(key);
        Purchase purchase;
        try {
            purchase = new Purchase(input.userId(), input.productId(), input.quantity());
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
        }
        var result = orders.buy(requestId, purchase);
        HttpStatus status = result.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(OrderResponse.from(result.order()));
    }

    @GetMapping("/users/{userId}/orders")
    List<OrderResponse> history(@PathVariable long userId, @RequestParam(required = false) Long before,
                                @RequestParam(defaultValue = "20") int limit) {
        if (userId < 1 || (before != null && before < 1) || limit < 1 || limit > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid user, cursor or limit");
        }
        return orders.history(userId, before, limit).stream().map(OrderResponse::from).toList();
    }

    @ExceptionHandler(OrderService.PurchaseFailure.class)
    ProblemDetail purchaseFailed(OrderService.PurchaseFailure failure) {
        return switch (failure.failure()) {
            case MISSING_PRODUCT -> ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "Product not found");
            case INSUFFICIENT_STOCK -> ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Insufficient stock");
            case KEY_CONFLICT -> ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Key already used for a different order");
        };
    }

    private static String canonicalUuid(String key) {
        try {
            String canonical = UUID.fromString(key).toString();
            if (canonical.equalsIgnoreCase(key) && !canonical.startsWith("00000000-0000-5000-8000-")) {
                return canonical;
            }
        } catch (IllegalArgumentException invalid) {
            // Use the same response for every malformed key.
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be a non-reserved UUID");
    }

    record ProductResponse(long id, String name, int stock) {
        static ProductResponse from(Product product) {
            return new ProductResponse(product.id(), product.name(), product.stock());
        }
    }

    record PurchaseRequest(long userId, long productId, int quantity) {}

    record OrderResponse(long id, String requestId, long userId, long productId, int quantity, Instant createdAt) {
        static OrderResponse from(Order order) {
            return new OrderResponse(order.id(), order.requestId(), order.userId(),
                    order.productId(), order.quantity(), order.createdAt());
        }
    }
}
