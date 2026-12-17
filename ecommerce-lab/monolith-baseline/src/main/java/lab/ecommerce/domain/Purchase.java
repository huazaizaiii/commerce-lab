package lab.ecommerce.domain;

public record Purchase(long userId, long productId, int quantity) {
    public Purchase {
        if (userId < 1 || productId < 1 || quantity < 1 || quantity > 99) {
            throw new IllegalArgumentException("Invalid user, product or quantity");
        }
    }
}
