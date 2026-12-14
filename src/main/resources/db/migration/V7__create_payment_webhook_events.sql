CREATE TABLE payment_webhook_events (
    id BIGINT NOT NULL AUTO_INCREMENT,
    gateway_name VARCHAR(50) NOT NULL,
    event_id VARCHAR(128) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    gateway_order_id VARCHAR(150) NULL,
    gateway_payment_id VARCHAR(150) NULL,
    payment_id BIGINT NULL,
    order_id BIGINT NULL,
    webhook_timestamp VARCHAR(50) NULL,
    signature_verified BOOLEAN NOT NULL DEFAULT FALSE,
    processing_status VARCHAR(30) NOT NULL,
    error_message VARCHAR(500) NULL,
    payload_hash VARCHAR(64) NOT NULL,
    event_time DATETIME(6) NULL,
    processed_at DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT pk_payment_webhook_events PRIMARY KEY (id),
    CONSTRAINT uk_pwe_event_id UNIQUE (event_id),
    CONSTRAINT fk_pwe_payment FOREIGN KEY (payment_id) REFERENCES payments (id) ON DELETE SET NULL,
    CONSTRAINT fk_pwe_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_pwe_gateway_order ON payment_webhook_events (gateway_order_id);
CREATE INDEX idx_pwe_gateway_payment ON payment_webhook_events (gateway_payment_id);
CREATE INDEX idx_pwe_status_created ON payment_webhook_events (processing_status, created_at);
