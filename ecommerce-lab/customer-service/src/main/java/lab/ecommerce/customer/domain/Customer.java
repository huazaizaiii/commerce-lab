package lab.ecommerce.customer.domain;

public record Customer(String customerId, String email, String displayName, String memberLevel,
                       String status, String locale, long createdAt, long updatedAt) {
    public record Session(String token, long expiresAt, Customer customer) {}
}
