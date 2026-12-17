package lab.ecommerce.inventory.service;

import java.util.concurrent.Semaphore;
import lab.ecommerce.detail.port.DetailWrites;
import lab.ecommerce.inventory.domain.StockDeduction;
import lab.ecommerce.inventory.service.InventoryFailure.Reason;
import lab.ecommerce.inventory.service.port.InventoryRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class InventoryDeductions {
    private final InventoryRepository repository;
    private final DetailWrites writes;
    private final TransactionTemplate transactions;
    private final Semaphore permits;

    InventoryDeductions(InventoryRepository repository, DetailWrites writes, TransactionTemplate transactions,
                     @Value("${lab.inventory.max-in-flight:32}") int maxInFlight) {
        if (maxInFlight < 1) {
            throw new IllegalArgumentException("lab.inventory.max-in-flight must be positive");
        }
        this.repository = repository;
        this.writes = writes;
        this.transactions = transactions;
        this.permits = new Semaphore(maxInFlight);
    }

    public void deduct(StockDeduction deduction, String requestId) {
        if (!permits.tryAcquire()) {
            throw new InventoryFailure(Reason.OVERLOADED);
        }
        try {
            if (requestId == null) {
                deductAvailable(deduction);
            } else {
                deductIdempotently(deduction, requestId);
            }
        } finally {
            permits.release();
        }
    }

    private void deductIdempotently(StockDeduction deduction, String requestId) {
        try {
            transactions.executeWithoutResult(status -> {
                repository.recordDeduction(requestId, deduction);
                deductAvailable(deduction);
            });
        } catch (DuplicateKeyException duplicate) {
            var committed = repository.findDeduction(requestId).orElseThrow(() -> duplicate);
            if (!committed.equals(deduction)) {
                throw new InventoryFailure(Reason.KEY_CONFLICT);
            }
        }
    }

    private void deductAvailable(StockDeduction deduction) {
        if (!writes.modify(deduction.productId(), () -> repository.deduct(deduction))) {
            if (repository.read(deduction.productId()).isEmpty()) throw new InventoryFailure(Reason.NOT_FOUND);
            throw new InventoryFailure(Reason.INSUFFICIENT_STOCK);
        }
    }
}
