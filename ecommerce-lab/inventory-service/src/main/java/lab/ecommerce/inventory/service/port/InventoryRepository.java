package lab.ecommerce.inventory.service.port;

import java.util.List;
import java.util.Optional;
import lab.ecommerce.inventory.domain.StockDeduction;
import lab.ecommerce.inventory.domain.StockLevel;
import lab.ecommerce.inventory.domain.StockAdjustment;

public interface InventoryRepository {
    void initialize(StockAdjustment stock);
    Optional<StockLevel> read(long productId);
    List<StockLevel> list(int limit);
    boolean update(StockAdjustment stock, int expectedQuantity, Long expectedVersion);
    boolean delete(long productId);
    boolean deduct(StockDeduction deduction);
    void recordDeduction(String requestId, StockDeduction deduction);
    Optional<StockDeduction> findDeduction(String requestId);

    record Page(List<StockLevel> items, boolean hasNext) {}
    long count(String keyword, String state);
    Page page(int page, int size, String keyword, String state, String sort, boolean ascending);
}
