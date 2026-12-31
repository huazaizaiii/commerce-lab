CREATE TABLE cart_item (
    customer_id CHAR(36) NOT NULL, sku_id CHAR(36) NOT NULL, quantity INT NOT NULL CHECK(quantity BETWEEN 1 AND 99),
    selected BOOLEAN NOT NULL, revision CHAR(36) NOT NULL, updated_at BIGINT NOT NULL, PRIMARY KEY(customer_id,sku_id)
);
CREATE TABLE checkout_quote (
    quote_id CHAR(36) PRIMARY KEY, customer_id CHAR(36) NOT NULL, snapshot TEXT NOT NULL,
    created_at BIGINT NOT NULL, expires_at BIGINT NOT NULL
);
CREATE INDEX ix_quote_expiry ON checkout_quote(expires_at);
CREATE TABLE sales_order (
    order_id CHAR(36) PRIMARY KEY, customer_id CHAR(36) NOT NULL, quote_id CHAR(36) NOT NULL UNIQUE,
    request_id VARCHAR(64) NOT NULL, warehouse_code VARCHAR(48) NOT NULL, address_snapshot TEXT NOT NULL,
    currency CHAR(3) NOT NULL, subtotal_cents BIGINT NOT NULL, discount_cents BIGINT NOT NULL,
    freight_cents BIGINT NOT NULL, total_cents BIGINT NOT NULL, status VARCHAR(24) NOT NULL,
    note VARCHAR(240) NOT NULL, carrier VARCHAR(48), tracking_number VARCHAR(48),
    expires_at BIGINT NOT NULL, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL,
    version BIGINT NOT NULL, retry_at BIGINT, attempts INT NOT NULL, last_error VARCHAR(120),
    CHECK(total_cents>0 AND total_cents=subtotal_cents-discount_cents+freight_cents),
    UNIQUE(customer_id,request_id)
);
CREATE INDEX ix_sales_buyer ON sales_order(customer_id,created_at);
CREATE INDEX ix_sales_retry ON sales_order(retry_at);
CREATE TABLE sales_line (
    order_id CHAR(36) NOT NULL, sku_id CHAR(36) NOT NULL, product_id CHAR(36) NOT NULL, sku_code VARCHAR(48) NOT NULL,
    title VARCHAR(160) NOT NULL, variant VARCHAR(160) NOT NULL, image_url VARCHAR(500) NOT NULL, weight_grams INT NOT NULL,
    quantity INT NOT NULL CHECK(quantity BETWEEN 1 AND 99), list_price_cents BIGINT NOT NULL, unit_price_cents BIGINT NOT NULL,
    discount_cents BIGINT NOT NULL, total_cents BIGINT NOT NULL, cart_revision CHAR(36),
    PRIMARY KEY(order_id,sku_id), FOREIGN KEY(order_id) REFERENCES sales_order(order_id),
    CHECK (total_cents=unit_price_cents*quantity AND total_cents+discount_cents=list_price_cents*quantity)
);
CREATE TABLE sales_event (
    order_id CHAR(36) NOT NULL, version BIGINT NOT NULL, status VARCHAR(24) NOT NULL,
    occurred_at BIGINT NOT NULL, PRIMARY KEY(order_id,version),
    FOREIGN KEY(order_id) REFERENCES sales_order(order_id)
);
CREATE TABLE after_sale (
    case_id CHAR(36) PRIMARY KEY, order_id CHAR(36) NOT NULL UNIQUE, reason VARCHAR(240) NOT NULL,
    refund_cents BIGINT NOT NULL CHECK(refund_cents>0), status VARCHAR(24) NOT NULL, decision VARCHAR(240),
    created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, FOREIGN KEY(order_id) REFERENCES sales_order(order_id)
);
