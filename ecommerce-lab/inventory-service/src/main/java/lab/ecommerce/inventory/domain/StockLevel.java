package lab.ecommerce.inventory.domain;

/** Quantity is sellable stock. Reserved units are already excluded. */
public record StockLevel(long productId, int quantity, String warehouseCode, int reservedQuantity,
                         int reorderPoint, long version, Long updatedAt) {
    public long onHand() {
        return (long) quantity + reservedQuantity;
    }

    public boolean lowStock() {
        return quantity <= reorderPoint;
    }
}
