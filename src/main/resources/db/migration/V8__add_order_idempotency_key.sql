ALTER TABLE orders ADD COLUMN idempotency_key VARCHAR(128) NULL;
ALTER TABLE orders ADD COLUMN request_hash VARCHAR(64) NULL;

ALTER TABLE orders
    ADD CONSTRAINT uk_order_user_idempotency UNIQUE (user_id, idempotency_key);
