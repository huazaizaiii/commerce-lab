CREATE TABLE IF NOT EXISTS orders (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    product_id BIGINT NOT NULL,
    quantity INT NOT NULL CHECK (quantity BETWEEN 1 AND 99),
    status VARCHAR(24) NOT NULL,
    INDEX idx_orders_user_id (user_id, id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS order_requests (
    user_id BIGINT NOT NULL,
    request_id VARCHAR(36) NOT NULL,
    order_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, request_id),
    CONSTRAINT fk_order_request_order FOREIGN KEY (order_id) REFERENCES orders(id)
) ENGINE=InnoDB;
