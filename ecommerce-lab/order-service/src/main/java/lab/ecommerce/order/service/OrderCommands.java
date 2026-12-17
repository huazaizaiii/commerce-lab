package lab.ecommerce.order.service;

import java.util.Optional;
import lab.ecommerce.detail.port.DetailWrites;
import lab.ecommerce.order.domain.Order;
import lab.ecommerce.order.domain.OrderRequest;
import lab.ecommerce.order.service.port.OrderRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderCommands {
    private final OrderRepository repository;
    private final DetailWrites writes;
    private final TransactionTemplate transactions;

    OrderCommands(OrderRepository repository, DetailWrites writes, TransactionTemplate transactions) {
        this.repository = repository;
        this.writes = writes;
        this.transactions = transactions;
    }

    public Order place(OrderRequest request) {
        return writes.create(() -> repository.create(request, Order.Status.PENDING), Order::id);
    }

    public Placement placeOnce(OrderRequest request, String requestId) {
        try {
            return transactions.execute(status -> {
                Order order = place(request);
                repository.bindRequest(request.userId(), requestId, order.id());
                return new Placement(order, false);
            });
        } catch (DuplicateKeyException duplicate) {
            Order previous = repository.findByRequest(request.userId(), requestId).orElseThrow(() -> duplicate);
            if (!previous.matches(request)) {
                throw new RequestConflict();
            }
            return new Placement(previous, true);
        }
    }

    public record Placement(Order order, boolean replayed) {}

    public static final class RequestConflict extends RuntimeException {}

    public Optional<Order> update(long id, OrderRequest request) {
        if (writes.modify(id, () -> repository.update(id, request))) {
            return repository.find(id);
        }
        checkProtectedOrder(id);
        return Optional.empty();
    }

    public boolean delete(long id) {
        if (writes.modify(id, () -> repository.delete(id))) {
            return true;
        }
        checkProtectedOrder(id);
        return false;
    }

    private void checkProtectedOrder(long id) {
        if (repository.find(id).isPresent()) {
            throw new ProtectedOrder();
        }
    }

    public static final class ProtectedOrder extends RuntimeException {}
}
