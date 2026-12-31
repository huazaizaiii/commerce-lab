package lab.ecommerce.customer;

import java.util.List;
import lab.ecommerce.platform.Contracts.OrderNotice;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import static lab.ecommerce.platform.Checks.*;

@RestController
@RequestMapping("/v2")
public class Inbox {
    private final JdbcClient db;
    public Inbox(JdbcClient db) { this.db=db; }
    public record Message(String messageId, String orderId, long eventVersion, String eventType,
                          String subject, long occurredAt, long createdAt, Long readAt) {}

    @PostMapping("/internal/notices")
    public void accept(@RequestBody OrderNotice body) {
        try {
            db.sql("""
                    INSERT INTO inbox_message(message_id,customer_id,order_id,event_version,event_type,subject,occurred_at,created_at)
                    VALUES(?,?,?,?,?,?,?,?)
                    """).params(id(),uuid(body.customerId()),uuid(body.orderId()),body.eventVersion(),
                    text(body.eventType(),24),text(body.subject(),80),body.occurredAt(),now()).update();
        } catch (DuplicateKeyException duplicate) {
            if (db.sql("""
                    SELECT message_id FROM inbox_message WHERE order_id=? AND event_version=? AND customer_id=?
                        AND event_type=? AND subject=? AND occurred_at=?
                    """).params(body.orderId(),body.eventVersion(),body.customerId(),body.eventType(),body.subject(),body.occurredAt())
                    .query(String.class).optional().isEmpty()) throw conflict("事件冲突");
        }
    }

    @GetMapping("/me/inbox")
    public List<Message> inbox(@RequestAttribute String buyer) {
        return db.sql("""
                SELECT * FROM inbox_message WHERE customer_id=? ORDER BY occurred_at DESC, event_version DESC LIMIT 100
                """).param(buyer).query(Message.class).list();
    }

    @PutMapping("/me/inbox/{message}/read")
    public void read(@RequestAttribute String buyer, @PathVariable String message) {
        db.sql("UPDATE inbox_message SET read_at=COALESCE(read_at,?) WHERE message_id=? AND customer_id=?")
                .params(now(),uuid(message),buyer).update();
    }
}
