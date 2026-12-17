package lab.ecommerce.order.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import lab.ecommerce.order.domain.Order;
import lab.ecommerce.order.domain.OrderRequest;
import lab.ecommerce.order.service.OrderCommands;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class OrderWriteApi {
    private final OrderCommands commands;

    OrderWriteApi(OrderCommands commands) {
        this.commands = commands;
    }

    @PostMapping("/orders")
    @Operation(summary = "Create a pending order", description = "Stores an order without reserving stock.")
    ResponseEntity<OrderResponse> create(@RequestBody NewOrder input) {
        return created(commands.place(parse(input)));
    }

    static OrderRequest parse(NewOrder input) {
        try {
            return new OrderRequest(input.userId(), input.productId(), input.quantity(),
                    input.productName(), input.unitPriceCents(), input.note());
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
        }
    }

    static ResponseEntity<OrderResponse> created(Order order) {
        return ResponseEntity.created(URI.create("/orders/" + order.id())).body(OrderResponse.from(order));
    }

    @PutMapping("/orders/{id}")
    @Operation(summary = "Update an order created outside the idempotency experiment")
    OrderResponse update(@PathVariable long id, @RequestBody NewOrder input) {
        return commands.update(id, parse(input)).map(OrderResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
    }

    @DeleteMapping("/orders/{id}")
    @Operation(summary = "Delete an order created outside the idempotency experiment")
    ResponseEntity<Void> delete(@PathVariable long id) {
        if (!commands.delete(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
        }
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(OrderCommands.ProtectedOrder.class)
    ResponseEntity<ProblemDetail> protectedOrder() {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Orders created by the idempotency experiment are protected from editing and deletion");
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    record NewOrder(@Schema(example = "1") long userId, @Schema(example = "1") long productId,
                    @Schema(example = "2") int quantity, String productName,
                    @Schema(description = "成交单价（人民币分），未定价时留空") Long unitPriceCents, String note) {}
}
