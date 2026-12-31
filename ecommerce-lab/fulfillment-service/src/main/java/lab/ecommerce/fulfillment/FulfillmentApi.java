package lab.ecommerce.fulfillment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import lab.ecommerce.fulfillment.domain.Fulfillment;
import lab.ecommerce.platform.Checks;
import lab.ecommerce.platform.Contracts.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static lab.ecommerce.platform.Checks.*;

@RestController
@RequestMapping("/v2")
public class FulfillmentApi {
    private final JdbcClient db;
    private final ObjectMapper json;

    public FulfillmentApi(JdbcClient db, ObjectMapper json) { this.db=db; this.json=json; }
    public record Shipment(Fulfillment fulfillment, Address address, List<Item> items) {}

    @GetMapping("/admin/fulfillments/{order}")
    public Shipment lookup(@PathVariable String order) {
        Fulfillment f = find(order,false);
        if (f==null) throw missing();
        var address = db.sql("SELECT address_snapshot FROM fulfillment WHERE order_id=?").param(order).query(String.class).single();
        var lines = db.sql("SELECT sku_id,quantity FROM fulfillment_line WHERE fulfillment_id=? ORDER BY sku_id")
                .param(f.fulfillmentId()).query(Item.class).list();
        try { return new Shipment(f,json.readValue(address,Address.class),lines); }
        catch (JsonProcessingException error) { throw new IllegalStateException(error); }
    }

    @PostMapping("/internal/fulfillments")
    @Transactional
    public void create(@RequestBody Dispatch dispatch) {
        String order = uuid(dispatch.orderId()), warehouse = code(dispatch.warehouseCode());
        require(dispatch.address()!=null && dispatch.items()!=null && !dispatch.items().isEmpty(),"发货资料不完整");
        if (find(order,false)!=null) {
            var previous = lookup(order);
            if (!previous.fulfillment().warehouseCode().equals(warehouse) || !previous.address().equals(dispatch.address()) ||
                    !previous.items().equals(dispatch.items().stream().sorted(java.util.Comparator.comparing(Item::skuId)).toList()))
                throw conflict("履约请求冲突");
            return;
        }
        String id = id(), snapshot;
        try { snapshot = json.writeValueAsString(dispatch.address()); }
        catch (JsonProcessingException error) { throw new IllegalStateException(error); }
        db.sql("""
                INSERT INTO fulfillment(fulfillment_id,order_id,warehouse_code,address_snapshot,status,created_at)
                VALUES(?,?,?,?,'READY',?)
                """).params(id,order,warehouse,snapshot,now()).update();
        for (Item item:dispatch.items()) db.sql("INSERT INTO fulfillment_line(fulfillment_id,sku_id,quantity) VALUES(?,?,?)")
                .params(id,item.skuId(),item.quantity()).update();
    }

    @PostMapping("/internal/fulfillments/{order}/ship")
    @Transactional
    public void ship(@PathVariable String order, @RequestBody Tracking tracking) {
        var f = find(order,true);
        if (f==null) throw missing();
        if (!f.ready()) {
            if (!tracking.carrier().equals(f.carrier()) || !tracking.trackingNumber().equals(f.trackingNumber()))
                throw conflict("该履约单已有其他运单");
            return;
        }
        db.sql("UPDATE fulfillment SET status='SHIPPED',carrier=?,tracking_number=?,shipped_at=? WHERE order_id=?")
                .params(tracking.carrier(),tracking.trackingNumber(),now(),order).update();
    }

    @PostMapping("/internal/fulfillments/{order}/deliver")
    @Transactional
    public void deliver(@PathVariable String order) {
        var f = find(order,true);
        if (f==null) throw Checks.missing();
        if ("DELIVERED".equals(f.status())) return;
        if (!f.shipped()) throw conflict("尚未发货");
        db.sql("UPDATE fulfillment SET status='DELIVERED',delivered_at=? WHERE order_id=?").params(now(),order).update();
    }

    private Fulfillment find(String order, boolean lock) {
        return db.sql("SELECT fulfillment_id,order_id,warehouse_code,status,carrier,tracking_number,created_at,shipped_at,delivered_at " +
                "FROM fulfillment WHERE order_id=?" + (lock ? " FOR UPDATE" : "")).param(uuid(order))
                .query(Fulfillment.class).optional().orElse(null);
    }
}
