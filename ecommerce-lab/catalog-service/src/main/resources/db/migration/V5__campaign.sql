CREATE TABLE sku_campaign (
    campaign_id CHAR(36) PRIMARY KEY, sku_id CHAR(36) NOT NULL, campaign_code VARCHAR(48) NOT NULL UNIQUE,
    title VARCHAR(100) NOT NULL, promo_price_cents BIGINT NOT NULL CHECK(promo_price_cents>0),
    starts_at BIGINT NOT NULL, ends_at BIGINT NOT NULL, created_at BIGINT NOT NULL, cancelled_at BIGINT,
    CHECK(starts_at<ends_at), FOREIGN KEY(sku_id) REFERENCES shop_sku(sku_id)
);
CREATE INDEX ix_campaign_window ON sku_campaign(sku_id,starts_at,ends_at);
