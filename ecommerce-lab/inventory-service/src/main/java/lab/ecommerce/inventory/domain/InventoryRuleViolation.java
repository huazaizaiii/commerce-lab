package lab.ecommerce.inventory.domain;

public final class InventoryRuleViolation extends RuntimeException {
    public InventoryRuleViolation(String message) {
        super(message);
    }
}
