ALTER TABLE orders ADD COLUMN product_name VARCHAR(120);
ALTER TABLE orders ADD COLUMN unit_price_cents BIGINT CHECK (unit_price_cents > 0);
ALTER TABLE orders ADD COLUMN note VARCHAR(500);
ALTER TABLE orders ADD COLUMN created_at BIGINT;
ALTER TABLE orders ADD COLUMN updated_at BIGINT;
CREATE INDEX idx_order_requests_order_id ON order_requests(order_id);
