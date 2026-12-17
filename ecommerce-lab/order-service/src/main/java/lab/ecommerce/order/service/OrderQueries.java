package lab.ecommerce.order.service;

import java.util.List;
import java.util.Optional;
import lab.ecommerce.detail.port.DetailReads;
import lab.ecommerce.order.domain.Order;
import lab.ecommerce.order.service.port.OrderRepository;
import org.springframework.stereotype.Service;

@Service
public class OrderQueries {
    private final OrderRepository repository;
    private final DetailReads<Order> cache;

    OrderQueries(OrderRepository repository, DetailReads<Order> cache) {
        this.repository = repository;
        this.cache = cache;
    }

    public Optional<Order> detail(long id) {
        return cache.get(id, repository::find);
    }

    public Optional<Order> find(long id) {
        return repository.find(id);
    }

    public List<Order> list(Long userId, int limit) {
        return repository.list(userId, limit);
    }

    public long count(String keyword, String state) {
        return repository.count(keyword, state);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public OrderRepository.Page page(int page, int size, String keyword, String state, String sort, boolean ascending) {
        return repository.page(page, size, keyword, state, sort, ascending);
    }
}
