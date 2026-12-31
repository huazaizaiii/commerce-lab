package lab.ecommerce.fulfillment.domain;

public record Fulfillment(String fulfillmentId, String orderId, String warehouseCode, String status,
                          String carrier, String trackingNumber, long createdAt, Long shippedAt, Long deliveredAt) {
    public boolean ready() { return "READY".equals(status); }
    public boolean shipped() { return "SHIPPED".equals(status); }
}
