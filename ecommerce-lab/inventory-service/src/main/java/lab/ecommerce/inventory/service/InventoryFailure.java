package lab.ecommerce.inventory.service;

public final class InventoryFailure extends RuntimeException {
    public enum Reason {
        NOT_FOUND, ALREADY_INITIALIZED, INSUFFICIENT_STOCK, KEY_CONFLICT, STALE_STOCK, OVERLOADED
    }

    private final Reason reason;

    InventoryFailure(Reason reason) { this.reason = reason; }

    public Reason reason() { return reason; }
}
