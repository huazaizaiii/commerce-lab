package lab.ecommerce.inventory.api;

import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import java.util.Map;
import lab.ecommerce.inventory.domain.StockLevel;
import lab.ecommerce.inventory.service.InventoryQueries;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class InventoryApi {
    private final InventoryQueries inventory;

    InventoryApi(InventoryQueries inventory) {
        this.inventory = inventory;
    }

    @GetMapping("/health/ready")
    Map<String, String> ready() {
        try {
            inventory.verifyDatabase();
            return Map.of("status", "up");
        } catch (DataAccessException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Inventory database unavailable");
        }
    }

    @GetMapping("/inventory/{productId}")
    @Operation(summary = "Get available stock")
    Stock get(@PathVariable long productId) {
        StockLevel stock = inventory.detail(productId);
        return Stock.from(stock);
    }

    @GetMapping("/inventory")
    @Operation(summary = "List inventory records")
    List<Stock> list(@RequestParam(defaultValue = "20") int limit) {
        if (limit < 1 || limit > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be between 1 and 100");
        }
        return inventory.list(limit).stream().map(Stock::from).toList();
    }

    record CountResponse(long total) {}

    @GetMapping("/inventory/count")
    CountResponse count(@RequestParam(defaultValue = "") String keyword,
                        @RequestParam(defaultValue = "") String state) {
        return new CountResponse(inventory.count(keyword.trim(), state));
    }

    record PageResponse(List<Stock> items, boolean hasNext) {}

    @GetMapping("/inventory/page")
    PageResponse page(@RequestParam(defaultValue = "1") int page,
                      @RequestParam(defaultValue = "20") int size,
                      @RequestParam(defaultValue = "") String keyword,
                      @RequestParam(defaultValue = "") String state,
                      @RequestParam(defaultValue = "") String sort,
                      @RequestParam(defaultValue = "false") boolean ascending) {
        if (page < 1 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected page >= 1 and size 1–100");
        }
        var result = inventory.page(page, size, keyword.trim(), state, sort, ascending);
        return new PageResponse(result.items().stream().map(Stock::from).toList(), result.hasNext());
    }
}
