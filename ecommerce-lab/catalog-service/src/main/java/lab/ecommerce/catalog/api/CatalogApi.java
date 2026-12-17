package lab.ecommerce.catalog.api;

import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import lab.ecommerce.catalog.domain.Product;
import lab.ecommerce.catalog.service.CatalogQueries;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class CatalogApi {
    private final CatalogQueries catalog;

    CatalogApi(CatalogQueries catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/products/{id}")
    @Operation(summary = "Get a product")
    ProductResponse get(@PathVariable long id) {
        return catalog.detail(id).map(ProductResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
    }

    @GetMapping("/products")
    @Operation(summary = "List products, newest first")
    List<ProductResponse> list(@RequestParam(defaultValue = "20") int limit) {
        if (limit < 1 || limit > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be between 1 and 100");
        }
        return catalog.list(limit).stream().map(ProductResponse::from).toList();
    }

    record CountResponse(long total) {}

    @GetMapping("/products/count")
    CountResponse count(@RequestParam(defaultValue = "") String keyword,
                        @RequestParam(defaultValue = "") String state) {
        return new CountResponse(catalog.count(keyword.trim(), state));
    }

    record PageResponse(List<ProductResponse> items, boolean hasNext) {}

    @GetMapping("/products/page")
    PageResponse page(@RequestParam(defaultValue = "1") int page,
                      @RequestParam(defaultValue = "20") int size,
                      @RequestParam(defaultValue = "") String keyword,
                      @RequestParam(defaultValue = "") String state,
                      @RequestParam(defaultValue = "") String sort,
                      @RequestParam(defaultValue = "false") boolean ascending) {
        if (page < 1 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected page >= 1 and size 1–100");
        }
        var result = catalog.page(page, size, keyword.trim(), state, sort, ascending);
        return new PageResponse(result.items().stream().map(ProductResponse::from).toList(), result.hasNext());
    }
}
