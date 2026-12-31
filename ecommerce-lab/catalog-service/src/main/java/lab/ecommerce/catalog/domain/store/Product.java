package lab.ecommerce.catalog.domain.store;

import java.util.List;

public record Product(String productId, String spuCode, String title, String description,
                      String brand, String category, String imageUrl, Status status, long version,
                      long createdAt, long updatedAt) {
    public enum Status { DRAFT, ACTIVE, ARCHIVED }
    public record Sku(String skuId, String productId, String skuCode, String variant, String barcode,
                      int weightGrams, String currency, long listPriceCents, long unitPriceCents,
                      boolean active, long version, long createdAt, long updatedAt, String campaignId) {
        public Sku priced(Campaign campaign, long now) {
            if (campaign==null || !campaign.applies(now,unitPriceCents)) return this;
            return new Sku(skuId,productId,skuCode,variant,barcode,weightGrams,currency,listPriceCents,
                    campaign.promoPriceCents(),active,version,createdAt,updatedAt,campaign.campaignId());
        }
    }
    public record Listing(Product product, List<Sku> skus) {}
    public record Price(long listPriceCents, long unitPriceCents) {
        public Price {
            if (unitPriceCents < 1 || listPriceCents < unitPriceCents || listPriceCents > 100_000_000_00L)
                throw new IllegalArgumentException("售价须为正数且不超过标价");
        }
    }
}
