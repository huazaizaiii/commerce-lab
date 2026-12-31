package lab.ecommerce.order.domain.sales;

import java.util.List;
import lab.ecommerce.platform.Contracts.Offer;
import org.junit.jupiter.api.Test;
import static lab.ecommerce.order.domain.sales.Sale.Status.*;
import static org.junit.jupiter.api.Assertions.*;

class SaleTest {
    @Test void noUnpaidShipmentOrResurrection() {
        assertFalse(PENDING_PAYMENT.allows(SHIPPED));
        assertFalse(CHARGING.allows(CANCELLING));
        assertFalse(PAID.allows(CHARGING));
        for (var terminal : List.of(CANCELLED,REFUNDED,REJECTED)) {
            for (var target : values()) assertFalse(terminal.allows(target));
        }
    }

    @Test void everyNonTerminalStateHasAnExit() {
        for (var state : values()) {
            if (List.of(CANCELLED,REFUNDED,REJECTED).contains(state)) continue;
            assertTrue(java.util.Arrays.stream(values()).anyMatch(state::allows),state.name());
        }
    }

    @Test void freeShippingThresholdUsesDiscountedAmountAndNoFloatingPoint() {
        var offer = new Offer("sku","product","示例","A","红","",100,1199,999,"CNY",1,"campaign");
        var lines = List.of(Sale.Line.priced(offer,3,null));
        var amount = Sale.Amount.calculate(lines,600,3000);
        assertEquals(3597,amount.subtotalCents());
        assertEquals(600,amount.discountCents());
        assertEquals(600,amount.freightCents());
        assertEquals(3597,amount.totalCents());
        assertEquals(2997,Sale.Amount.calculate(lines,600,2997).totalCents());
        assertThrows(ArithmeticException.class,()->Sale.Amount.calculate(lines,Long.MAX_VALUE,3000));
    }
}
