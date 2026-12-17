package lab.ecommerce.order.domain;

public record OrderRequest(long userId, long productId, int quantity, String productName,
                           Long unitPriceCents, String note) {
    public OrderRequest {
        if (userId < 1 || productId < 1 || quantity < 1 || quantity > 99) {
            throw new IllegalArgumentException("Provide positive IDs and quantity 1–99");
        }
        productName = text(productName, 120);
        note = text(note, 500);
        if (unitPriceCents != null && (unitPriceCents < 1 || unitPriceCents > Long.MAX_VALUE / quantity)) {
            throw new IllegalArgumentException("Invalid unit price or order total");
        }
    }

    private static String text(String value, int max) {
        if (value == null || value.isBlank()) return null;
        if (value.length() > max) throw new IllegalArgumentException("Maximum length is " + max);
        return value.strip();
    }
}
