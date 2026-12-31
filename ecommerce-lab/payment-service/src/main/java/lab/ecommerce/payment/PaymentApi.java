package lab.ecommerce.payment;

import java.util.List;
import lab.ecommerce.payment.domain.Payment;
import lab.ecommerce.payment.domain.Payment.*;
import lab.ecommerce.platform.Checks;
import lab.ecommerce.platform.Contracts.Charge;
import lab.ecommerce.platform.Contracts.Reimbursement;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import static lab.ecommerce.platform.Checks.*;

@RestController
@RequestMapping("/v2")
public class PaymentApi {
    private final JdbcClient db;
    private final boolean simulation;
    public PaymentApi(JdbcClient db, @Value("${commerce.mock.enabled:false}") boolean simulation) {
        this.db = db;
        this.simulation = simulation;
    }

    @PostMapping("/internal/mock-charge")
    @Transactional
    public Payment capture(@RequestBody Charge charge) {
        if (!simulation) throw conflict("模拟支付未启用");
        require("CNY".equals(charge.currency()) && charge.amountCents()>0,"支付金额无效");
        String order = uuid(charge.orderId());
        Payment existing = db.sql("SELECT * FROM payment WHERE order_id=?").param(order).query(Payment.class).optional().orElse(null);
        if (existing!=null) {
            if (!existing.customerId().equals(charge.customerId()) || existing.amountCents()!=charge.amountCents())
                throw conflict("支付参数冲突");
            return existing;
        }
        db.sql("""
                INSERT INTO payment(payment_id,order_id,customer_id,channel,transaction_id,currency,amount_cents,
                        refunded_cents,status,paid_at,updated_at)
                VALUES(?,?,?,'MOCK',?,'CNY',?,0,'SUCCEEDED',?,?)
                """).params(id(),order,uuid(charge.customerId()),"MOCK-"+id(),charge.amountCents(),now(),now()).update();
        return get(order);
    }

    @GetMapping("/admin/payments/{order}")
    public Payment get(@PathVariable String order) {
        return db.sql("SELECT * FROM payment WHERE order_id=?").param(uuid(order)).query(Payment.class)
                .optional().orElseThrow(Checks::missing);
    }

    @PostMapping("/internal/refunds")
    @Transactional
    public Refund refund(@RequestBody Reimbursement request) {
        Payment payment = db.sql("SELECT * FROM payment WHERE order_id=? FOR UPDATE")
                .param(uuid(request.orderId())).query(Payment.class).optional().orElseThrow(Checks::missing);
        if (!simulation || !"MOCK".equals(payment.channel())) throw conflict("渠道未启用");
        String reference = uuid(request.refundId()), reason = text(request.reason(),240);
        var existing = db.sql("SELECT * FROM refund WHERE refund_id=?").param(reference).query(Refund.class).optional();
        if (existing.isPresent()) {
            Refund r = existing.get();
            if (!r.paymentId().equals(payment.paymentId()) || r.amountCents()!=request.amountCents() || !reason.equals(r.reason()))
                throw conflict("退款参数冲突");
            return r;
        }
        if (!payment.canRefund(request.amountCents())) throw conflict("超出可退金额");
        long total = payment.refundedCents()+request.amountCents();
        db.sql("UPDATE payment SET refunded_cents=?,status=?,updated_at=? WHERE payment_id=?")
                .params(total,total==payment.amountCents() ? "REFUNDED" : "PARTIALLY_REFUNDED",now(),payment.paymentId()).update();
        Refund r = new Refund(reference,payment.paymentId(),"RETURN-"+id(),"CNY",request.amountCents(),reason,"SUCCEEDED",now(),now());
        db.sql("""
                INSERT INTO refund(refund_id,payment_id,transaction_id,currency,amount_cents,reason,status,created_at,succeeded_at)
                VALUES(?,?,?,?,?,?,?,?,?)
                """).params(r.refundId(),r.paymentId(),r.transactionId(),r.currency(),r.amountCents(),reason,r.status(),r.createdAt(),r.succeededAt()).update();
        return r;
    }

    @GetMapping("/admin/payments/{order}/refunds")
    public List<Refund> refunds(@PathVariable String order) {
        return db.sql("SELECT * FROM refund WHERE payment_id=? ORDER BY created_at")
                .param(get(order).paymentId()).query(Refund.class).list();
    }

    public record Statement(String transactionId, long amountCents, String currency) {}

    @PostMapping("/admin/reconciliations")
    public Reconciliation check(@RequestBody Statement row) {
        String transaction = text(row.transactionId(),80);
        require("CNY".equals(row.currency()),"币种无效");
        Long amount = db.sql("""
                SELECT amount_cents FROM payment WHERE transaction_id=?
                UNION ALL SELECT -amount_cents FROM refund WHERE transaction_id=?
                """).params(transaction,transaction).query(Long.class).optional().orElse(null);
        String outcome = amount==null ? "MISSING" : amount==row.amountCents() ? "MATCHED" : "DISCREPANCY";
        Reconciliation result = new Reconciliation(id(),transaction,row.amountCents(),amount,row.currency(),outcome,now());
        db.sql("""
                INSERT INTO reconciliation(reconciliation_id,transaction_id,statement_cents,recorded_cents,currency,outcome,checked_at)
                VALUES(?,?,?,?,?,?,?)
                """).params(result.reconciliationId(),transaction,row.amountCents(),amount,row.currency(),outcome,result.checkedAt()).update();
        return result;
    }
}
