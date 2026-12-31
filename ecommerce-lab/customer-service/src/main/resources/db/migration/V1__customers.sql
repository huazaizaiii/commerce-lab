CREATE TABLE customer (
    customer_id CHAR(36) PRIMARY KEY, email VARCHAR(254) NOT NULL UNIQUE,
    display_name VARCHAR(80) NOT NULL, member_level VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL, locale VARCHAR(16) NOT NULL,
    password_hash CHAR(64) NOT NULL, salt CHAR(32) NOT NULL,
    created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL
);
CREATE TABLE customer_session (
    token_hash CHAR(64) PRIMARY KEY, customer_id CHAR(36) NOT NULL,
    created_at BIGINT NOT NULL, expires_at BIGINT NOT NULL,
    FOREIGN KEY(customer_id) REFERENCES customer(customer_id)
);
CREATE INDEX ix_session_expiry ON customer_session(expires_at);
CREATE TABLE delivery_address (
    address_id CHAR(36) PRIMARY KEY, customer_id CHAR(36) NOT NULL,
    recipient VARCHAR(80) NOT NULL, phone VARCHAR(20) NOT NULL,
    country_code CHAR(2) NOT NULL, province VARCHAR(80) NOT NULL, city VARCHAR(80) NOT NULL,
    district VARCHAR(80) NOT NULL, street VARCHAR(240) NOT NULL, postal_code VARCHAR(16) NOT NULL,
    is_default BOOLEAN NOT NULL, created_at BIGINT NOT NULL,
    FOREIGN KEY(customer_id) REFERENCES customer(customer_id)
);
CREATE INDEX ix_address_owner ON delivery_address(customer_id,is_default);
