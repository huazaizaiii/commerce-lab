package lab.ecommerce.catalog.service.port;

import lab.ecommerce.catalog.domain.Product;
import lab.ecommerce.catalog.domain.ProductDetails;
import java.util.List;
import java.util.Optional;

public interface CatalogRepository {
    Product create(ProductDetails details);
    Optional<Product> update(long id, ProductDetails details);
    boolean delete(long id);
    Optional<Product> find(long id);
    List<Product> list(int limit);

    record Page(List<Product> items, boolean hasNext) {}
    long count(String keyword, String state);
    Page page(int page, int size, String keyword, String state, String sort, boolean ascending);
}
