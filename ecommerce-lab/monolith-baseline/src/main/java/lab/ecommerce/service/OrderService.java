package lab.ecommerce.service;

import java.util.List;
import java.util.Optional;

import lab.ecommerce.domain.Order;
import lab.ecommerce.domain.Product;
import lab.ecommerce.domain.Purchase;
import lab.ecommerce.repository.OrderRepository;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderService {
    private final OrderRepository repository;
    private final TransactionTemplate transactions;

    OrderService(OrderRepository repository, TransactionTemplate transactions) {
        this.repository = repository;
        this.transactions = transactions;
    }

    public void verifyDatabase() {
        repository.verifyDatabase();
    }

    public Optional<Product> findProduct(long productId) {
        return repository.findProduct(productId);
    }

    public List<Order> history(long userId, Long before, int limit) {
        return repository.history(userId, before, limit);
    }

    public PurchaseResult buy(String requestId, Purchase purchase) {
        try {
            Order order = transactions.execute(status -> placeOrder(requestId, purchase));
            return new PurchaseResult(order, false);
        } catch (DuplicateKeyException duplicate) {
            Order order = repository.findByRequest(requestId).orElseThrow(() -> duplicate);
            if (order.matches(purchase)) {
                return new PurchaseResult(order, true);
            }
            throw new PurchaseFailure(Failure.KEY_CONFLICT);
        }
    }

    private Order placeOrder(String requestId, Purchase purchase) {
        repository.record(requestId, purchase);
        if (!repository.deduct(purchase)) {
            Failure failure = findProduct(purchase.productId()).isEmpty()
                    ? Failure.MISSING_PRODUCT : Failure.INSUFFICIENT_STOCK;
            throw new PurchaseFailure(failure);
        }
        return repository.findByRequest(requestId).orElseThrow();
    }

    public record PurchaseResult(Order order, boolean replayed) {}

    public enum Failure {
        MISSING_PRODUCT, INSUFFICIENT_STOCK, KEY_CONFLICT
    }

    public static final class PurchaseFailure extends RuntimeException {
        private final Failure failure;

        PurchaseFailure(Failure failure) {
            this.failure = failure;
        }

        public Failure failure() {
            return failure;
        }
    }
}
