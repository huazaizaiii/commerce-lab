package lab.ecommerce.order.shop;

import lab.ecommerce.platform.Contracts.OrderNotice;
import lab.ecommerce.platform.Peers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import static lab.ecommerce.platform.Checks.now;
import static lab.ecommerce.platform.Peers.Service.CUSTOMER;

/** sales_event doubles as a transactional outbox. Deduplication happens in the recipient's database. */
@Component
public class OrderNotifications {
    private static final Logger LOG = LoggerFactory.getLogger(OrderNotifications.class);
    private final JdbcClient db;
    private final Peers peers;
    public OrderNotifications(JdbcClient db, Peers peers) { this.db=db; this.peers=peers; }
    public record Pending(String customerId,String orderId,long version,String status,long occurredAt,int deliveryAttempts) {}

    @Scheduled(fixedDelayString="${commerce.notifications.ms:2000}")
    public void publish() {
        var events = db.sql("""
                SELECT o.customer_id,e.order_id,e.version,e.status,e.occurred_at,e.delivery_attempts
                FROM sales_event e JOIN sales_order o ON o.order_id=e.order_id
                WHERE e.notify_at<=? ORDER BY e.notify_at,e.version LIMIT 40
                """).param(now()).query(Pending.class).list();
        for (Pending e : events) {
            if (db.sql("""
                    UPDATE sales_event SET notify_at=?,delivery_attempts=delivery_attempts+1
                    WHERE order_id=? AND version=? AND notify_at<=?
                    """).params(now()+30000,e.orderId(),e.version(),now()).update()!=1) continue;
            try {
                String subject = switch (e.status()) {
                    case "REJECTED" -> "订单未能预占库存";
                    case "PENDING_PAYMENT" -> "订单已提交，请及时付款";
                    case "CANCELLED" -> "订单已取消，预占已释放";
                    case "PAID" -> "支付成功，等待发货";
                    case "SHIPPED" -> "包裹已发出";
                    case "COMPLETED" -> "订单已完成";
                    case "RETURN_REQUESTED" -> "退货申请待验收";
                    case "REFUNDED" -> "退款已完成";
                    default -> throw new IllegalStateException(e.status());
                };
                peers.send(CUSTOMER,"notices",new OrderNotice(e.customerId(),e.orderId(),e.version(),e.status(),subject,e.occurredAt()));
                db.sql("UPDATE sales_event SET notify_at=NULL,notified_at=? WHERE order_id=? AND version=?")
                        .params(now(),e.orderId(),e.version()).update();
            } catch (RuntimeException ex) {
                LOG.warn("Inbox delivery deferred for {} v{}", e.orderId(),e.version());
                long delay = Math.min(300000,2000L << Math.min(8,e.deliveryAttempts()));
                db.sql("UPDATE sales_event SET notify_at=? WHERE order_id=? AND version=? AND notified_at IS NULL")
                        .params(now()+delay,e.orderId(),e.version()).update();
            }
        }
    }
}
