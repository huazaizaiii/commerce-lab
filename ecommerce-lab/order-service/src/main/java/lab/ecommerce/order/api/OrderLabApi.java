package lab.ecommerce.order.api;

import java.util.UUID;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

import lab.ecommerce.order.service.OrderCommands;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/lab/orders")
@Tag(name = "MySQL order retry experiment")
class OrderLabApi {
    private final OrderCommands orders;

    OrderLabApi(OrderCommands orders) {
        this.orders = orders;
    }

    @PostMapping("/baseline")
    @Operation(summary = "Create every time, even when the same key is sent")
    ResponseEntity<OrderResponse> baseline(@RequestBody OrderWriteApi.NewOrder input,
            @Parameter(example = "741028f5-8250-413d-8d58-527d1e14cf78")
            @RequestHeader("Idempotency-Key") String key) {
        canonicalKey(key);
        return OrderWriteApi.created(orders.place(OrderWriteApi.parse(input)));
    }

    @PostMapping("/idempotent")
    @Operation(summary = "Create once per user and key using a database transaction")
    ResponseEntity<OrderResponse> idempotent(@RequestBody OrderWriteApi.NewOrder input,
            @Parameter(example = "741028f5-8250-413d-8d58-527d1e14cf78")
            @RequestHeader("Idempotency-Key") String key) {
        try {
            var result = orders.placeOnce(OrderWriteApi.parse(input), canonicalKey(key));
            return result.replayed() ? ResponseEntity.ok(OrderResponse.from(result.order()))
                    : OrderWriteApi.created(result.order());
        } catch (OrderCommands.RequestConflict conflict) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Key already used for a different order");
        }
    }

    private String canonicalKey(String key) {
        try {
            String canonical = UUID.fromString(key).toString();
            if (canonical.equalsIgnoreCase(key)) {
                return canonical;
            }
        } catch (IllegalArgumentException invalid) {
            // Use the same response for all malformed keys.
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be a UUID");
    }
}
