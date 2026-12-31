package lab.ecommerce.inventory.domain;

public record StockReservation(String orderId, String warehouseCode, State state, long expiresAt,
                               long createdAt, long updatedAt) {
    public enum State { HELD, CONFIRMED, RELEASED, SHIPPED, RETURNED }
    public record Balance(String skuId, String warehouseCode, int available, int reserved,
                          int reorderPoint, long version, long updatedAt) {}
    public record Movement(String movementId, String referenceId, String skuId, String warehouseCode,
                           String actionType, int availableDelta, int reservedDelta, String reason, long createdAt) {}
    public enum Action {
        CONFIRM(State.HELD, State.CONFIRMED, 0, 0),
        RELEASE(State.HELD, State.RELEASED, 1, -1),
        SHIP(State.CONFIRMED, State.SHIPPED, 0, -1),
        RETURN(State.SHIPPED, State.RETURNED, 1, 0);

        public final State from, to;
        public final int available, reserved;

        Action(State from, State to, int available, int reserved) {
            this.from = from;
            this.to = to;
            this.available = available;
            this.reserved = reserved;
        }
    }
}
