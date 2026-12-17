package lab.ecommerce.inventory.domain;

public record StockDeduction(long productId, int quantity) {
    public StockDeduction {
        if (productId < 1 || quantity < 1) {
            throw new InventoryRuleViolation("Provide a positive productId and quantity");
        }
    }
}
