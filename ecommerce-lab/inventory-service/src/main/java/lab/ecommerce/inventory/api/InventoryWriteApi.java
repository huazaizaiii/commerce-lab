package lab.ecommerce.inventory.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.util.UUID;
import lab.ecommerce.inventory.domain.StockAdjustment;
import lab.ecommerce.inventory.domain.StockDeduction;
import lab.ecommerce.inventory.domain.StockLevel;
import lab.ecommerce.inventory.service.InventoryCommands;
import lab.ecommerce.inventory.service.InventoryDeductions;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class InventoryWriteApi {
    private final InventoryCommands commands;
    private final InventoryDeductions deductions;

    InventoryWriteApi(InventoryCommands commands, InventoryDeductions deductions) {
        this.commands = commands;
        this.deductions = deductions;
    }

    @PostMapping("/inventory")
    @Operation(summary = "Initialize a product's stock")
    ResponseEntity<Stock> create(@RequestBody NewStock input) {
        if (input.quantity() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "quantity is required");
        }
        StockLevel stock = commands.initialize(new StockAdjustment(input.productId(), input.quantity(),
                input.warehouseCode(), input.reservedQuantity(), input.reorderPoint()));
        return ResponseEntity.created(URI.create("/inventory/" + input.productId())).body(Stock.from(stock));
    }

    @PutMapping("/inventory/{productId}")
    @Operation(summary = "Adjust available stock using expectedQuantity and optional expectedVersion")
    Stock update(@PathVariable long productId, @RequestBody StockUpdate input) {
        if (input.quantity() == null || input.expectedQuantity() == null || input.expectedQuantity() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide quantity and a non-negative expectedQuantity");
        }
        if (input.expectedVersion() == null && (input.warehouseCode() != null
                || input.reservedQuantity() != null || input.reorderPoint() != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Editing stock details requires expectedVersion");
        }
        StockLevel stock = commands.update(new StockAdjustment(productId, input.quantity(), input.warehouseCode(),
                input.reservedQuantity(), input.reorderPoint()), input.expectedQuantity(), input.expectedVersion());
        return Stock.from(stock);
    }

    @DeleteMapping("/inventory/{productId}")
    @Operation(summary = "Delete an inventory record")
    ResponseEntity<Void> delete(@PathVariable long productId) {
        commands.delete(productId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/inventory/{productId}/deductions")
    @Operation(summary = "Deduct stock atomically",
            description = "Use the same Idempotency-Key for retries with the same product and quantity.")
    ResponseEntity<Void> deduct(@PathVariable long productId, @RequestBody Deduction input,
            @Parameter(description = "Optional UUID scoped to this deduction", example = "741028f5-8250-413d-8d58-527d1e14cf78")
            @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        deductions.deduct(new StockDeduction(productId, input.quantity()), canonicalKey(key));
        return ResponseEntity.noContent().build();
    }

    private String canonicalKey(String key) {
        if (key == null) {
            return null;
        }
        try {
            String canonical = UUID.fromString(key).toString();
            if (canonical.equalsIgnoreCase(key)) {
                return canonical;
            }
        } catch (IllegalArgumentException invalid) {
            // Return the same response for all malformed keys.
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key must be a UUID");
    }

    record NewStock(@Schema(example = "1") long productId, @Schema(example = "20", requiredMode = Schema.RequiredMode.REQUIRED)
                 Integer quantity, String warehouseCode, Integer reservedQuantity, Integer reorderPoint) {}
    record StockUpdate(@Schema(example = "20") Integer quantity, @Schema(example = "12") Integer expectedQuantity,
                       Long expectedVersion, String warehouseCode, Integer reservedQuantity, Integer reorderPoint) {}
    record Deduction(@Schema(example = "2") int quantity) {}
}
