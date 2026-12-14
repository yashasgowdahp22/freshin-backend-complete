CREATE TABLE payment_attempts (
    id BIGINT NOT NULL AUTO_INCREMENT,
    payment_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    gateway_name VARCHAR(50) NOT NULL,
    gateway_order_id VARCHAR(150) NOT NULL,
    gateway_payment_id VARCHAR(150) NOT NULL,
    status VARCHAR(30) NOT NULL,
    amount DECIMAL(10, 2) NOT NULL,
    currency VARCHAR(10) NOT NULL DEFAULT 'INR',
    payment_group VARCHAR(50) NULL,
    payment_method_details VARCHAR(255) NULL,
    bank_reference VARCHAR(150) NULL,
    error_code VARCHAR(100) NULL,
    error_description VARCHAR(500) NULL,
    error_reason VARCHAR(200) NULL,
    error_source VARCHAR(100) NULL,
    payment_message VARCHAR(500) NULL,
    gateway_payment_time DATETIME(6) NULL,
    gateway_completion_time DATETIME(6) NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT pk_payment_attempts PRIMARY KEY (id),
    CONSTRAINT uk_pa_gateway_payment_id UNIQUE (gateway_payment_id),
    CONSTRAINT fk_pa_payment FOREIGN KEY (payment_id) REFERENCES payments (id) ON DELETE CASCADE,
    CONSTRAINT fk_pa_order FOREIGN KEY (order_id) REFERENCES orders (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX idx_pa_payment_created ON payment_attempts (payment_id, created_at);
CREATE INDEX idx_pa_order_status ON payment_attempts (order_id, status);
