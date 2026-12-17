package lab.ecommerce.detail;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

record ChangeOutbox(JdbcTemplate jdbc) {
    record Event(String token, long id, boolean creation) {}

    Event append(long id, boolean creation) {
        Event event = new Event(UUID.randomUUID().toString(), id, creation);
        jdbc.update("INSERT INTO detail_outbox(event_id,entity_id,is_creation) VALUES (?,?,?)",
                event.token(), id, creation);
        return event;
    }

    List<Event> pending() {
        return jdbc.query("""
                SELECT event_id,entity_id,is_creation FROM detail_outbox
                ORDER BY recorded_at,event_id LIMIT 100
                """, (rs, row) -> new Event(rs.getString(1), rs.getLong(2), rs.getBoolean(3)));
    }

    void acknowledge(Event event) {
        jdbc.update("DELETE FROM detail_outbox WHERE event_id=?", event.token());
    }
}
