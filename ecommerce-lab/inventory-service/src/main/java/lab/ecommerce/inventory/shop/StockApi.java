package lab.ecommerce.inventory.shop;

import java.util.Comparator;
import java.util.List;
import lab.ecommerce.inventory.domain.StockReservation;
import lab.ecommerce.inventory.domain.StockReservation.*;
import lab.ecommerce.platform.Checks;
import lab.ecommerce.platform.Peers;
import lab.ecommerce.platform.Contracts.Item;
import lab.ecommerce.platform.Contracts.Reservation;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.bind.annotation.*;
import static lab.ecommerce.platform.Checks.*;

@RestController
@RequestMapping("/v2")
public class StockApi {
    private final JdbcClient db;
    private final Peers peers;
    private final TransactionTemplate adjustments;
    public StockApi(JdbcClient db, Peers peers, PlatformTransactionManager transactions) {
        this.db = db;
        this.peers = peers;
        this.adjustments = new TransactionTemplate(transactions);
        this.adjustments.setIsolationLevel(Isolation.READ_COMMITTED.value());
    }

    public record Adjustment(String skuId, String warehouseCode, int delta, int reorderPoint, String reason) {}

    @PostMapping("/admin/stock")
    public Balance adjust(@RequestHeader("Idempotency-Key") String requestId, @RequestBody Adjustment body) {
        String sku = uuid(body.skuId()), warehouse = code(body.warehouseCode()), reason = text(body.reason(),160);
        require(body.delta()!=0 && Math.abs((long)body.delta())<=100000000 && body.reorderPoint()>=0,"库存调整无效");
        var prior = db.sql("SELECT * FROM stock_adjustment WHERE request_id=?")
                .param(key(requestId)).query(Adjustment.class).optional();
        if (prior.isPresent()) {
            if (!prior.get().equals(new Adjustment(sku,warehouse,body.delta(),body.reorderPoint(),reason)))
                throw conflict("库存调整请求标识冲突");
            return balance(sku,warehouse);
        }
        peers.send(Peers.Service.CATALOG,"skus/"+sku+"/verify",java.util.Map.of());
        return adjustments.execute(tx -> applyAdjustment(requestId,sku,warehouse,reason,body));
    }

    private Balance applyAdjustment(String requestId,String sku,String warehouse,String reason,Adjustment body) {
        db.sql("""
                INSERT INTO stock_adjustment(request_id,sku_id,warehouse_code,delta,reorder_point,reason,created_at)
                VALUES(?,?,?,?,?,?,?)
                """).params(requestId,sku,warehouse,body.delta(),body.reorderPoint(),reason,now()).update();
        if (db.sql("SELECT sku_id FROM sku_stock WHERE sku_id=? AND warehouse_code=? FOR UPDATE")
                .params(sku,warehouse).query(String.class).optional().isEmpty()) {
            db.sql("INSERT INTO sku_stock(sku_id,warehouse_code,available,reserved,reorder_point,version,updated_at) VALUES(?,?,0,0,?,0,?)")
                    .params(sku,warehouse,body.reorderPoint(),now()).update();
        } else {
            db.sql("UPDATE sku_stock SET reorder_point=? WHERE sku_id=? AND warehouse_code=?")
                    .params(body.reorderPoint(),sku,warehouse).update();
        }
        move(requestId,sku,warehouse,"ADJUST",body.delta(),0,reason);
        return balance(sku,warehouse);
    }

    @GetMapping("/admin/stock/{sku}/movements")
    public List<Movement> history(@PathVariable String sku) {
        return db.sql("SELECT * FROM stock_movement WHERE sku_id=? ORDER BY created_at DESC LIMIT 100")
                .param(uuid(sku)).query(Movement.class).list();
    }

