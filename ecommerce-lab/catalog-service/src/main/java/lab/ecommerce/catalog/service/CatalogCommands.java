package lab.ecommerce.catalog.service;

import java.util.Optional;
import lab.ecommerce.catalog.domain.Product;
import lab.ecommerce.catalog.domain.ProductDetails;
import lab.ecommerce.catalog.service.port.CatalogRepository;
import lab.ecommerce.detail.port.DetailWrites;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
public class CatalogCommands {
    private final CatalogRepository repository;
    private final DetailWrites writes;

    CatalogCommands(CatalogRepository repository, DetailWrites writes) {
        this.repository = repository;
        this.writes = writes;
    }

    public Product create(ProductDetails details) {
        try {
            return writes.create(() -> repository.create(details.forCreation()), Product::id);
        } catch (DuplicateKeyException duplicate) {
            throw new DuplicateSku();
        }
    }

    public Optional<Product> update(long id, ProductDetails details) {
        try {
            return writes.update(id, () -> repository.update(id, details));
        } catch (DuplicateKeyException duplicate) {
            throw new DuplicateSku();
        }
    }

    public boolean delete(long id) {
        return writes.modify(id, () -> repository.delete(id));
    }

    public static final class DuplicateSku extends RuntimeException {}
}
