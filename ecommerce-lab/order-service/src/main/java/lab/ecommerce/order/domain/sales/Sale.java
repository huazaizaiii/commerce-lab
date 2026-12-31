package lab.ecommerce.order.domain.sales;

import java.util.List;
import lab.ecommerce.platform.Contracts.Address;
import lab.ecommerce.platform.Contracts.Item;
import lab.ecommerce.platform.Contracts.Offer;

public final class Sale {
    private Sale() {}
    public enum Status {
        RESERVING, REJECTED, PENDING_PAYMENT, CANCELLING, CANCELLED, CHARGING, CONFIRMING, ALLOCATING,
        PAID, DISPATCHING, DEDUCTING, SHIPPED, RECEIVING, COMPLETED, RETURN_REQUESTED, RESTOCKING,
        REFUNDING, REFUNDED;

        public boolean allows(Status next) {
            return switch (this) {
                case RESERVING -> next == PENDING_PAYMENT || next == REJECTED;
                case PENDING_PAYMENT -> next == CHARGING || next == CANCELLING;
                case CANCELLING -> next == CANCELLED;
                case CHARGING -> next == CONFIRMING;
                case CONFIRMING -> next == ALLOCATING;
                case ALLOCATING -> next == PAID;
                case PAID -> next == DISPATCHING;
                case DISPATCHING -> next == DEDUCTING || next == PAID;
                case DEDUCTING -> next == SHIPPED;
                case SHIPPED -> next == RECEIVING;
                case RECEIVING -> next == COMPLETED;
                case COMPLETED -> next == RETURN_REQUESTED;
                case RETURN_REQUESTED -> next == RESTOCKING || next == COMPLETED;
                case RESTOCKING -> next == REFUNDING;
                case REFUNDING -> next == REFUNDED;
                case REJECTED, CANCELLED, REFUNDED -> false;
            };
        }

        public boolean work() {
            return switch (this) {
                case RESERVING, CANCELLING, CHARGING, CONFIRMING, ALLOCATING, DISPATCHING,
                        DEDUCTING, RECEIVING, RESTOCKING, REFUNDING -> true;
                default -> false;
            };
        }
    }
    public record CartItem(String skuId, int quantity, boolean selected, String revision, long updatedAt) {}
    public record Line(String skuId, String productId, String skuCode, String title, String variant, String imageUrl,
                       int weightGrams, int quantity, long listPriceCents, long unitPriceCents, long discountCents,
                       long totalCents, String cartRevision, String campaignId) {
        public static Line priced(Offer sku, int count, String revision) {
            long net = Math.multiplyExact(sku.unitPriceCents(),count);
            return new Line(sku.skuId(),sku.productId(),sku.skuCode(),sku.title(),sku.variant(),sku.imageUrl(),
                    sku.weightGrams(),count,sku.listPriceCents(),sku.unitPriceCents(),
                    Math.multiplyExact(sku.listPriceCents(),count)-net, net,revision,sku.campaignId());
        }
        public Item item() { return new Item(skuId,quantity); }
    }
    public record Amount(String currency, long subtotalCents, long discountCents, long freightCents, long totalCents) {
        public static Amount calculate(List<Line> lines, long freight, long freeAbove) {
            long net = 0, discount = 0;
            for (Line line : lines) {
                net = Math.addExact(net,line.totalCents());
                discount = Math.addExact(discount,line.discountCents());
            }
            long shipping = net>=freeAbove ? 0 : freight;
            return new Amount("CNY",Math.addExact(net,discount),discount,shipping,Math.addExact(net,shipping));
        }
    }
    public record Quote(String quoteId, String customerId, Address address, List<Line> lines, Amount amount,
                        String warehouseCode, boolean fromCart, long createdAt, long expiresAt) {}
    public record Header(String orderId, String customerId, String quoteId, String warehouseCode, String currency,
                         long subtotalCents, long discountCents, long freightCents, long totalCents, Status status,
                         String note, String carrier, String trackingNumber, long expiresAt, long createdAt,
                         long updatedAt, long version, int attempts, String lastError) {}
    public record Event(long version, Status status, long occurredAt) {}
    public record AfterSale(String caseId, String orderId, String reason, long refundCents,
                            String status, String decision, long createdAt, long updatedAt) {}
    public record Detail(Header order, Address address, List<Line> lines, List<Event> events, AfterSale afterSale) {
        public List<Item> items() { return lines.stream().map(Line::item).toList(); }
    }
}