    @GetMapping("/admin/stock/{sku}")
    public Balance balance(@PathVariable String sku, @RequestParam(defaultValue="MAIN") String warehouse) {
        return db.sql("SELECT * FROM sku_stock WHERE sku_id=? AND warehouse_code=?")
                .params(uuid(sku),code(warehouse)).query(Balance.class).optional().orElseThrow(Checks::missing);
    }

    @PostMapping("/internal/reservations")
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void hold(@RequestBody Reservation body) {
        String order = uuid(body.orderId()), warehouse = code(body.warehouseCode());
        require(body.items()!=null && !body.items().isEmpty() && body.items().size()<=50 &&
                body.items().stream().noneMatch(java.util.Objects::isNull),"缺少预占明细");
        // Acquire balance locks in a consistent order across all checkout requests.
        var lines = body.items().stream().sorted(Comparator.comparing(Item::skuId)).toList();
        var prior = lock(order);
        if (prior!=null) {
            if (!warehouse.equals(prior.warehouseCode()) || prior.expiresAt()!=body.expiresAt() || !lines.equals(items(order)))
                throw conflict("重复预占参数不一致");
            return;
        }
        if (body.expiresAt()<=now()) throw conflict("预占请求已过期");
        try {
            db.sql("INSERT INTO stock_reservation(order_id,warehouse_code,state,expires_at,created_at,updated_at) VALUES(?,?,'HELD',?,?,?)")
                    .params(order,warehouse,body.expiresAt(),now(),now()).update();
        } catch (org.springframework.dao.DuplicateKeyException concurrentReplay) {
            // Another worker committed the same reservation after our lookup. Re-read on retry.
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"正在确认预占结果");
        }
        for (Item item:lines) {
            db.sql("INSERT INTO reservation_item(order_id,sku_id,quantity) VALUES(?,?,?)")
                    .params(order,item.skuId(),item.quantity()).update();
            move(order,item.skuId(),warehouse,"HOLD",-item.quantity(),item.quantity(),"下单预占");
        }
    }

    @PostMapping("/internal/reservations/{order}/{action}")
    @Transactional
    public void transition(@PathVariable String order, @PathVariable Action action) {
        var current = lock(uuid(order));
        if (current==null) throw missing();
        if (current.state()==action.to) return;
        if (current.state()!=action.from) throw conflict("预占状态冲突");
        db.sql("UPDATE stock_reservation SET state=?,updated_at=? WHERE order_id=?")
                .params(action.to.name(),now(),order).update();
        if (action==Action.CONFIRM) return;
        for (Item item:items(order)) {
            move(order,item.skuId(),current.warehouseCode(),action.name(),
                    action.available*item.quantity(),action.reserved*item.quantity(),action.name());
        }
    }

    private List<Item> items(String order) {
        return db.sql("SELECT sku_id,quantity FROM reservation_item WHERE order_id=? ORDER BY sku_id")
                .param(order).query(Item.class).list();
    }

    private StockReservation lock(String order) {
        return db.sql("SELECT * FROM stock_reservation WHERE order_id=? FOR UPDATE").param(order)
                .query(StockReservation.class).optional().orElse(null);
    }

    private void move(String reference, String sku, String warehouse, String action, int available, int reserved, String reason) {
        if (db.sql("""
                UPDATE sku_stock SET available=available+?,reserved=reserved+?,version=version+1,updated_at=?
                WHERE sku_id=? AND warehouse_code=? AND available+?>=0 AND reserved+?>=0 AND available+reserved+?<=100000000
                """).params(available,reserved,now(),sku,warehouse,available,reserved,available+reserved).update()!=1)
            throw conflict("可用库存不足、超出容量或仓库不存在");
        db.sql("""
                INSERT INTO stock_movement(movement_id,reference_id,sku_id,warehouse_code,action_type,available_delta,
                    reserved_delta,reason,created_at) VALUES(?,?,?,?,?,?,?,?,?)
                """).params(id(),reference,sku,warehouse,action,available,reserved,reason,now()).update();
    }
}
