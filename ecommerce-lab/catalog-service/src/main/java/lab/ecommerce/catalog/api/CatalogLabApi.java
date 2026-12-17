package lab.ecommerce.catalog.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import lab.ecommerce.catalog.service.CatalogQueries;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/lab/products")
@Tag(name = "Redis cache experiment")
class CatalogLabApi {
    private final CatalogQueries catalog;

    CatalogLabApi(CatalogQueries catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/baseline/{id}")
    @Operation(summary = "Read product directly from the database every time")
    ResponseEntity<ProductResponse> baseline(@PathVariable long id) {
        var product = catalog.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
        return ResponseEntity.ok().header("X-Lab-Source", "DATABASE")
                .body(ProductResponse.from(product));
    }

    @GetMapping("/cached/{id}")
    @Operation(summary = "Read product using Cache Aside when Redis is enabled")
    ResponseEntity<ProductResponse> cached(@PathVariable long id) {
        var lookup = catalog.findCached(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
        return ResponseEntity.ok().header("X-Lab-Source", lookup.source().name())
                .body(ProductResponse.from(lookup.product()));
    }
}
