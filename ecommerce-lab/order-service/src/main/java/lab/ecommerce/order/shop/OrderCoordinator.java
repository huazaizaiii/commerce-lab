package lab.ecommerce.order.shop;

import java.util.Map;
import lab.ecommerce.order.domain.sales.Sale.*;
import lab.ecommerce.platform.Contracts.*;
import lab.ecommerce.platform.Peers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static lab.ecommerce.order.domain.sales.Sale.Status.*;
import static lab.ecommerce.platform.Checks.now;
import static lab.ecommerce.platform.Peers.Service.*;

@Service
@EnableScheduling
public class OrderCoordinator {
    private static final Logger LOG = LoggerFactory.getLogger(OrderCoordinator.class);
    private final SalesLedger ledger;
    private final Peers peers;
    public OrderCoordinator(SalesLedger ledger, Peers peers) {
        this.ledger=ledger; this.peers=peers;
    }

    @Scheduled(fixedDelayString="${commerce.recovery.ms:3000}")
    public void recover() {
        for (String order:ledger.due()) {
            try { advance(order); }
            catch (RuntimeException failure) { LOG.warn("Recovery failed for {}",order,failure); }
        }
    }

    // Never hold an order database transaction while calling another service.
    public void advance(String order) {
        for (int step=0;step<6;step++) {
            Detail detail=ledger.detail(order,null);
            Header h=detail.order();
            if (h.status()==PENDING_PAYMENT && h.expiresAt()<=now()) {
                ledger.transition(h,CANCELLING);
                continue;
            }
            if (!h.status().work() || !ledger.claim(h)) return;
            try {
                Status next = execute(detail);
                ledger.transition(h,next);
            } catch (RuntimeException ex) {
                ledger.retry(h,"等待重试 "+h.status());
                LOG.warn("Order {} step {} deferred ({})",order,h.status(),ex.getClass().getSimpleName());
                return;
            }
        }
    }

    private Status execute(Detail detail) {
        var h = detail.order();
        String order = h.orderId(), stock = "reservations/"+order+"/", dispatch = "fulfillments/"+order+"/";
        return switch (h.status()) {
            case RESERVING -> {
                try {
                    peers.send(INVENTORY,"reservations",new Reservation(order,h.warehouseCode(),h.expiresAt(),detail.items()));
                } catch (ResponseStatusException ex) {
                    if (ex.getStatusCode().value()==409) yield REJECTED;
                    throw ex;
                }
                yield PENDING_PAYMENT;
            }
            case CANCELLING -> { peers.send(INVENTORY,stock+"RELEASE",Map.of()); yield CANCELLED; }
            case CHARGING -> {
                peers.send(PAYMENT,"mock-charge",new Charge(order,h.customerId(),h.currency(),h.totalCents()));
                yield CONFIRMING;
            }
            case CONFIRMING -> { peers.send(INVENTORY,stock+"CONFIRM",Map.of()); yield ALLOCATING; }
            case ALLOCATING -> {
                peers.send(FULFILLMENT,"fulfillments",new Dispatch(order,h.warehouseCode(),detail.address(),detail.items()));
                yield PAID;
            }
            case DISPATCHING -> {
                try {
                    peers.send(FULFILLMENT,dispatch+"ship",new Tracking(h.carrier(),h.trackingNumber()));
                } catch (ResponseStatusException ex) {
                    if (ex.getStatusCode().value()==409) yield PAID;
                    throw ex;
                }
                yield DEDUCTING;
            }
            case DEDUCTING -> { peers.send(INVENTORY,stock+"SHIP",Map.of()); yield SHIPPED; }
            case RECEIVING -> { peers.send(FULFILLMENT,dispatch+"deliver",Map.of()); yield COMPLETED; }
            case RESTOCKING -> { peers.send(INVENTORY,stock+"RETURN",Map.of()); yield REFUNDING; }
            case REFUNDING -> {
                var after = detail.afterSale();
                peers.send(PAYMENT,"refunds",new Reimbursement(after.caseId(),order,after.refundCents(),after.reason()));
                yield REFUNDED;
            }
            default -> throw new IllegalStateException("No work for "+h.status());
        };
    }
}
