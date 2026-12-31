package lab.ecommerce.order.shop;

import java.util.List;
import lab.ecommerce.order.domain.sales.Sale.*;
import lab.ecommerce.platform.Checks;
import lab.ecommerce.platform.Contracts.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import static lab.ecommerce.order.domain.sales.Sale.Status.*;
import static lab.ecommerce.platform.Checks.*;

/** Local transactions only. Each committed work state is a durable instruction for the coordinator. */
@Repository
public class SalesLedger {
    private final JdbcClient db;
    private final Checkout checkout;
    private final long ttl;
    public SalesLedger(JdbcClient db, Checkout checkout, @Value("${commerce.payment.ttl-seconds:900}") long seconds) {
        this.db=db; this.checkout=checkout;
        require(seconds>=2 && seconds<=86400,"付款期限无效");
        ttl=seconds*1000;
    }

    public String replay(String buyer, String request, String quote, String note) {
        return db.sql("SELECT order_id,quote_id,note FROM sales_order WHERE customer_id=? AND request_id=?")
                .params(buyer,request).query((rs,n)->{
                    if (!quote.equals(rs.getString("quote_id")) || !note.equals(rs.getString("note")))
                        throw conflict("幂等键已用于另一请求");
                    return rs.getString("order_id");
                }).optional().orElse(null);
    }

    @Transactional
    public String create(Quote quote, String request, String note) {
        String order = id();
        long time = now();
        if (quote.expiresAt()<=time) throw conflict("报价已过期");
        var amount = quote.amount();
        db.sql("""
                INSERT INTO sales_order(order_id,customer_id,quote_id,request_id,warehouse_code,address_snapshot,
                    currency,subtotal_cents,discount_cents,freight_cents,total_cents,status,note,expires_at,created_at,
                    updated_at,version,retry_at,attempts)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,'RESERVING',?,?,?,?,0,?,0)
                """).params(order,quote.customerId(),quote.quoteId(),request,quote.warehouseCode(),checkout.encode(quote.address()),
                amount.currency(),amount.subtotalCents(),amount.discountCents(),amount.freightCents(),amount.totalCents(),
                note,time+ttl,time,time,time).update();
        for (Line line : quote.lines()) {
            db.sql("""
                    INSERT INTO sales_line(order_id,sku_id,product_id,sku_code,title,variant,image_url,weight_grams,
                        quantity,list_price_cents,unit_price_cents,discount_cents,total_cents,cart_revision,campaign_id)
                    VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                    """).params(order,line.skuId(),line.productId(),line.skuCode(),line.title(),line.variant(),
                    line.imageUrl(),line.weightGrams(),line.quantity(),line.listPriceCents(),line.unitPriceCents(),
                    line.discountCents(),line.totalCents(),line.cartRevision(),line.campaignId()).update();
        }
        event(order,0,RESERVING);
        return order;
    }

    public List<Header> list(String buyer, int page) {
        require(page>=0 && page<=100000,"分页错误");
        String suffix = " ORDER BY created_at DESC,order_id LIMIT 30 OFFSET ?";
        var query = buyer==null ? db.sql("SELECT * FROM sales_order"+suffix).param(page*30) :
                db.sql("SELECT * FROM sales_order WHERE customer_id=?"+suffix).params(buyer,page*30);
        return query.query(Header.class).list();
    }

    public Header header(String order, String buyer) {
        var header = db.sql("SELECT * FROM sales_order WHERE order_id=?").param(uuid(order))
                .query(Header.class).optional().orElseThrow(Checks::missing);
        if (buyer!=null && !buyer.equals(header.customerId())) throw missing();
        return header;
    }

    @Transactional(readOnly=true)
    public Detail detail(String order,String buyer) {
        var h = header(order,buyer);
        var address = db.sql("SELECT address_snapshot FROM sales_order WHERE order_id=?").param(order).query(String.class).single();
        var lines = db.sql("SELECT * FROM sales_line WHERE order_id=? ORDER BY sku_id").param(order).query(Line.class).list();
        var events = db.sql("SELECT * FROM sales_event WHERE order_id=? ORDER BY version").param(order).query(Event.class).list();
        var after = db.sql("SELECT * FROM after_sale WHERE order_id=?").param(order).query(AfterSale.class).optional();
        return new Detail(h,checkout.decode(address,Address.class),lines,events,after.orElse(null));
    }

