package lab.ecommerce.inventory.service;

import lab.ecommerce.detail.port.DetailWrites;
import lab.ecommerce.inventory.domain.StockAdjustment;
import lab.ecommerce.inventory.domain.StockLevel;
import lab.ecommerce.inventory.service.InventoryFailure.Reason;
import lab.ecommerce.inventory.service.port.InventoryRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
public class InventoryCommands {
    private final InventoryRepository repository;
    private final DetailWrites writes;

    InventoryCommands(InventoryRepository repository, DetailWrites writes) {
        this.repository = repository;
        this.writes = writes;
    }

    public StockLevel initialize(StockAdjustment stock) {
        try {
            writes.create(() -> {
                repository.initialize(stock);
                return stock;
            }, StockAdjustment::productId);
            return current(stock.productId());
        } catch (DuplicateKeyException duplicate) {
            throw new InventoryFailure(Reason.ALREADY_INITIALIZED);
        }
    }

    public StockLevel update(StockAdjustment stock, int expectedQuantity, Long expectedVersion) {
        if (!writes.modify(stock.productId(), () -> repository.update(stock, expectedQuantity, expectedVersion))) {
            current(stock.productId());
            throw new InventoryFailure(Reason.STALE_STOCK);
        }
        return current(stock.productId());
    }

    private StockLevel current(long id) {
        return repository.read(id).orElseThrow(() -> new InventoryFailure(Reason.NOT_FOUND));
    }

    public void delete(long productId) {
        if (!writes.modify(productId, () -> repository.delete(productId))) {
            throw new InventoryFailure(Reason.NOT_FOUND);
        }
    }
}
