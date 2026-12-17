package lab.ecommerce.order.api;

import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import lab.ecommerce.order.domain.Order;
import lab.ecommerce.order.service.OrderQueries;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class OrderApi {
    private final OrderQueries orders;

    OrderApi(OrderQueries orders) {
        this.orders = orders;
    }

    @GetMapping("/orders/{id}")
    @Operation(summary = "Get an order")
    OrderResponse get(@PathVariable long id) {
        return orders.detail(id).map(OrderResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
    }

    @GetMapping("/orders")
    @Operation(summary = "List orders, optionally by user, newest first")
    List<OrderResponse> list(@RequestParam(required = false) Long userId, @RequestParam(defaultValue = "20") int limit) {
        if ((userId != null && userId < 1) || limit < 1 || limit > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide a positive userId and limit 1–100");
        }
        return orders.list(userId, limit).stream().map(OrderResponse::from).toList();
    }

    record CountResponse(long total) {}

    @GetMapping("/orders/count")
    CountResponse count(@RequestParam(defaultValue = "") String keyword,
                        @RequestParam(defaultValue = "") String state) {
        return new CountResponse(orders.count(keyword.trim(), state));
    }

    record PageResponse(List<OrderResponse> items, boolean hasNext) {}

    @GetMapping("/orders/page")
    PageResponse page(@RequestParam(defaultValue = "1") int page,
                      @RequestParam(defaultValue = "20") int size,
                      @RequestParam(defaultValue = "") String keyword,
                      @RequestParam(defaultValue = "") String state,
                      @RequestParam(defaultValue = "") String sort,
                      @RequestParam(defaultValue = "false") boolean ascending) {
        if (page < 1 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected page >= 1 and size 1–100");
        }
        var result = orders.page(page, size, keyword.trim(), state, sort, ascending);
        return new PageResponse(result.items().stream().map(OrderResponse::from).toList(), result.hasNext());
    }
}
