package lab.ecommerce.catalog.service;

import java.util.List;
import java.util.Optional;
import lab.ecommerce.catalog.domain.Product;
import lab.ecommerce.catalog.service.port.CatalogRepository;
import lab.ecommerce.detail.port.DetailReads;
import org.springframework.stereotype.Service;

@Service
public class CatalogQueries {
    private final CatalogRepository repository;
    private final DetailReads<Product> cache;

    CatalogQueries(CatalogRepository repository, DetailReads<Product> cache) {
        this.repository = repository;
        this.cache = cache;
    }

    public Optional<Product> detail(long id) {
        return cache.get(id, repository::find);
    }

    public Optional<Product> find(long id) {
        return repository.find(id);
    }

    public Optional<ProductLookup> findCached(long id) {
        var result = cache.lookup(id, repository::find);
        return result.value().map(item -> new ProductLookup(item, result.fromRedis() ? Source.REDIS : Source.DATABASE));
    }

    public record ProductLookup(Product product, Source source) {}

    public enum Source {
        DATABASE, REDIS
    }

    public List<Product> list(int limit) {
        return repository.list(limit);
    }

    public long count(String keyword, String state) {
        return repository.count(keyword, state);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public CatalogRepository.Page page(int page, int size, String keyword, String state, String sort, boolean ascending) {
        return repository.page(page, size, keyword, state, sort, ascending);
    }
}
