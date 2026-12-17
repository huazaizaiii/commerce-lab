package lab.ecommerce.inventory.service;

import java.util.List;
import lab.ecommerce.detail.port.DetailReads;
import lab.ecommerce.inventory.domain.StockLevel;
import lab.ecommerce.inventory.service.InventoryFailure.Reason;
import lab.ecommerce.inventory.service.port.InventoryRepository;
import org.springframework.stereotype.Service;

@Service
public class InventoryQueries {
    private final InventoryRepository repository;
    private final DetailReads<StockLevel> cache;

    InventoryQueries(InventoryRepository repository, DetailReads<StockLevel> cache) {
        this.repository = repository;
        this.cache = cache;
    }

    public void verifyDatabase() {
        repository.read(0);
    }

    public StockLevel detail(long id) {
        return cache.get(id, repository::read).orElseThrow(() -> new InventoryFailure(Reason.NOT_FOUND));
    }

    public StockLevel read(long productId) {
        return repository.read(productId).orElseThrow(() -> new InventoryFailure(Reason.NOT_FOUND));
    }

    public List<StockLevel> list(int limit) {
        return repository.list(limit);
    }

    public long count(String keyword, String state) {
        return repository.count(keyword, state);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public InventoryRepository.Page page(int page, int size, String keyword, String state, String sort, boolean ascending) {
        return repository.page(page, size, keyword, state, sort, ascending);
    }
}
