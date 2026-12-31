CREATE TABLE stock_adjustment (
    request_id VARCHAR(64) PRIMARY KEY, sku_id CHAR(36) NOT NULL,
    warehouse_code VARCHAR(48) NOT NULL, delta INT NOT NULL, reorder_point INT NOT NULL,
    reason VARCHAR(160) NOT NULL, created_at BIGINT NOT NULL
);
