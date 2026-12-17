CREATE TABLE detail_outbox (
    event_id VARCHAR(36) PRIMARY KEY,
    entity_id BIGINT NOT NULL,
    is_creation BOOLEAN NOT NULL,
    recorded_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
);
CREATE INDEX idx_detail_outbox_time ON detail_outbox(recorded_at, event_id);
