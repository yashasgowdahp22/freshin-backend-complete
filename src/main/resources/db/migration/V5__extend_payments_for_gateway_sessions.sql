ALTER TABLE payments ADD COLUMN currency VARCHAR(10) NOT NULL DEFAULT 'INR';
ALTER TABLE payments ADD COLUMN environment VARCHAR(20) NOT NULL DEFAULT 'SANDBOX';
ALTER TABLE payments ADD COLUMN gateway_cf_order_id VARCHAR(100) NULL;
ALTER TABLE payments ADD COLUMN payment_session_id VARCHAR(255) NULL;
ALTER TABLE payments ADD COLUMN session_expires_at DATETIME(6) NULL;
ALTER TABLE payments ADD COLUMN verified_at DATETIME(6) NULL;
ALTER TABLE payments ADD COLUMN needs_reconciliation BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE payments ADD COLUMN reconciliation_reason VARCHAR(500) NULL;

CREATE INDEX idx_payment_order_status ON payments (order_id, status);
CREATE INDEX idx_payment_session_id ON payments (payment_session_id);
