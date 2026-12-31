package lab.ecommerce.payment.domain;

public record Payment(String paymentId, String orderId, String customerId, String channel, String transactionId,
                      String currency, long amountCents, long refundedCents, String status, long paidAt, long updatedAt) {
    public boolean canRefund(long amount) {
        return amount > 0 && amount <= amountCents - refundedCents;
    }
    public record Refund(String refundId, String paymentId, String transactionId, String currency, long amountCents,
                         String reason, String status, long createdAt, long succeededAt) {}
    public record Reconciliation(String reconciliationId, String transactionId, long statementCents,
                                 Long recordedCents, String currency, String outcome, long checkedAt) {}
}
