package lab.ecommerce.order.service.port;

import java.util.List;
import java.util.Optional;
import lab.ecommerce.order.domain.Order;
import lab.ecommerce.order.domain.OrderRequest;

public interface OrderRepository {
    Order create(OrderRequest request, Order.Status status);
    void bindRequest(long userId, String requestId, long orderId);
    Optional<Order> findByRequest(long userId, String requestId);
    Optional<Order> find(long id);
    List<Order> list(Long userId, int limit);
    boolean update(long id, OrderRequest request);
    boolean delete(long id);

    record Page(List<Order> items, boolean hasNext) {}
    long count(String keyword, String state);
    Page page(int page, int size, String keyword, String state, String sort, boolean ascending);
}
