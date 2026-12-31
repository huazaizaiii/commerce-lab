CREATE TABLE shop_product (
    product_id CHAR(36) PRIMARY KEY, spu_code VARCHAR(48) NOT NULL UNIQUE,
    title VARCHAR(160) NOT NULL, description VARCHAR(2000) NOT NULL,
    brand VARCHAR(80) NOT NULL, category VARCHAR(120) NOT NULL, image_url VARCHAR(500) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('DRAFT','ACTIVE','ARCHIVED')),
    version BIGINT NOT NULL, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL
);
CREATE INDEX ix_shop_listing ON shop_product(status, created_at);
CREATE TABLE shop_sku (
    sku_id CHAR(36) PRIMARY KEY, product_id CHAR(36) NOT NULL,
    sku_code VARCHAR(48) NOT NULL UNIQUE, variant VARCHAR(160) NOT NULL,
    barcode VARCHAR(48), weight_grams INT NOT NULL CHECK (weight_grams >= 0),
    currency CHAR(3) NOT NULL, list_price_cents BIGINT NOT NULL, unit_price_cents BIGINT NOT NULL,
    active BOOLEAN NOT NULL, version BIGINT NOT NULL, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL,
    CHECK (list_price_cents >= unit_price_cents AND unit_price_cents > 0),
    FOREIGN KEY(product_id) REFERENCES shop_product(product_id), UNIQUE(product_id, variant)
);