    private void event(String order,long version,Status status) {
        long time = now();
        db.sql("INSERT INTO sales_event(order_id,version,status,occurred_at,notify_at) VALUES(?,?,?,?,?)")
                .params(order,version,status.name(),time,status.work()?null:time).update();
    }

    @Transactional
    public void transition(Header h,Status target) {
        if (!h.status().allows(target)) throw conflict("非法订单状态转换");
        Long next = target==PENDING_PAYMENT ? Long.valueOf(h.expiresAt()) : target.work() ? Long.valueOf(now()) : null;
        String deadline = target==CHARGING ? " AND expires_at>?" : "";
        var sql = db.sql("""
                UPDATE sales_order SET status=?,version=version+1,updated_at=?,retry_at=?,attempts=0,last_error=NULL
                WHERE order_id=? AND status=? AND version=?
                """ + deadline).params(target.name(),now(),next,h.orderId(),h.status().name(),h.version());
        if (target==CHARGING) sql.param(now());
        if (sql.update()!=1) throw conflict("订单状态已变化或支付已过期");
        event(h.orderId(),h.version()+1,target);
        if (h.status()==DISPATCHING && target==PAID) {
            db.sql("UPDATE sales_order SET carrier=NULL,tracking_number=NULL WHERE order_id=?")
                    .param(h.orderId()).update();
        }
        if (target==PENDING_PAYMENT) {
            db.sql("""
                    DELETE FROM cart_item WHERE customer_id=? AND revision IN
                        (SELECT cart_revision FROM sales_line WHERE order_id=? AND cart_revision IS NOT NULL)
                    """).params(h.customerId(),h.orderId()).update();
        }
        if (target==REFUNDED) db.sql("UPDATE after_sale SET status='REFUNDED',updated_at=? WHERE order_id=?")
                .params(now(),h.orderId()).update();
    }

    @Transactional
    public void ship(Header h,Tracking tracking) {
        if (h.status()!=PAID) throw conflict("仅已支付待发货订单可发货");
        transition(h,DISPATCHING);
        db.sql("UPDATE sales_order SET carrier=?,tracking_number=? WHERE order_id=?")
                .params(tracking.carrier(),tracking.trackingNumber(),h.orderId()).update();
    }

    @Transactional
    public void requestReturn(Header h,String reason) {
        if (h.status()!=COMPLETED) throw conflict("仅签收后可申请退货");
        transition(h,RETURN_REQUESTED);
        if (db.sql("""
                UPDATE after_sale SET reason=?,status='REQUESTED',decision=NULL,updated_at=?
                WHERE order_id=? AND status='REJECTED'
                """).params(text(reason,240),now(),h.orderId()).update()==1) return;
        db.sql("""
                INSERT INTO after_sale(case_id,order_id,reason,refund_cents,status,created_at,updated_at)
                VALUES(?,?,?,?,'REQUESTED',?,?)
                """).params(id(),h.orderId(),text(reason,240),h.totalCents(),now(),now()).update();
    }

    @Transactional
    public void decide(Header h,boolean accepted,String decision) {
        if (h.status()!=RETURN_REQUESTED) throw conflict("没有待审核的退货");
        transition(h,accepted ? RESTOCKING : COMPLETED);
        db.sql("UPDATE after_sale SET status=?,decision=?,updated_at=? WHERE order_id=?")
                .params(accepted ? "ACCEPTED":"REJECTED",text(decision,240),now(),h.orderId()).update();
    }

    public List<String> due() {
        return db.sql("SELECT order_id FROM sales_order WHERE retry_at<=? ORDER BY retry_at LIMIT 50")
                .param(now()).query(String.class).list();
    }

    public boolean claim(Header h) {
        long time=now();
        return db.sql("UPDATE sales_order SET retry_at=?,attempts=attempts+1 WHERE order_id=? AND version=? AND retry_at<=?")
                .params(time+30000,h.orderId(),h.version(),time).update()==1;
    }

    public void retry(Header h,String message) {
        long delay = Math.min(300000,2000L << Math.min(8,h.attempts()));
        db.sql("UPDATE sales_order SET retry_at=?,last_error=? WHERE order_id=? AND version=?")
                .params(now()+delay,message,h.orderId(),h.version()).update();
    }
}
