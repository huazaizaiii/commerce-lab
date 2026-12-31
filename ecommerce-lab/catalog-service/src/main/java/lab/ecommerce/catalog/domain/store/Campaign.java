package lab.ecommerce.catalog.domain.store;

public record Campaign(String campaignId, String skuId, String campaignCode, String title,
                       long promoPriceCents, long startsAt, long endsAt, long createdAt, Long cancelledAt) {
    public boolean applies(long time, long basePrice) {
        return cancelledAt==null && startsAt<=time && time<endsAt && promoPriceCents<basePrice;
    }
}
