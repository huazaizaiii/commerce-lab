CREATE TABLE inbox_message (
    message_id CHAR(36) PRIMARY KEY, customer_id CHAR(36) NOT NULL,
    order_id CHAR(36) NOT NULL, event_version BIGINT NOT NULL, event_type VARCHAR(24) NOT NULL,
    subject VARCHAR(80) NOT NULL, occurred_at BIGINT NOT NULL, created_at BIGINT NOT NULL, read_at BIGINT,
    FOREIGN KEY (customer_id) REFERENCES customer(customer_id),
    UNIQUE (order_id,event_version)
);
CREATE INDEX ix_customer_inbox ON inbox_message(customer_id,occurred_at);
