package lab.ecommerce.catalog.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import lab.ecommerce.catalog.domain.Product;
import lab.ecommerce.catalog.domain.ProductDetails;
import lab.ecommerce.catalog.service.CatalogCommands;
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
class CatalogWriteApi {
    private final CatalogCommands commands;

    CatalogWriteApi(CatalogCommands commands) {
        this.commands = commands;
    }

    @ExceptionHandler(CatalogCommands.DuplicateSku.class)
    ResponseEntity<ProblemDetail> duplicateSku() {
        return ResponseEntity.of(ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT, "SKU 已存在，请更换编码")).build();
    }

    @PostMapping("/products")
    @Operation(summary = "Create a product")
    ResponseEntity<ProductResponse> create(@RequestBody NewProduct input) {
        Product product = commands.create(details(input));
        return ResponseEntity.created(URI.create("/products/" + product.id())).body(ProductResponse.from(product));
    }

    @PutMapping("/products/{id}")
    @Operation(summary = "Update a product")
    ProductResponse update(@PathVariable long id, @RequestBody NewProduct input) {
        return commands.update(id, details(input)).map(ProductResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
    }

    @DeleteMapping("/products/{id}")
    @Operation(summary = "Delete a product")
    ResponseEntity<Void> delete(@PathVariable long id) {
        if (!commands.delete(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
        }
        return ResponseEntity.noContent().build();
    }

    private ProductDetails details(NewProduct input) {
        try {
            return new ProductDetails(input.name(), input.priceCents(), input.sku(), input.brand(),
                    input.category(), input.description(), input.status());
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage());
        }
    }

    record NewProduct(@Schema(example = "Coffee Beans") String name, @Schema(example = "3900") long priceCents,
                      @Schema(example = "COFFEE-250") String sku, String brand, String category,
                      String description, Product.Status status) {}
}
