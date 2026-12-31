package lab.ecommerce.order.shop;

import java.util.List;
import lab.ecommerce.order.domain.sales.Sale.*;
import lab.ecommerce.platform.Contracts.Tracking;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.*;

import static lab.ecommerce.order.domain.sales.Sale.Status.*;
import static lab.ecommerce.platform.Checks.*;

@RestController
@RequestMapping("/v2")
public class OrdersApi {
    private final SalesLedger ledger;
    private final Checkout checkout;
    private final OrderCoordinator coordinator;
    private final boolean mock;

    public OrdersApi(SalesLedger ledger, Checkout checkout, OrderCoordinator coordinator,
                     @Value("${commerce.mock.enabled:false}") boolean mock) {
        this.ledger=ledger; this.checkout=checkout; this.coordinator=coordinator; this.mock=mock;
    }

    public record Submit(String quoteId, String note) {}
    public record ReturnRequest(String reason) {}
    public record Inspection(boolean receivedAndResellable, String decision) {}

    @GetMapping("/shop/config")
    public java.util.Map<String,Boolean> settings() { return java.util.Map.of("mockEnabled",mock); }

    @PostMapping("/me/orders")
    public Detail submit(@RequestAttribute String buyer, @RequestHeader("Idempotency-Key") String requestId,
                         @RequestBody Submit body) {
        String quoteId=uuid(body.quoteId()), note=optional(body.note(),240);
        String order = ledger.replay(buyer,key(requestId),quoteId,note);
        if (order==null) {
            try {
                order = ledger.create(checkout.verify(buyer,quoteId), requestId,note);
            } catch (DuplicateKeyException e) {
                order = ledger.replay(buyer,requestId,quoteId,note);
                if (order==null) throw conflict("报价已经提交");
            }
        }
        return progress(order,buyer);
    }

    @GetMapping("/me/orders")
    public List<Header> mine(@RequestAttribute String buyer,@RequestParam(defaultValue="0") int page) {
        return ledger.list(buyer,page);
    }

    @GetMapping("/me/orders/{order}")
    public Detail get(@RequestAttribute String buyer,@PathVariable String order) { return ledger.detail(order,buyer); }

    @PostMapping("/me/orders/{order}/mock-pay")
    public Detail pay(@RequestAttribute String buyer,@PathVariable String order) {
        if (!mock) throw missing();
        Header h=ledger.header(order,buyer);
        switch(h.status()) {
            case PENDING_PAYMENT -> ledger.transition(h,CHARGING);
            case CHARGING, CONFIRMING, ALLOCATING, PAID -> { }
            default -> throw conflict("订单不可支付");
        }
        return progress(order,buyer);
    }

    @PostMapping("/me/orders/{order}/cancel")
    public Detail cancel(@RequestAttribute String buyer,@PathVariable String order) {
        Header h=ledger.header(order,buyer);
        if (h.status()==PENDING_PAYMENT) ledger.transition(h,CANCELLING);
        else if (h.status()!=CANCELLING && h.status()!=CANCELLED) throw conflict("不可取消");
        return progress(order,buyer);
    }

    @PostMapping("/me/orders/{order}/receive")
    public Detail receive(@RequestAttribute String buyer,@PathVariable String order) {
        Header h=ledger.header(order,buyer);
        if (h.status()==SHIPPED) ledger.transition(h,RECEIVING);
        else if (h.status()!=RECEIVING && h.status()!=COMPLETED) throw conflict("尚未发货");
        return progress(order,buyer);
    }

    @PostMapping("/me/orders/{order}/returns")
    public Detail request(@RequestAttribute String buyer,@PathVariable String order,@RequestBody ReturnRequest input) {
        ledger.requestReturn(ledger.header(order,buyer),input.reason());
        return ledger.detail(order,buyer);
    }

    @GetMapping("/admin/orders")
    public List<Header> list(@RequestParam(defaultValue="0") int page) { return ledger.list(null,page); }

    @GetMapping("/admin/orders/{order}")
    public Detail detail(@PathVariable String order) { return ledger.detail(order,null); }

    @PostMapping("/admin/orders/{order}/ship")
    public Detail ship(@PathVariable String order,@RequestBody Tracking tracking) {
        var h=ledger.header(order,null);
        if (h.status()==PAID) ledger.ship(h,tracking);
        else if (!tracking.carrier().equals(h.carrier()) || !tracking.trackingNumber().equals(h.trackingNumber()))
            throw conflict("发货条件不满足或运单冲突");
        var result = progress(order,null);
        if (result.order().status()==PAID) throw conflict("运单号已被使用");
        return result;
    }

    @PostMapping("/admin/orders/{order}/inspection")
    public Detail decide(@PathVariable String order,@RequestBody Inspection input) {
        ledger.decide(ledger.header(order,null),input.receivedAndResellable(),input.decision());
        return progress(order,null);
    }

    private Detail progress(String order,String buyer) {
        coordinator.advance(order);
        return ledger.detail(order,buyer);
    }
}
