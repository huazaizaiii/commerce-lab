ALTER TABLE sales_event ADD COLUMN notify_at BIGINT;
ALTER TABLE sales_event ADD COLUMN notified_at BIGINT;
ALTER TABLE sales_event ADD COLUMN delivery_attempts INT NOT NULL DEFAULT 0;
CREATE INDEX ix_notice_due ON sales_event(notify_at);

CREATE TABLE product_review (
    review_id CHAR(36) PRIMARY KEY, order_id CHAR(36) NOT NULL, sku_id CHAR(36) NOT NULL,
    product_id CHAR(36) NOT NULL, rating INT NOT NULL CHECK(rating BETWEEN 1 AND 5),
    body VARCHAR(1000) NOT NULL, status VARCHAR(16) NOT NULL CHECK(status IN ('PENDING','PUBLISHED','REJECTED')),
    created_at BIGINT NOT NULL, moderated_at BIGINT,
    UNIQUE (order_id,sku_id), FOREIGN KEY (order_id,sku_id) REFERENCES sales_line(order_id,sku_id)
);
CREATE INDEX ix_review_visibility ON product_review(product_id,status,created_at);
