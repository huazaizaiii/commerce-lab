CREATE TABLE fulfillment (
    fulfillment_id CHAR(36) PRIMARY KEY, order_id CHAR(36) NOT NULL UNIQUE,
    warehouse_code VARCHAR(48) NOT NULL, address_snapshot TEXT NOT NULL,
    status VARCHAR(16) NOT NULL, carrier VARCHAR(48), tracking_number VARCHAR(48),
    created_at BIGINT NOT NULL, shipped_at BIGINT, delivered_at BIGINT,
    UNIQUE(carrier,tracking_number)
);
CREATE TABLE fulfillment_line (
    fulfillment_id CHAR(36) NOT NULL, sku_id CHAR(36) NOT NULL, quantity INT NOT NULL CHECK(quantity>0),
    PRIMARY KEY(fulfillment_id,sku_id), FOREIGN KEY(fulfillment_id) REFERENCES fulfillment(fulfillment_id)
);
