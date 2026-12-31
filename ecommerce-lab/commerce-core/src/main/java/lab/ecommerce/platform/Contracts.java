package lab.ecommerce.platform;

import java.util.List;
import static lab.ecommerce.platform.Checks.*;

/** Serialized service contracts only. Each service owns its state and invariants. */
public final class Contracts {
    private Contracts() {}
    public record Principal(String customerId) {}
    public record OrderNotice(String customerId, String orderId, long eventVersion, String eventType,
                              String subject, long occurredAt) {}
    public record Address(String addressId, String customerId, String recipient, String phone,
                          String countryCode, String province, String city, String district,
                          String street, String postalCode, boolean isDefault, long createdAt) {}
    public record Offer(String skuId, String productId, String title, String skuCode, String variant,
                        String imageUrl, int weightGrams, long listPriceCents, long unitPriceCents,
                        String currency, long version, String campaignId) {}
    public record Item(String skuId, int quantity) {
        public Item {
            uuid(skuId);
            require(quantity > 0 && quantity <= 99, "数量须在 1 到 99 之间");
        }
    }
    public record Reservation(String orderId, String warehouseCode, long expiresAt, List<Item> items) {}
    public record Charge(String orderId, String customerId, String currency, long amountCents) {}
    public record Reimbursement(String refundId, String orderId, long amountCents, String reason) {}
    public record Dispatch(String orderId, String warehouseCode, Address address, List<Item> items) {}
    public record Tracking(String carrier, String trackingNumber) {
        public Tracking {
            carrier = code(carrier);
            trackingNumber = code(trackingNumber);
        }
    }
}
