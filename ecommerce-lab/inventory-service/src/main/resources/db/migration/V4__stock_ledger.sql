CREATE TABLE sku_stock (
    sku_id CHAR(36) NOT NULL, warehouse_code VARCHAR(48) NOT NULL,
    available INT NOT NULL CHECK (available >= 0), reserved INT NOT NULL CHECK (reserved >= 0),
    reorder_point INT NOT NULL CHECK (reorder_point >= 0), version BIGINT NOT NULL, updated_at BIGINT NOT NULL,
    PRIMARY KEY(sku_id,warehouse_code), CHECK (available + reserved <= 100000000)
);
CREATE TABLE stock_reservation (
    order_id CHAR(36) PRIMARY KEY, warehouse_code VARCHAR(48) NOT NULL,
    state VARCHAR(16) NOT NULL CHECK(state IN ('HELD','CONFIRMED','RELEASED','SHIPPED','RETURNED')),
    expires_at BIGINT NOT NULL, created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL
);
CREATE TABLE reservation_item (
    order_id CHAR(36) NOT NULL, sku_id CHAR(36) NOT NULL, quantity INT NOT NULL CHECK (quantity>0),
    PRIMARY KEY(order_id,sku_id), FOREIGN KEY(order_id) REFERENCES stock_reservation(order_id)
);
CREATE TABLE stock_movement (
    movement_id CHAR(36) PRIMARY KEY, reference_id VARCHAR(64) NOT NULL, sku_id CHAR(36) NOT NULL,
    warehouse_code VARCHAR(48) NOT NULL, action_type VARCHAR(16) NOT NULL, available_delta INT NOT NULL,
    reserved_delta INT NOT NULL, reason VARCHAR(160) NOT NULL, created_at BIGINT NOT NULL,
    UNIQUE(reference_id,action_type,sku_id)
);
CREATE INDEX ix_stock_history ON stock_movement(sku_id,created_at);
