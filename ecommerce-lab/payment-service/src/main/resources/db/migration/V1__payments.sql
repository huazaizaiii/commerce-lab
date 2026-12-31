CREATE TABLE payment (
    payment_id CHAR(36) PRIMARY KEY, order_id CHAR(36) NOT NULL UNIQUE,
    customer_id CHAR(36) NOT NULL, channel VARCHAR(20) NOT NULL, transaction_id VARCHAR(80) NOT NULL UNIQUE,
    currency CHAR(3) NOT NULL, amount_cents BIGINT NOT NULL CHECK(amount_cents>0),
    refunded_cents BIGINT NOT NULL,
    status VARCHAR(24) NOT NULL, paid_at BIGINT NOT NULL, updated_at BIGINT NOT NULL,
    CHECK(refunded_cents>=0 AND refunded_cents<=amount_cents)
);
CREATE INDEX ix_payment_date ON payment(paid_at);
CREATE TABLE refund (
    refund_id CHAR(36) PRIMARY KEY, payment_id CHAR(36) NOT NULL,
    transaction_id VARCHAR(80) NOT NULL UNIQUE, currency CHAR(3) NOT NULL,
    amount_cents BIGINT NOT NULL CHECK(amount_cents>0), reason VARCHAR(240) NOT NULL,
    status VARCHAR(16) NOT NULL, created_at BIGINT NOT NULL, succeeded_at BIGINT NOT NULL,
    FOREIGN KEY(payment_id) REFERENCES payment(payment_id)
);
CREATE TABLE reconciliation (
    reconciliation_id CHAR(36) PRIMARY KEY, transaction_id VARCHAR(80) NOT NULL,
    statement_cents BIGINT NOT NULL, recorded_cents BIGINT, currency CHAR(3) NOT NULL,
    outcome VARCHAR(20) NOT NULL, checked_at BIGINT NOT NULL
);
